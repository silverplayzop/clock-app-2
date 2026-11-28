package app.landscapeclock;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.TimeZone;

/** Small pure-Java helpers (no Android dependencies, so they can be unit-tested on a plain JVM). */
final class Util {
    private Util() {}

    /**
     * Parses a local time such as "2026-11-28T06:52" (as returned by Open-Meteo with timezone=auto)
     * together with that place's UTC offset in seconds. Returns epoch millis, or 0 if it cannot be parsed.
     */
    static long parseLocalIso(String s, int utcOffsetSec) {
        if (s == null || s.length() < 16) return 0L;
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            return f.parse(s.substring(0, 16)).getTime() - utcOffsetSec * 1000L;
        } catch (ParseException e) {
            return 0L;
        }
    }

    static double cToF(double c) {
        return c * 9.0 / 5.0 + 32.0;
    }

    static double kmhToMph(double kmh) {
        return kmh * 0.621371;
    }

    static String pad2(int v) {
        return v < 10 ? "0" + v : String.valueOf(v);
    }

    static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }
}
