package app.landscapeclock;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.os.BatteryManager;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.view.animation.AnimationUtils;

/**
 * The battery indicator as its own small view on top of the faces. Because it is separate and only as big as the
 * indicator, animating it while charging redraws a few dozen pixels per frame instead of a whole face, which is
 * what lets the charging animation run at the display's full frame rate without heating the phone.
 */
final class BatteryOverlay extends View {
    private final Prefs prefs;
    private int pct = -1;
    private boolean charging;
    private int textColor = 0xFFFFFFFF;
    private boolean night;
    private boolean animate;
    private float unit;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            read(intent);
        }
    };

    BatteryOverlay(Context context, Prefs prefs) {
        super(context);
        this.prefs = prefs;
    }

    /** The face under the indicator decides the text colour; the Night face dims it and drops the animation. */
    void setFaceStyle(int textColor, boolean night) {
        this.textColor = textColor;
        this.night = night;
        setAlpha(night ? 0.55f : 1f);
        updateAnimate();
        invalidate();
    }

    /** Applies visibility and size settings (call after any preference changed). */
    void onPrefsChanged() {
        setVisibility(prefs.showBattery() ? VISIBLE : GONE);
        updateAnimate();
        requestLayout();
        invalidate();
    }

    /** Burn-in drift for the Night face, in pixels. */
    void setDrift(float dx, float dy) {
        setTranslationX(dx);
        setTranslationY(dy);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        Intent sticky = getContext().registerReceiver(receiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (sticky != null) read(sticky);
    }

    @Override
    protected void onDetachedFromWindow() {
        try {
            getContext().unregisterReceiver(receiver);
        } catch (IllegalArgumentException ignored) {
            // already unregistered
        }
        super.onDetachedFromWindow();
    }

    private void read(Intent i) {
        int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        pct = (level >= 0 && scale > 0) ? Math.round(level * 100f / scale) : -1;
        charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
        updateAnimate();
        invalidate();
    }

    /** Animation runs only while charging, and not on the Night face, in battery saver, or with animations off. */
    private void updateAnimate() {
        animate = charging && prefs.chargeAnim() && !night && animationsAllowed();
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

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        unit = MeasureSpec.getSize(heightMeasureSpec);
        setMeasuredDimension((int) Math.ceil(BatteryArt.width(unit, prefs.batterySize(), prefs.batteryPercent())),
                (int) Math.ceil(BatteryArt.height(unit)));
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (pct < 0 || unit <= 0f) return;
        BatteryArt.render(c, unit, prefs.batterySize(), pct, charging, textColor, prefs.batteryPercent(),
                AnimationUtils.currentAnimationTimeMillis(), animate);
        if (animate) postInvalidateOnAnimation(); // next frame, aligned with the display's refresh
    }
}
