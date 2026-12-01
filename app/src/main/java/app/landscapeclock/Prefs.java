package app.landscapeclock;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.format.DateFormat;

import java.util.Locale;

/** Thin wrapper over SharedPreferences. Unit and time format follow the phone unless the user overrides them. */
final class Prefs {
    /** Colour roles a face can override (see ClockView.Theme). */
    static final String[] COLOR_ROLES = {"text", "sub", "accent", "card", "bgTop", "bgBottom"};
    /** Font roles a face can override. */
    static final String[] FONT_ROLES = {"fTime", "fBody", "fStrong"};

    /** Three-way modes: follow the phone, or force the first / second option. */
    static final int AUTO = 0, FIRST = 1, SECOND = 2;

    private final SharedPreferences sp;
    private final Context ctx;
    private boolean sysFahrenheit;
    private boolean sysH24;

    Prefs(Context c) {
        ctx = c;
        sp = c.getSharedPreferences("landscape_clock", Context.MODE_PRIVATE);
        refreshSystem();
    }

    // ------------------------------------------------------------------ phone defaults

    /** Re-reads the phone's temperature unit and 12/24-hour choice (cheap to call on resume). */
    void refreshSystem() {
        sysH24 = DateFormat.is24HourFormat(ctx);
        sysFahrenheit = detectSystemFahrenheit();
    }

    private boolean detectSystemFahrenheit() {
        try {
            Locale cfg = ctx.getResources().getConfiguration().getLocales().get(0);
            String mu = cfg.getUnicodeLocaleType("mu");
            if (mu == null) mu = Locale.getDefault().getUnicodeLocaleType("mu");
            String country = cfg.getCountry();
            if (country == null || country.isEmpty()) country = Locale.getDefault().getCountry();
            return Util.fahrenheitFor(mu, country);
        } catch (Exception e) {
            return Util.fahrenheitFor(null, Locale.getDefault().getCountry());
        }
    }

    boolean systemFahrenheit() { return sysFahrenheit; }

    boolean systemH24() { return sysH24; }

    // ------------------------------------------------------------------ face

    int face() { return sp.getInt("face", 0); }

    void setFace(int v) { sp.edit().putInt("face", v).apply(); }

    // ------------------------------------------------------------------ units and format

    /** 0 = automatic, 1 = Celsius, 2 = Fahrenheit. */
    int tempMode() {
        if (sp.contains("temp_mode")) return sp.getInt("temp_mode", AUTO);
        if (sp.contains("fahrenheit")) return sp.getBoolean("fahrenheit", false) ? SECOND : FIRST;
        return AUTO;
    }

    void setTempMode(int m) { sp.edit().putInt("temp_mode", m).apply(); }

    boolean fahrenheit() { return Util.resolve3(tempMode(), sysFahrenheit); }

    /** 0 = automatic, 1 = 12-hour, 2 = 24-hour. */
    int timeMode() {
        if (sp.contains("time_mode")) return sp.getInt("time_mode", AUTO);
        if (sp.contains("h24")) return sp.getBoolean("h24", false) ? SECOND : FIRST;
        return AUTO;
    }

    void setTimeMode(int m) { sp.edit().putInt("time_mode", m).apply(); }

    boolean h24() { return Util.resolve3(timeMode(), sysH24); }

    boolean aqiIndia() {
        return sp.getBoolean("aqi_india", "IN".equals(Locale.getDefault().getCountry()));
    }

    void setAqiIndia(boolean v) { sp.edit().putBoolean("aqi_india", v).apply(); }

    boolean showSeconds() { return sp.getBoolean("seconds", true); }

    void setShowSeconds(boolean v) { sp.edit().putBoolean("seconds", v).apply(); }

    // ------------------------------------------------------------------ battery indicator

    boolean showBattery() { return sp.getBoolean("battery", true); }

    void setShowBattery(boolean v) { sp.edit().putBoolean("battery", v).apply(); }

    boolean batteryPercent() { return sp.getBoolean("battery_pct", true); }

    void setBatteryPercent(boolean v) { sp.edit().putBoolean("battery_pct", v).apply(); }

    // ------------------------------------------------------------------ location

    boolean autoLocation() { return sp.getBoolean("auto_loc", true); }

    void setAutoLocation(boolean v) {
        sp.edit().putBoolean("auto_loc", v).putInt("loc_ver", locVersion() + 1).apply();
    }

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
                .putInt("loc_ver", locVersion() + 1)
                .apply();
    }

    /** Bumped whenever the location choice changes, so the clock screen knows to reload the weather. */
    int locVersion() { return sp.getInt("loc_ver", 0); }

    /** Bumped when the user asks for an immediate refresh from the settings page. */
    void requestRefresh() { sp.edit().putInt("refresh_req", refreshRequest() + 1).apply(); }

    int refreshRequest() { return sp.getInt("refresh_req", 0); }

    boolean askedPerms() { return sp.getBoolean("asked_perms", false); }

    void setAskedPerms() { sp.edit().putBoolean("asked_perms", true).apply(); }

    /** Battery indicator size: 0 small, 1 medium (default), 2 large. */
    int batterySize() { return sp.getInt("battery_size", 1); }

    void setBatterySize(int v) { sp.edit().putInt("battery_size", v).apply(); }

    boolean chargeAnim() { return sp.getBoolean("charge_anim", true); }

    void setChargeAnim(boolean v) { sp.edit().putBoolean("charge_anim", v).apply(); }

    // ------------------------------------------------------------------ charging launch

    boolean openOnCharge() { return sp.getBoolean("open_on_charge", false); }

    void setOpenOnCharge(boolean v) { sp.edit().putBoolean("open_on_charge", v).apply(); }

    /** When opened by the charger, also show above the lock screen (events and place names become visible). */
    boolean lockScreenOnCharge() { return sp.getBoolean("lock_on_charge", false); }

    void setLockScreenOnCharge(boolean v) { sp.edit().putBoolean("lock_on_charge", v).apply(); }

    // ------------------------------------------------------------------ notification icons

    boolean notifIcons() { return sp.getBoolean("notif_icons", false); }

    void setNotifIcons(boolean v) { sp.edit().putBoolean("notif_icons", v).apply(); }

    /** Hide pop-ups (via Do Not Disturb visual rules) while the clock is open. */
    boolean hidePopups() { return sp.getBoolean("hide_popups", false); }

    void setHidePopups(boolean v) { sp.edit().putBoolean("hide_popups", v).apply(); }

    /** The user's Do Not Disturb setup saved before we changed it, or null when we have changed nothing. */
    int[] dndSaved() {
        String s = sp.getString("dnd_saved", null);
        if (s == null) return null;
        long[] v = Util.parseIds(s);
        if (v == null || v.length != 6) return null;
        int[] out = new int[6];
        for (int i = 0; i < 6; i++) out[i] = (int) v[i];
        return out;
    }

    void setDndSaved(int[] v) {
        long[] l = new long[v.length];
        for (int i = 0; i < v.length; i++) l[i] = v[i];
        sp.edit().putString("dnd_saved", Util.joinIds(l)).apply();
    }

    void clearDndSaved() { sp.edit().remove("dnd_saved").apply(); }

    // ------------------------------------------------------------------ calendars

    /** Calendar ids to show, or null to follow whichever calendars are ticked in the Calendar app. */
    long[] calendarIds() { return Util.parseIds(sp.getString("cal_ids", null)); }

    void setCalendarIds(long[] ids) {
        SharedPreferences.Editor e = sp.edit();
        if (ids == null) e.remove("cal_ids"); else e.putString("cal_ids", Util.joinIds(ids));
        e.putInt("cal_ver", calVersion() + 1).apply();
    }

    boolean hideDeclined() { return sp.getBoolean("hide_declined", true); }

    void setHideDeclined(boolean v) {
        sp.edit().putBoolean("hide_declined", v).putInt("cal_ver", calVersion() + 1).apply();
    }

    /** Bumped whenever the calendar choice changes, so the clock screen re-reads events. */
    int calVersion() { return sp.getInt("cal_ver", 0); }

    // ------------------------------------------------------------------ face customisation

    private static String key(int face, String role) { return "st_" + face + "_" + role; }

    boolean hasColor(int face, String role) { return sp.contains(key(face, role)); }

    int color(int face, String role, int fallback) { return sp.getInt(key(face, role), fallback); }

    void setColor(int face, String role, int argb) {
        bumpStyle(sp.edit().putInt(key(face, role), argb));
    }

    void clearColor(int face, String role) { bumpStyle(sp.edit().remove(key(face, role))); }

    /** Saved font id for a role, or null for the face's built-in font. */
    String font(int face, String role) { return sp.getString(key(face, role), null); }

    void setFont(int face, String role, String id) {
        bumpStyle(sp.edit().putString(key(face, role), id));
    }

    void clearFont(int face, String role) { bumpStyle(sp.edit().remove(key(face, role))); }

    boolean isCustomized(int face) {
        for (String r : COLOR_ROLES) if (sp.contains(key(face, r))) return true;
        for (String r : FONT_ROLES) if (sp.contains(key(face, r))) return true;
        return false;
    }

    void resetFace(int face) {
        SharedPreferences.Editor e = sp.edit();
        for (String r : COLOR_ROLES) e.remove(key(face, r));
        for (String r : FONT_ROLES) e.remove(key(face, r));
        bumpStyle(e);
    }

    /** Changes whenever any colour or font override changes; ClockView uses it to rebuild cached themes. */
    int styleVersion() { return sp.getInt("style_ver", 0); }

    private void bumpStyle(SharedPreferences.Editor e) {
        e.putInt("style_ver", styleVersion() + 1).apply();
    }

    // ------------------------------------------------------------------ change listener

    void registerListener(SharedPreferences.OnSharedPreferenceChangeListener l) {
        sp.registerOnSharedPreferenceChangeListener(l);
    }

    void unregisterListener(SharedPreferences.OnSharedPreferenceChangeListener l) {
        sp.unregisterOnSharedPreferenceChangeListener(l);
    }
}
