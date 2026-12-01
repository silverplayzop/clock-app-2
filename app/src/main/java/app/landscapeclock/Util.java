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

    /** Countries that use Fahrenheit in everyday life. */
    private static boolean fahrenheitCountry(String country) {
        if (country == null) return false;
        switch (country.toUpperCase(Locale.ROOT)) {
            case "US": case "PR": case "GU": case "VI": case "AS": case "MP":
            case "BS": case "BZ": case "KY": case "PW": case "LR": case "FM": case "MH":
                return true;
            default:
                return false;
        }
    }

    /**
     * Decides whether a locale wants Fahrenheit. Android 14+ "Regional preferences" put the choice in the
     * locale's Unicode "mu" extension (celsius / fahrenhe); when that is absent, fall back to the country.
     */
    static boolean fahrenheitFor(String muExtension, String country) {
        if (muExtension != null) {
            String m = muExtension.toLowerCase(Locale.ROOT);
            if (m.startsWith("fahr")) return true;
            if (m.equals("celsius") || m.equals("kelvin")) return false;
        }
        return fahrenheitCountry(country);
    }

    /** Three-way setting: 0 = follow the phone, 1 = forced off, 2 = forced on. */
    static boolean resolve3(int mode, boolean phoneValue) {
        if (mode == 2) return true;
        if (mode == 1) return false;
        return phoneValue;
    }

    /** Parses "#RRGGBB", "RRGGBB" or "#RGB". Returns an opaque ARGB int, or null if it is not valid. */
    static Integer parseHexColor(String text) {
        if (text == null) return null;
        String h = text.trim();
        if (h.startsWith("#")) h = h.substring(1);
        if (h.length() == 3) {
            h = "" + h.charAt(0) + h.charAt(0) + h.charAt(1) + h.charAt(1) + h.charAt(2) + h.charAt(2);
        }
        if (h.length() != 6) return null;
        for (int i = 0; i < 6; i++) {
            if (Character.digit(h.charAt(i), 16) < 0) return null;
        }
        return 0xFF000000 | Integer.parseInt(h, 16);
    }

    static String colorToHex(int argb) {
        String s = Integer.toHexString(argb & 0xFFFFFF).toUpperCase(Locale.ROOT);
        while (s.length() < 6) s = "0" + s;
        return "#" + s;
    }

    /** Battery level colour: green while charging or healthy, amber when low, red when critical. */
    static int batteryColor(int pct, boolean charging) {
        if (charging) return 0xFF34C759;
        if (pct <= 15) return 0xFFFF453A;
        if (pct <= 30) return 0xFFFFB020;
        return 0xFF34C759;
    }

    /** True when a (possibly custom) two-colour background is bright enough to need dark artwork. */
    static boolean isLightBackground(int top, int bottom) {
        return (luma(top) + luma(bottom)) / 2f > 0.55f;
    }

    private static float luma(int c) {
        float r = ((c >> 16) & 0xFF) / 255f;
        float g = ((c >> 8) & 0xFF) / 255f;
        float b = (c & 0xFF) / 255f;
        return 0.299f * r + 0.587f * g + 0.114f * b;
    }

    /** Opacity (0..1) of a transient label: fades in over inMs, holds, fades out over the last outMs. */
    static float fadeAlpha(long ageMs, long leftMs, long inMs, long outMs) {
        float a = Math.min(inMs <= 0 ? 1f : ageMs / (float) inMs, outMs <= 0 ? 1f : leftMs / (float) outMs);
        return Math.max(0f, Math.min(1f, a));
    }

    /**
     * SQL WHERE clause for the calendar Instances query. {@code ids == null} follows the Calendar app's own
     * choice (only calendars ticked as visible there); an explicit list limits to those calendars (an empty list
     * matches nothing). Column names are passed in so this stays free of Android classes. Ids are longs, so
     * nothing user-typed ever reaches the SQL.
     */
    static String calendarSelection(String visibleCol, String calIdCol, String selfStatusCol, int declinedValue,
                                    long[] ids, boolean hideDeclined) {
        StringBuilder sb = new StringBuilder();
        if (ids == null) {
            sb.append(visibleCol).append("=1");
        } else if (ids.length == 0) {
            sb.append("1=0");
        } else {
            sb.append(calIdCol).append(" IN (");
            for (int i = 0; i < ids.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(ids[i]);
            }
            sb.append(')');
        }
        if (hideDeclined) {
            sb.append(" AND (").append(selfStatusCol).append(" IS NULL OR ").append(selfStatusCol)
                    .append("!=").append(declinedValue).append(')');
        }
        return sb.toString();
    }

    /** Identity of an event for de-duplication (the same invite often appears under two Google accounts). */
    static String eventKey(String title, long start, long end) {
        return (title == null ? "" : title.trim().toLowerCase(Locale.ROOT)) + "|" + start + "|" + end;
    }

    /** Parses "1,2,3" back into ids. Returns null for null (follow the Calendar app); "" gives an empty array. */
    static long[] parseIds(String csv) {
        if (csv == null) return null;
        if (csv.trim().isEmpty()) return new long[0];
        String[] parts = csv.split(",");
        long[] out = new long[parts.length];
        int n = 0;
        for (String part : parts) {
            try {
                out[n] = Long.parseLong(part.trim());
                n++;
            } catch (NumberFormatException ignored) {
                // skip junk
            }
        }
        return java.util.Arrays.copyOf(out, n);
    }

    static String joinIds(long[] ids) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ids.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(ids[i]);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ animation curves (pure, frame-rate independent)

    /** Ease-out with a little overshoot, x in 0..1 (the classic "back" curve). */
    static float easeOutBack(float x) {
        if (x <= 0f) return 0f;
        if (x >= 1f) return 1f;
        final float c1 = 1.70158f;
        final float c3 = c1 + 1f;
        float u = x - 1f;
        return 1f + c3 * u * u * u + c1 * u * u;
    }

    static float easeInOut(float x) {
        float u = Math.max(0f, Math.min(1f, x));
        return u * u * (3f - 2f * u);
    }

    /** Scale of an icon that is popping in: 0 -> slight overshoot -> 1. */
    static float popScale(long ageMs, long durMs) {
        if (ageMs <= 0L) return 0f;
        if (ageMs >= durMs) return 1f;
        return easeOutBack(ageMs / (float) durMs);
    }

    /** Scale of an icon that gets another notification: 1 -> 1.22 -> 1. */
    static float bumpScale(long ageMs, long durMs) {
        if (ageMs <= 0L || ageMs >= durMs) return 1f;
        return 1f + 0.22f * (float) Math.sin(Math.PI * ageMs / (double) durMs);
    }

    /** Scale of an icon that is leaving: 1 -> 0. */
    static float exitScale(long ageMs, long durMs) {
        if (ageMs <= 0L) return 1f;
        if (ageMs >= durMs) return 0f;
        float x = ageMs / (float) durMs;
        return 1f - x * x;
    }

    /** Position within a repeating cycle, 0 (inclusive) to 1 (exclusive). */
    static float cycle(long timeMs, long periodMs) {
        long m = timeMs % periodMs;
        if (m < 0L) m += periodMs;
        return m / (float) periodMs;
    }

    /** Smooth 0..1..0 breathing over one period. */
    static float pulse(long timeMs, long periodMs) {
        return 0.5f - 0.5f * (float) Math.cos(2.0 * Math.PI * cycle(timeMs, periodMs));
    }

    /** Charging glint: -1 while resting, otherwise how far (0..1) the band has travelled across the battery. */
    static float shimmer(long timeMs) {
        float u = (Math.floorMod(timeMs, 2200L)) / 1400f;
        return u > 1f ? -1f : easeInOut(u);
    }

    /** Opacity (0..255) of the battery outline while charging: breathes between 176 and 255, never overflows. */
    static int chargeOutlineAlpha(long timeMs) {
        return Math.max(0, Math.min(255, 0xB0 + Math.round(0x4F * pulse(timeMs, 1400L))));
    }

    /** Opacity (0..255) of the charging bolt: breathes between about 140 and 255. */
    static int chargeBoltAlpha(long timeMs) {
        return Math.max(0, Math.min(255, Math.round(255f * (0.55f + 0.45f * pulse(timeMs, 1200L)))));
    }

    /** Burn-in drift of the Night face: a few pixels per minute across a 5x5 grid. */
    static float[] nightDrift(int minute, float unit) {
        float sh = unit * 0.006f;
        return new float[]{((minute % 5) - 2) * sh, (((minute / 5) % 5) - 2) * sh};
    }

    /** Icon height of the battery indicator as a fraction of the screen height: 0 small, 1 medium, 2 large. */
    static float batteryIconFraction(int size) {
        switch (size) {
            case 0: return 0.032f;
            case 2: return 0.052f;
            default: return 0.040f;
        }
    }

    // ------------------------------------------------------------------ which notifications get an icon

    /**
     * Whether a notification should put an icon on the clock. Ongoing things (music players, downloads, USB,
     * running services), group summaries (they duplicate their children) and our own notifications do not.
     */
    static boolean showNotification(String pkg, String ownPkg, boolean ongoing, boolean groupSummary,
                                    boolean foregroundService, String category) {
        if (pkg == null || pkg.equals(ownPkg)) return false;
        if (ongoing || groupSummary || foregroundService) return false;
        if (category != null) {
            switch (category) {
                case "transport":
                case "progress":
                case "service":
                case "sys":
                case "status":
                case "call":
                    return false;
                default:
                    break;
            }
        }
        return true;
    }
}
