package app.landscapeclock;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextPaint;

/**
 * Draws the battery indicator: icon, level colour, percentage and, while charging, a travelling glint and a
 * pulsing bolt. Pure drawing with no Android views, so the same code can be rendered on a desktop for checking.
 * Everything scales from {@code unit}, the screen height.
 */
final class BatteryArt {
    private static final Paint FILL = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final TextPaint TEXT = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private static final Typeface MED = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final Path BOLT = new Path();
    private static final Path BAND = new Path();
    private static final RectF RF = new RectF();

    private BatteryArt() {}

    static float iconHeight(float unit, int size) {
        return unit * Util.batteryIconFraction(size);
    }

    /** The overlay is as tall as the top margin every face leaves free. */
    static float height(float unit) {
        return unit * 0.07f;
    }

    /** Width of the whole indicator including the right margin; reserves room for the bolt so it never shifts. */
    static float width(float unit, int size, boolean showPercent) {
        float ih = iconHeight(unit, size);
        TEXT.setTypeface(MED);
        TEXT.setTextSize(ih * 1.1f);
        float textW = showPercent ? TEXT.measureText("100%") : 0f;
        return unit * 0.07f + ih * 0.14f + ih * 2.0f + ih * 1.0f + ih * 0.3f + textW;
    }

    /**
     * @param animMs  frame time used for the charging animation
     * @param animate whether to run the charging animation (only meaningful while charging)
     */
    static void render(Canvas c, float unit, int size, int pct, boolean charging, int textColor,
                       boolean showPercent, long animMs, boolean animate) {
        pct = Math.max(0, Math.min(100, pct));
        float w = width(unit, size, showPercent);
        float m = unit * 0.07f;
        float ih = iconHeight(unit, size);
        float iw = ih * 2.0f;
        float nub = ih * 0.14f;
        float cy = m * 0.55f; // same centre line as the notification icons
        float right = w - m - nub;
        float left = right - iw;
        float top = cy - ih / 2f;
        boolean anim = animate && charging;

        FILL.setShader(null);

        // outline (breathes slightly while charging)
        float sw = Math.max(2f, ih * 0.10f);
        int outlineAlpha = anim ? Util.chargeOutlineAlpha(animMs) : 0xF0;
        FILL.setStyle(Paint.Style.STROKE);
        FILL.setStrokeWidth(sw);
        FILL.setColor(Util.withAlpha(textColor, outlineAlpha));
        RF.set(left + sw / 2f, top + sw / 2f, right - sw / 2f, top + ih - sw / 2f);
        c.drawRoundRect(RF, ih * 0.22f, ih * 0.22f, FILL);

        // terminal
        FILL.setStyle(Paint.Style.FILL);
        RF.set(right + nub * 0.1f, cy - ih * 0.17f, right + nub, cy + ih * 0.17f);
        c.drawRoundRect(RF, nub * 0.4f, nub * 0.4f, FILL);

        // level
        float pad = sw * 1.7f;
        float fl = left + pad;
        float ft = top + pad;
        float fb = top + ih - pad;
        float fw = Math.max(ih * 0.12f, (iw - 2f * pad) * pct / 100f);
        FILL.setColor(Util.batteryColor(pct, charging));
        RF.set(fl, ft, fl + fw, fb);
        c.drawRoundRect(RF, ih * 0.12f, ih * 0.12f, FILL);

        // glint travelling across the filled part
        if (anim) {
            float s = Util.shimmer(animMs);
            if (s >= 0f) {
                float bw = ih * 0.45f;
                float skew = ih * 0.35f;
                float bx = fl - bw - skew + s * (fw + bw + skew * 2f);
                BAND.reset();
                BAND.moveTo(bx + skew, ft);
                BAND.lineTo(bx + skew + bw, ft);
                BAND.lineTo(bx + bw, fb);
                BAND.lineTo(bx, fb);
                BAND.close();
                c.save();
                c.clipRect(fl, ft, fl + fw, fb);
                FILL.setColor(0x78FFFFFF);
                c.drawPath(BAND, FILL);
                c.restore();
            }
        }

        // charging bolt, left of the icon, pulsing
        float textRight = left - ih * 0.30f;
        if (charging) {
            float bw = ih * 0.55f;
            float bx = left - ih * 0.20f - bw;
            float by = cy - ih / 2f;
            BOLT.reset();
            BOLT.moveTo(bx + bw * 0.62f, by);
            BOLT.lineTo(bx + bw * 0.05f, by + ih * 0.56f);
            BOLT.lineTo(bx + bw * 0.45f, by + ih * 0.56f);
            BOLT.lineTo(bx + bw * 0.30f, by + ih);
            BOLT.lineTo(bx + bw * 0.95f, by + ih * 0.38f);
            BOLT.lineTo(bx + bw * 0.53f, by + ih * 0.38f);
            BOLT.close();
            int boltAlpha = anim ? Util.chargeBoltAlpha(animMs) : 255;
            FILL.setColor(Util.withAlpha(0xFF34C759, boltAlpha));
            c.drawPath(BOLT, FILL);
            textRight = bx - ih * 0.25f;
        }

        // percentage; low battery tints it so it is noticed from across the room
        if (showPercent) {
            int numColor = (!charging && pct <= 30) ? Util.batteryColor(pct, false) : textColor;
            TEXT.setTypeface(MED);
            TEXT.setTextSize(ih * 1.1f);
            TEXT.setTextAlign(Paint.Align.RIGHT);
            TEXT.setColor(numColor);
            c.drawText(pct + "%", textRight, cy + ih * 0.37f, TEXT);
        }
        FILL.setStyle(Paint.Style.FILL);
    }
}
