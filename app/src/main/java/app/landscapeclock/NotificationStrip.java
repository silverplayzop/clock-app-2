package app.landscapeclock;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.view.animation.AnimationUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * A small row of app icons, each with a red dot, in the top-left corner. A new notification makes its icon pop in;
 * another one from the same app gives it a little bounce; when the notification is gone the icon shrinks away.
 * It is its own small view, so animating it redraws only that corner, not a whole face.
 */
final class NotificationStrip extends View implements NotifyHub.Listener {
    private static final long POP_MS = 380L;
    private static final long BUMP_MS = 260L;
    private static final long EXIT_MS = 220L;

    private static final class Anim {
        final String pkg;
        Bitmap icon;
        String letter;
        long born;
        long bump = -1L;
        long exit = -1L;
        float x;
        boolean placed;

        Anim(String pkg) {
            this.pkg = pkg;
        }
    }

    private final Prefs prefs;
    private final ArrayList<Anim> anims = new ArrayList<>();
    private final ArrayList<NotifyArt.Item> items = new ArrayList<>();
    private float unit;
    private boolean night;
    private boolean animOk = true;
    private long lastFrame;

    NotificationStrip(Context context, Prefs prefs) {
        super(context);
        this.prefs = prefs;
    }

    void setNight(boolean night) {
        this.night = night;
        invalidate();
    }

    void onPrefsChanged() {
        setVisibility(prefs.notifIcons() ? VISIBLE : GONE);
        if (!prefs.notifIcons()) anims.clear();
        else sync(null);
    }

    void setDrift(float dx, float dy) {
        setTranslationX(dx);
        setTranslationY(dy);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        NotifyHub.addListener(this);
        sync(null);
    }

    @Override
    protected void onDetachedFromWindow() {
        NotifyHub.removeListener(this);
        super.onDetachedFromWindow();
    }

    @Override
    public void onChanged(String arrivedPkg) {
        sync(arrivedPkg);
    }

    private boolean animationsAllowed() {
        Context c = getContext();
        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        if (pm != null && pm.isPowerSaveMode()) return false;
        try {
            return Settings.Global.getFloat(c.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f;
        } catch (Exception e) {
            return true;
        }
    }

    private Anim find(String pkg) {
        for (Anim a : anims) if (a.pkg.equals(pkg)) return a;
        return null;
    }

    /** Matches the icons on screen to what the hub says is waiting. */
    private void sync(String arrived) {
        if (!prefs.notifIcons()) return;
        long now = AnimationUtils.currentAnimationTimeMillis();
        animOk = animationsAllowed();
        List<NotifyHub.Entry> snap = NotifyHub.snapshot(NotifyArt.MAX);

        for (Anim a : anims) {
            boolean still = false;
            for (NotifyHub.Entry e : snap) if (e.pkg.equals(a.pkg)) still = true;
            if (!still && a.exit < 0L) a.exit = animOk ? now : now - EXIT_MS;
        }
        for (NotifyHub.Entry e : snap) {
            Anim a = find(e.pkg);
            if (a == null) {
                a = new Anim(e.pkg);
                a.born = animOk ? now : now - POP_MS;
                anims.add(a);
            } else if (a.exit >= 0L) { // it came back while shrinking
                a.exit = -1L;
                a.born = animOk ? now : now - POP_MS;
            } else if (animOk && e.pkg.equals(arrived)) {
                a.bump = now;
            }
            a.icon = e.icon;
            a.letter = e.letter;
        }
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        unit = MeasureSpec.getSize(heightMeasureSpec);
        setMeasuredDimension((int) Math.ceil(NotifyArt.width(unit)), (int) Math.ceil(NotifyArt.height(unit)));
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (unit <= 0f) return;
        long now = AnimationUtils.currentAnimationTimeMillis();
        float dt = lastFrame == 0L ? 16f : Math.min(64f, (float) (now - lastFrame));
        lastFrame = now;
        float slot = NotifyArt.slot(unit);
        boolean busy = false;

        items.clear();
        int idx = 0;
        for (int i = 0; i < anims.size(); i++) {
            Anim a = anims.get(i);
            float target = a.exit < 0L ? idx++ * slot : a.x; // leaving icons stay put while they shrink
            if (!a.placed) {
                a.x = target;
                a.placed = true;
            } else {
                a.x += (target - a.x) * (1f - (float) Math.exp(-dt / 70f)); // time-based glide, not frame-based
                if (Math.abs(target - a.x) > 0.5f) busy = true;
                else a.x = target;
            }

            long born = now - a.born;
            float scale = Util.popScale(born, POP_MS);
            if (born < POP_MS) busy = true;
            if (a.bump >= 0L) {
                long ab = now - a.bump;
                if (ab < BUMP_MS) {
                    scale *= Util.bumpScale(ab, BUMP_MS);
                    busy = true;
                }
            }
            float alpha = 1f;
            if (a.exit >= 0L) {
                long ae = now - a.exit;
                scale *= Util.exitScale(ae, EXIT_MS);
                alpha = 1f - Math.min(1f, ae / (float) EXIT_MS);
                busy = true;
            }
            NotifyArt.Item it = new NotifyArt.Item();
            it.icon = a.icon;
            it.letter = a.letter == null ? "?" : a.letter;
            it.x = a.x;
            it.scale = scale;
            it.alpha = alpha;
            items.add(it);
        }
        for (int i = anims.size() - 1; i >= 0; i--) {
            Anim a = anims.get(i);
            if (a.exit >= 0L && now - a.exit >= EXIT_MS) anims.remove(i);
        }
        NotifyArt.render(c, unit, items, night ? 0.55f : 1f);
        if (busy) postInvalidateOnAnimation(); // next frame, in step with the display
    }
}
