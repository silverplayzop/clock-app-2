package app.landscapeclock;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.CalendarContract;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Loads weather + air quality (Open-Meteo, no API key) and calendar events, on background threads,
 * and hands the results to the {@link Model} on the main thread.
 */
final class DataRepo {
    interface Done {
        void run(boolean ok, String message);
    }

    private static final class Loc {
        double lat, lon;
        String name = "";
    }

    private static final long WEATHER_EVERY_MS = 15L * 60L * 1000L;
    private static final long RETRY_AFTER_MS = 2L * 60L * 1000L;

    private final Context ctx;
    private final Prefs prefs;
    private final Model model;
    private final Runnable onChange;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newFixedThreadPool(2);
    private final AtomicBoolean busy = new AtomicBoolean(false);
    /** Set when a forced refresh arrives while a load is running, so it is queued instead of dropped. */
    private final AtomicBoolean again = new AtomicBoolean(false);
    /** Bumped when the place changes; results from a load that started earlier are discarded. */
    private volatile int generation;
    private volatile long lastWeatherAttempt = 0L;
    private volatile boolean running;

    private double cachedLat, cachedLon;
    private String cachedName;

    private final Runnable loop = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            refresh(false);
            main.postDelayed(this, 60_000L);
        }
    };

    DataRepo(Context ctx, Prefs prefs, Model model, Runnable onChange) {
        this.ctx = ctx;
        this.prefs = prefs;
        this.model = model;
        this.onChange = onChange;
    }

    void start() {
        running = true;
        main.removeCallbacks(loop);
        main.post(loop);
    }

    void stop() {
        running = false;
        main.removeCallbacks(loop);
    }

    void shutdown() {
        stop();
        io.shutdownNow();
    }

    /** Re-reads just the calendar (used when the calendar choice changes). */
    void refreshCalendar() {
        io.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    loadCalendar();
                } catch (Exception ignored) {
                    // keep whatever we had
                }
            }
        });
    }

    /** Calendar is re-read every call (cheap); weather only when due, or when forced. */
    void refresh(boolean forceWeather) {
        io.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    loadCalendar();
                } catch (Exception ignored) {
                    // keep whatever we had
                }
            }
        });
        long now = System.currentTimeMillis();
        if (forceWeather || now - lastWeatherAttempt > WEATHER_EVERY_MS) {
            lastWeatherAttempt = now;
            io.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        loadWeatherAndAir(forceWeather);
                    } catch (Exception ignored) {
                        retrySoon();
                    }
                }
            });
        }
    }

    // ------------------------------------------------------------------ calendar

    private void loadCalendar() {
        final boolean granted =
                ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED;
        final List<Model.Event> out = new ArrayList<>();
        if (granted) {
            try {
                out.addAll(queryEvents());
            } catch (Exception ignored) {
                // leave the list empty
            }
        }
        main.post(new Runnable() {
            @Override
            public void run() {
                model.calendarGranted = granted;
                model.events = out;
                onChange.run();
            }
        });
    }

    private List<Model.Event> queryEvents() {
        long now = System.currentTimeMillis();
        long from = now - 24L * 3600L * 1000L;
        long to = now + 7L * 24L * 3600L * 1000L;

        Uri.Builder b = CalendarContract.Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(b, from);
        ContentUris.appendId(b, to);

        String[] projection = {
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.ALL_DAY
        };

        List<Model.Event> res = new ArrayList<>();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        String selection = Util.calendarSelection(
                CalendarContract.Instances.VISIBLE, CalendarContract.Instances.CALENDAR_ID,
                CalendarContract.Instances.SELF_ATTENDEE_STATUS, CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED,
                prefs.calendarIds(), prefs.hideDeclined());
        Cursor c = ctx.getContentResolver().query(
                b.build(), projection, selection, null, CalendarContract.Instances.BEGIN + " ASC");
        if (c == null) return res;
        try {
            while (c.moveToNext()) {
                Model.Event e = new Model.Event();
                String title = c.getString(0);
                e.title = (title == null || title.trim().isEmpty()) ? "(No title)" : title.trim();
                e.start = c.getLong(1);
                e.end = c.getLong(2);
                e.allDay = c.getInt(3) == 1;
                if (e.allDay) {
                    // All-day events are stored as UTC midnight-to-midnight; map to local days.
                    e.start = utcMidnightToLocal(e.start);
                    e.end = utcMidnightToLocal(e.end);
                }
                if (e.end > now && seen.add(Util.eventKey(e.title, e.start, e.end))) res.add(e);
            }
        } finally {
            c.close();
        }
        Collections.sort(res, (x, y) -> Long.compare(x.start, y.start));
        if (res.size() > 8) return new ArrayList<>(res.subList(0, 8));
        return res;
    }

    private static long utcMidnightToLocal(long utcMillis) {
        Calendar u = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        u.setTimeInMillis(utcMillis);
        Calendar l = Calendar.getInstance();
        l.clear();
        l.set(u.get(Calendar.YEAR), u.get(Calendar.MONTH), u.get(Calendar.DAY_OF_MONTH), 0, 0, 0);
        return l.getTimeInMillis();
    }

    // ------------------------------------------------------------------ weather + air

    private void retrySoon() {
        lastWeatherAttempt = System.currentTimeMillis() - WEATHER_EVERY_MS + RETRY_AFTER_MS;
    }

    private void postStatus(final String status) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (!model.weather.valid) model.weatherStatus = status;
                onChange.run();
            }
        });
    }

    /** Runs a load. A forced request that arrives while one is running is queued (not dropped) and re-run after it. */
    private void loadWeatherAndAir(boolean force) {
        if (force) again.set(true);
        if (!busy.compareAndSet(false, true)) return; // the running loader will notice 'again'
        try {
            do {
                again.set(false);
                loadOnce();
            } while (again.get());
        } finally {
            busy.set(false);
        }
        if (again.get()) loadWeatherAndAir(false); // a request slipped in just as we finished
    }

    /** Clears the old place's weather and air quality and forces a reload; call after the location changes. */
    void locationChanged() {
        main.post(new Runnable() {
            @Override
            public void run() {
                generation++;
                model.weather = new Model.Weather();
                model.air = new Model.Air();
                model.place = "";
                model.weatherStatus = "Updating location…";
                onChange.run();
                refresh(true);
            }
        });
    }

    private void loadOnce() {
        final int gen = generation;
        try {
            Loc loc = resolveLocation();
            if (loc == null) {
                postStatus("Allow location, or set a city in settings");
                retrySoon();
                return;
            }
            final String place = loc.name == null ? "" : loc.name;

            Model.Weather w = null;
            try {
                w = fetchWeather(loc);
            } catch (Exception e) {
                w = null;
            }
            if (w != null) {
                final Model.Weather fw = w;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (gen != generation) return;
                        model.weather = fw;
                        model.place = place;
                        onChange.run();
                    }
                });
            } else {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (gen != generation) return;
                        if (!model.weather.valid) model.weatherStatus = "Weather unavailable, check internet";
                        model.place = place;
                        onChange.run();
                    }
                });
                retrySoon();
            }

            Model.Air a = null;
            try {
                a = fetchAir(loc);
            } catch (Exception e) {
                a = null;
            }
            if (a != null) {
                final Model.Air fa = a;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (gen != generation) return;
                        model.air = fa;
                        onChange.run();
                    }
                });
            }
        } finally {
            // the busy flag belongs to loadWeatherAndAir()
        }
    }

    private Model.Weather fetchWeather(Loc loc) throws Exception {
        String url = "https://api.open-meteo.com/v1/forecast?latitude=" + loc.lat + "&longitude=" + loc.lon
                + "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,weather_code,wind_speed_10m"
                + "&daily=temperature_2m_max,temperature_2m_min,sunrise,sunset"
                + "&timezone=auto&forecast_days=1";
        return parseWeather(httpGet(url));
    }

    /** Parses an Open-Meteo /v1/forecast response (current + daily). Package-private for testing. */
    static Model.Weather parseWeather(String body) throws Exception {
        JSONObject j = new JSONObject(body);
        JSONObject cur = j.getJSONObject("current");

        Model.Weather w = new Model.Weather();
        w.temp = cur.getDouble("temperature_2m");
        w.feels = cur.optDouble("apparent_temperature", w.temp);
        w.humidity = (int) Math.round(cur.optDouble("relative_humidity_2m", 0));
        w.wind = cur.optDouble("wind_speed_10m", 0);
        w.code = (int) Math.round(cur.optDouble("weather_code", 3));
        w.isDay = cur.optInt("is_day", 1) == 1;
        w.high = w.temp;
        w.low = w.temp;
        try {
            JSONObject d = j.getJSONObject("daily");
            int off = j.optInt("utc_offset_seconds", 0);
            w.high = d.getJSONArray("temperature_2m_max").getDouble(0);
            w.low = d.getJSONArray("temperature_2m_min").getDouble(0);
            w.sunrise = Util.parseLocalIso(d.getJSONArray("sunrise").optString(0), off);
            w.sunset = Util.parseLocalIso(d.getJSONArray("sunset").optString(0), off);
        } catch (Exception ignored) {
            // daily data is a bonus; current conditions are enough to show
        }
        w.fetchedAt = System.currentTimeMillis();
        w.valid = true;
        return w;
    }

    private Model.Air fetchAir(Loc loc) throws Exception {
        String url = "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=" + loc.lat
                + "&longitude=" + loc.lon + "&current=us_aqi,pm10,pm2_5&timezone=auto";
        return parseAir(httpGet(url));
    }

    /** Parses an Open-Meteo /v1/air-quality response. Package-private for testing. */
    static Model.Air parseAir(String body) throws Exception {
        JSONObject j = new JSONObject(body);
        JSONObject cur = j.getJSONObject("current");
        Model.Air a = new Model.Air();
        a.usAqi = cur.isNull("us_aqi") ? -1 : (int) Math.round(cur.getDouble("us_aqi"));
        a.pm25 = cur.isNull("pm2_5") ? Double.NaN : cur.getDouble("pm2_5");
        a.pm10 = cur.isNull("pm10") ? Double.NaN : cur.getDouble("pm10");
        a.valid = a.usAqi >= 0 || !Double.isNaN(a.pm25) || !Double.isNaN(a.pm10);
        return a;
    }

    // ------------------------------------------------------------------ location

    private Loc resolveLocation() {
        if (!prefs.autoLocation() && prefs.hasManual()) return manualLocation();
        Loc l = deviceLocation();
        if (l == null) l = ipLocation();
        if (l == null && prefs.hasManual()) l = manualLocation();
        return l;
    }

    private Loc manualLocation() {
        Loc l = new Loc();
        l.lat = prefs.lat();
        l.lon = prefs.lon();
        l.name = prefs.placeName();
        return l;
    }

    private Loc deviceLocation() {
        if (ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            return null;
        }
        try {
            LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return null;
            Location best = null;
            for (String p : lm.getProviders(true)) {
                try {
                    Location l = lm.getLastKnownLocation(p);
                    if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
                } catch (SecurityException ignored) {
                    // e.g. GPS provider needs fine location; skip it
                }
            }
            if (best == null) return null;
            Loc r = new Loc();
            r.lat = best.getLatitude();
            r.lon = best.getLongitude();
            r.name = reverseName(r.lat, r.lon);
            return r;
        } catch (Exception e) {
            return null;
        }
    }

    private String reverseName(double lat, double lon) {
        if (cachedName != null && Math.abs(lat - cachedLat) < 0.05 && Math.abs(lon - cachedLon) < 0.05) {
            return cachedName;
        }
        try {
            String url = "https://api.bigdatacloud.net/data/reverse-geocode-client?latitude=" + lat
                    + "&longitude=" + lon + "&localityLanguage=en";
            JSONObject j = new JSONObject(httpGet(url));
            String n = str(j, "city");
            if (n.isEmpty()) n = str(j, "locality");
            if (n.isEmpty()) n = str(j, "principalSubdivision");
            cachedLat = lat;
            cachedLon = lon;
            cachedName = n;
            return n;
        } catch (Exception e) {
            return "";
        }
    }

    private Loc ipLocation() {
        String[] urls = {"https://ipwho.is/", "https://ipapi.co/json/"};
        for (String u : urls) {
            try {
                JSONObject j = new JSONObject(httpGet(u));
                if (j.has("latitude") && !j.isNull("latitude") && j.has("longitude") && !j.isNull("longitude")) {
                    Loc l = new Loc();
                    l.lat = j.getDouble("latitude");
                    l.lon = j.getDouble("longitude");
                    l.name = str(j, "city");
                    return l;
                }
            } catch (Exception ignored) {
                // try the next provider
            }
        }
        return null;
    }

    /**
     * Looks a city up by name (Open-Meteo geocoding) and stores it as the manual location. Safe to call from any
     * screen; the callback runs on the main thread. The clock screen notices the change via Prefs.locVersion().
     */
    static void geocode(final Prefs prefs, final String query, final Done cb) {
        final Handler ui = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean ok = false;
                String msg;
                try {
                    String url = "https://geocoding-api.open-meteo.com/v1/search?count=1&language=en&format=json&name="
                            + URLEncoder.encode(query, "UTF-8");
                    JSONObject j = new JSONObject(httpGet(url));
                    JSONArray r = j.optJSONArray("results");
                    if (r != null && r.length() > 0) {
                        JSONObject o = r.getJSONObject(0);
                        String name = str(o, "name");
                        if (name.isEmpty()) name = query;
                        String admin = str(o, "admin1");
                        prefs.setManual(o.getDouble("latitude"), o.getDouble("longitude"), name);
                        ok = true;
                        msg = "Location set to " + name + (admin.isEmpty() ? "" : ", " + admin);
                    } else {
                        msg = "No city found for \"" + query + "\"";
                    }
                } catch (Exception e) {
                    msg = "Could not search. Check your internet connection.";
                }
                final boolean fOk = ok;
                final String fMsg = msg;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.run(fOk, fMsg);
                    }
                });
            }
        }, "city-search").start();
    }

    /** optString that treats a JSON null (or a missing key) as empty instead of the text "null". */
    private static String str(JSONObject o, String key) {
        return o.isNull(key) ? "" : o.optString(key, "");
    }

    // ------------------------------------------------------------------ http

    private static String httpGet(String u) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", "LandscapeClock/1.0");
        c.setRequestProperty("Accept", "application/json");
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new IOException("HTTP " + code);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close();
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            c.disconnect();
        }
    }
}
