package app.landscapeclock;

/**
 * Air-quality helpers. Open-Meteo supplies a US AQI directly; for India we approximate the CPCB
 * National AQI from the current PM2.5 / PM10 readings (CPCB officially uses 24-hour averages, so this
 * is an estimate that tracks the live air rather than the official daily figure).
 */
final class Aqi {
    private Aqi() {}

    static final int[] COLORS = {
            0xFF3DDC84, 0xFFFFD84A, 0xFFFF9A3C, 0xFFFF5252, 0xFFB45FD0, 0xFFC2185B
    };

    private static final String[] US_NAMES = {
            "Good", "Moderate", "Unhealthy for sensitive groups", "Unhealthy", "Very unhealthy", "Hazardous"
    };
    private static final String[] IN_NAMES = {
            "Good", "Satisfactory", "Moderate", "Poor", "Very poor", "Severe"
    };
    private static final int[] US_LIMITS = {50, 100, 150, 200, 300};
    private static final int[] IN_LIMITS = {50, 100, 200, 300, 400};

    // Rows are {concentration low, concentration high, index low, index high}.
    private static final double[][] PM25 = {
            {0, 30, 0, 50}, {30, 60, 50, 100}, {60, 90, 100, 200},
            {90, 120, 200, 300}, {120, 250, 300, 400}, {250, 380, 400, 500}
    };
    private static final double[][] PM10 = {
            {0, 50, 0, 50}, {50, 100, 50, 100}, {100, 250, 100, 200},
            {250, 350, 200, 300}, {350, 430, 300, 400}, {430, 510, 400, 500}
    };

    private static double sub(double[][] table, double conc) {
        if (Double.isNaN(conc) || conc < 0) return Double.NaN;
        for (double[] b : table) {
            if (conc <= b[1]) {
                return b[2] + (b[3] - b[2]) * (conc - b[0]) / (b[1] - b[0]);
            }
        }
        return 500;
    }

    /** Approximate CPCB (India) AQI from PM2.5 and PM10 in ug/m3; -1 if neither is available. */
    static int india(double pm25, double pm10) {
        double a = sub(PM25, pm25);
        double b = sub(PM10, pm10);
        if (Double.isNaN(a) && Double.isNaN(b)) return -1;
        double m;
        if (Double.isNaN(a)) m = b;
        else if (Double.isNaN(b)) m = a;
        else m = Math.max(a, b);
        return (int) Math.round(Math.min(500.0, m));
    }

    /** Category index 0..5 for an AQI value. */
    static int level(int aqi, boolean india) {
        int[] limits = india ? IN_LIMITS : US_LIMITS;
        for (int i = 0; i < limits.length; i++) {
            if (aqi <= limits[i]) return i;
        }
        return 5;
    }

    static String name(int level, boolean india) {
        String[] n = india ? IN_NAMES : US_NAMES;
        return n[Math.max(0, Math.min(5, level))];
    }

    static int textColorOn(int level) {
        return level >= 4 ? 0xFFFFFFFF : 0xFF111111;
    }
}
