package app.landscapeclock;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/** Vector weather icons drawn straight onto a Canvas (no image assets needed). */
final class WeatherIcons {
    private WeatherIcons() {}

    private static final RectF TMP = new RectF();
    private static final Path PA = new Path();
    private static final Path PB = new Path();

    /** Draws an icon centred on (cx, cy) that fits inside an s x s box. */
    static void draw(Canvas c, float cx, float cy, float s, int code, boolean day, boolean light, Paint p) {
        int cloud = light ? 0xFF8A97AA : 0xFFDCE3EC;
        int cloudDark = light ? 0xFF667386 : 0xFFAAB6C6;
        int sunCol = 0xFFFFC53D;
        int moonCol = light ? 0xFF8E9BB3 : 0xFFF1EBC8;
        int rainCol = 0xFF4DB3FF;
        int boltCol = 0xFFFFD23F;
        int snowCol = light ? 0xFF7FB4E8 : 0xFFFFFFFF;

        switch (Wmo.kind(code)) {
            case Wmo.CLEAR:
                if (day) sun(c, cx, cy, s * 0.48f, sunCol, p);
                else moon(c, cx, cy, s * 0.40f, moonCol, p);
                break;
            case Wmo.PARTLY:
                if (day) sun(c, cx - s * 0.15f, cy - s * 0.15f, s * 0.31f, sunCol, p);
                else moon(c, cx - s * 0.15f, cy - s * 0.15f, s * 0.26f, moonCol, p);
                cloud(c, cx + s * 0.04f, cy + s * 0.14f, s * 0.80f, cloud, p);
                break;
            case Wmo.FOG:
                cloud(c, cx, cy - s * 0.12f, s * 0.80f, cloud, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeWidth(s * 0.055f);
                p.setColor(cloud);
                c.drawLine(cx - s * 0.30f, cy + s * 0.20f, cx + s * 0.30f, cy + s * 0.20f, p);
                c.drawLine(cx - s * 0.22f, cy + s * 0.31f, cx + s * 0.34f, cy + s * 0.31f, p);
                c.drawLine(cx - s * 0.34f, cy + s * 0.42f, cx + s * 0.20f, cy + s * 0.42f, p);
                reset(p);
                break;
            case Wmo.RAIN:
                cloud(c, cx, cy - s * 0.14f, s * 0.84f, cloudDark, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeWidth(s * 0.05f);
                p.setColor(rainCol);
                for (int k = -1; k <= 1; k++) {
                    float x = cx + k * s * 0.19f;
                    c.drawLine(x, cy + s * 0.14f, x - s * 0.06f, cy + s * 0.34f, p);
                }
                reset(p);
                break;
            case Wmo.SNOW:
                cloud(c, cx, cy - s * 0.14f, s * 0.84f, cloudDark, p);
                p.setStyle(Paint.Style.FILL);
                p.setColor(snowCol);
                for (int k = -1; k <= 1; k++) {
                    float x = cx + k * s * 0.19f;
                    float y = cy + s * (k == 0 ? 0.30f : 0.20f);
                    c.drawCircle(x, y, s * 0.04f, p);
                }
                reset(p);
                break;
            case Wmo.STORM:
                cloud(c, cx, cy - s * 0.15f, s * 0.84f, cloudDark, p);
                PA.reset();
                PA.moveTo(cx + s * 0.03f, cy + s * 0.04f);
                PA.lineTo(cx - s * 0.11f, cy + s * 0.26f);
                PA.lineTo(cx - s * 0.01f, cy + s * 0.26f);
                PA.lineTo(cx - s * 0.07f, cy + s * 0.46f);
                PA.lineTo(cx + s * 0.12f, cy + s * 0.19f);
                PA.lineTo(cx + s * 0.02f, cy + s * 0.19f);
                PA.lineTo(cx + s * 0.09f, cy + s * 0.04f);
                PA.close();
                p.setStyle(Paint.Style.FILL);
                p.setColor(boltCol);
                c.drawPath(PA, p);
                reset(p);
                break;
            case Wmo.CLOUDY:
            default:
                cloud(c, cx - s * 0.02f, cy + s * 0.04f, s * 0.92f, cloud, p);
                break;
        }
    }

    private static void reset(Paint p) {
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    private static void sun(Canvas c, float x, float y, float r, int col, Paint p) {
        p.setColor(col);
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(x, y, r * 0.56f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(r * 0.13f);
        for (int i = 0; i < 8; i++) {
            double a = Math.toRadians(i * 45.0);
            float ca = (float) Math.cos(a);
            float sa = (float) Math.sin(a);
            c.drawLine(x + ca * r * 0.78f, y + sa * r * 0.78f, x + ca * r * 0.98f, y + sa * r * 0.98f, p);
        }
        reset(p);
    }

    private static void moon(Canvas c, float x, float y, float r, int col, Paint p) {
        PA.reset();
        PA.addCircle(x, y, r, Path.Direction.CW);
        PB.reset();
        PB.addCircle(x + r * 0.50f, y - r * 0.28f, r * 0.82f, Path.Direction.CW);
        PA.op(PB, Path.Op.DIFFERENCE);
        p.setStyle(Paint.Style.FILL);
        p.setColor(col);
        c.drawPath(PA, p);
        reset(p);
    }

    /** A cloud built from three circles and a rounded base; w is the overall width. */
    private static void cloud(Canvas c, float x, float y, float w, int col, Paint p) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(col);
        c.drawCircle(x - 0.18f * w, y + 0.02f * w, 0.16f * w, p);
        c.drawCircle(x + 0.02f * w, y - 0.08f * w, 0.22f * w, p);
        c.drawCircle(x + 0.24f * w, y + 0.04f * w, 0.14f * w, p);
        TMP.set(x - 0.34f * w, y + 0.02f * w, x + 0.38f * w, y + 0.18f * w);
        c.drawRoundRect(TMP, 0.08f * w, 0.08f * w, p);
    }
}
