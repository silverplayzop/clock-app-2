package app.landscapeclock;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextPaint;

import java.util.List;

/** Draws the row of notification icons, each with a red dot. Pure drawing, so it can be rendered on a desktop. */
final class NotifyArt {
    static final int MAX = 5;

    /** One icon to draw; {@code x} is its offset in pixels from the first slot, scale and alpha animate it. */
    static final class Item {
        Bitmap icon;
        String letter = "?";
        float x;
        float scale = 1f;
        float alpha = 1f;
    }

    private static final Paint P = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final TextPaint TP = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private static final Typeface BOLD = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final RectF RF = new RectF();

    private NotifyArt() {}

    static float iconSize(float unit) {
        return unit * 0.050f;
    }

    static float slot(float unit) {
        return iconSize(unit) + unit * 0.016f;
    }

    static float height(float unit) {
        return unit * 0.07f;
    }

    static float width(float unit) {
        return unit * 0.07f + slot(unit) * MAX;
    }

    /** @param dim 1 normally, lower on the Night face so the row stays discreet */
    static void render(Canvas c, float unit, List<Item> items, float dim) {
        float m = unit * 0.07f;
        float size = iconSize(unit);
        float cy = m * 0.55f; // low enough that the dot never touches the top edge, even when bouncing
        for (Item it : items) {
            float a = Math.max(0f, Math.min(1f, it.alpha)) * dim;
            if (a <= 0.01f || it.scale <= 0.01f) continue;
            float cx = m + it.x + size / 2f;
            c.save();
            c.scale(it.scale, it.scale, cx, cy);
            int alpha = (int) (255 * a);

            if (it.icon != null) {
                P.setAlpha(alpha);
                RF.set(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f);
                c.drawBitmap(it.icon, null, RF, P);
            } else {
                P.setStyle(Paint.Style.FILL);
                P.setColor(Util.withAlpha(0xFF5B6475, alpha));
                c.drawCircle(cx, cy, size / 2f, P);
                TP.setTypeface(BOLD);
                TP.setTextSize(size * 0.52f);
                TP.setTextAlign(Paint.Align.CENTER);
                TP.setColor(Util.withAlpha(0xFFFFFFFF, alpha));
                c.drawText(it.letter, cx, cy + size * 0.19f, TP);
            }

            // red dot with a light ring so it reads on any background
            float r = size * 0.20f;
            float dx = cx + size * 0.38f;
            float dy = cy - size * 0.38f;
            P.setStyle(Paint.Style.FILL);
            P.setColor(Util.withAlpha(0xFFFFFFFF, alpha));
            c.drawCircle(dx, dy, r + size * 0.045f, P);
            P.setColor(Util.withAlpha(0xFFFF3B30, alpha));
            c.drawCircle(dx, dy, r, P);
            c.restore();
        }
        P.setAlpha(255);
    }
}
