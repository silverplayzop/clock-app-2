package app.landscapeclock;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.format.DateFormat;

import java.util.Locale;

/** Thin wrapper over SharedPreferences with sensible, locale-aware defaults. */
final class Prefs {
    private final SharedPreferences sp;
    private final Context ctx;

    Prefs(Context c) {
        ctx = c;
        sp = c.getSharedPreferences("landscape_clock", Context.MODE_PRIVATE);
    }

    int face() { return sp.getInt("face", 0); }
    void setFace(int v) { sp.edit().putInt("face", v).apply(); }

    boolean fahrenheit() {
        return sp.getBoolean("fahrenheit", "US".equals(Locale.getDefault().getCountry()));
    }
    void setFahrenheit(boolean v) { sp.edit().putBoolean("fahrenheit", v).apply(); }

    boolean h24() { return sp.getBoolean("h24", DateFormat.is24HourFormat(ctx)); }
    void setH24(boolean v) { sp.edit().putBoolean("h24", v).apply(); }

    boolean aqiIndia() {
        return sp.getBoolean("aqi_india", "IN".equals(Locale.getDefault().getCountry()));
    }
    void setAqiIndia(boolean v) { sp.edit().putBoolean("aqi_india", v).apply(); }

    boolean showSeconds() { return sp.getBoolean("seconds", true); }
    void setShowSeconds(boolean v) { sp.edit().putBoolean("seconds", v).apply(); }

    boolean autoLocation() { return sp.getBoolean("auto_loc", true); }
    void setAutoLocation(boolean v) { sp.edit().putBoolean("auto_loc", v).apply(); }

    boolean hasManual() { return sp.contains("m_lat") && sp.contains("m_lon"); }
    double lat() { return Double.longBitsToDouble(sp.getLong("m_lat", 0L)); }
    double lon() { return Double.longBitsToDouble(sp.getLong("m_lon", 0L)); }
    String placeName() { return sp.getString("m_name", ""); }

    void setManual(double lat, double lon, String name) {
        sp.edit()
                .putLong("m_lat", Double.doubleToLongBits(lat))
                .putLong("m_lon", Double.doubleToLongBits(lon))
                .putString("m_name", name)
                .putBoolean("auto_loc", false)
                .apply();
    }

    boolean askedPerms() { return sp.getBoolean("asked_perms", false); }
    void setAskedPerms() { sp.edit().putBoolean("asked_perms", true).apply(); }
}
