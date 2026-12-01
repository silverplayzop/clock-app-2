package app.landscapeclock;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.WindowInsets;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

import java.util.Calendar;

/**
 * Hosts two ClockViews and slides between faces. The page follows the finger, then settles with a flick-aware
 * animation driven by the display's frame clock (ValueAnimator / Choreographer).
 *
 * <p>Smoothness: while pages move, both are cached as hardware layers (GPU textures). Each frame then only
 * changes two translationX values and composites the textures, so no face is redrawn per frame and the work
 * per frame stays tiny. Layers are dropped again once the pages are at rest.
 */
final class ClockPager extends FrameLayout {

    interface Host {
        void onFaceChanged(int face);

        void onOpenMenu();
    }

    private static final int COUNT = ClockView.NAMES.length;

    private final Prefs prefs;
    private final Host host;
    private final GestureDetector gestures;
    private final int touchSlop;
    private final float flingVelocity;
    private final float maxVelocity;

    private ClockView cur;
    private ClockView other;
    private final BatteryOverlay battery;
    private final NotificationStrip strip;
    private int insL, insT, insR, insB;   // camera-cutout safe area, pixels
    private final Handler drift = new Handler(Looper.getMainLooper());
    private final Runnable driftTick = new Runnable() {
        @Override
        public void run() {
            updateDrift();
            drift.postDelayed(this, 10000L);
        }
    };

    private int face;
    private int otherFace;
    private int dir;              // side the other page sits on: +1 right, -1 left
    private float offset;         // translation of the current page, px
    private boolean pageReady;    // 'other' is prepared, visible and layer-cached
    private boolean dragging;     // a finger is driving the offset
    private float downX, downY, startOffset;
    private VelocityTracker velocity;
    private ValueAnimator settle;

    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener =
            new SharedPreferences.OnSharedPreferenceChangeListener() {
                @Override
                public void onSharedPreferenceChanged(SharedPreferences sp, String key) {
                    refreshFaces(); // any setting change shows up immediately
                }
            };

    ClockPager(Context context, Prefs prefs, Model model, Host host) {
        super(context);
        this.prefs = prefs;
        this.host = host;
        setBackgroundColor(0xFF000000);

        ClockView a = new ClockView(context, prefs, model);
        ClockView b = new ClockView(context, prefs, model);
        addView(a, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        addView(b, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        b.setVisibility(View.INVISIBLE);
        cur = a;
        other = b;
        face = ClockView.clampFace(prefs.face());
        cur.setFaceIndex(face);

        // Small overlays on top of the faces: they animate on their own without redrawing a whole face.
        battery = new BatteryOverlay(context, prefs);
        strip = new NotificationStrip(context, prefs);
        addView(battery, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END));
        addView(strip, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START));
        syncOverlays();

        ViewConfiguration vc = ViewConfiguration.get(context);
        touchSlop = vc.getScaledTouchSlop();
        float density = context.getResources().getDisplayMetrics().density;
        flingVelocity = 400f * density;
        maxVelocity = vc.getScaledMaximumFlingVelocity();

        gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                cur.showHint("Swipe to change face. Press and hold for settings.");
                return true;
            }

            @Override
            public void onLongPress(MotionEvent e) {
                if (!dragging && settle == null) ClockPager.this.host.onOpenMenu();
            }
        });
    }

    // ------------------------------------------------------------------ lifecycle

    void start() {
        cur.start();
        other.start();
        drift.removeCallbacks(driftTick);
        drift.post(driftTick);
    }

    void stop() {
        cur.stop();
        other.stop();
        drift.removeCallbacks(driftTick);
    }

    /** Matches the battery and notification overlays to the face on show and to the current settings. */
    private void syncOverlays() {
        boolean night = cur.isNightFace();
        battery.setFaceStyle(cur.textColor(), night);
        battery.onPrefsChanged();
        strip.setNight(night);
        strip.onPrefsChanged();
        updateDrift();
    }

    /** The Night face drifts a few pixels each minute to protect OLED screens; the overlays follow it. */
    private void updateDrift() {
        float dx = 0f;
        float dy = 0f;
        if (cur.isNightFace() && getHeight() > 0) {
            float[] d = Util.nightDrift(Calendar.getInstance().get(Calendar.MINUTE), getHeight());
            dx = d[0];
            dy = d[1];
        }
        battery.setDrift(dx, dy);
        strip.setDrift(dx, dy);
    }

    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        int l = 0, t = 0, r = 0, b = 0;
        if (Build.VERSION.SDK_INT >= 28) {
            DisplayCutout dc = insets.getDisplayCutout();
            if (dc != null) {
                l = dc.getSafeInsetLeft();
                t = dc.getSafeInsetTop();
                r = dc.getSafeInsetRight();
                b = dc.getSafeInsetBottom();
            }
        }
        applySafeInsets(l, t, r, b);
        return super.onApplyWindowInsets(insets);
    }

    /** Backgrounds fill the whole screen; faces and overlays keep clear of a camera cutout. */
    private void applySafeInsets(int l, int t, int r, int b) {
        if (l == insL && t == insT && r == insR && b == insB) return;
        insL = l;
        insT = t;
        insR = r;
        insB = b;
        cur.setContentInsets(l, t, r, b);
        other.setContentInsets(l, t, r, b);
        LayoutParams bp = (LayoutParams) battery.getLayoutParams();
        bp.rightMargin = r;
        bp.topMargin = t;
        battery.setLayoutParams(bp);
        LayoutParams sp = (LayoutParams) strip.getLayoutParams();
        sp.leftMargin = l;
        sp.topMargin = t;
        strip.setLayoutParams(sp);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        prefs.registerListener(prefListener);
    }

    @Override
    protected void onDetachedFromWindow() {
        prefs.unregisterListener(prefListener);
        interruptSettle();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        interruptSettle();
        resetPages();
    }

    /** Redraws whatever is visible (data or settings changed). */
    void refreshFaces() {
        cur.invalidate();
        if (pageReady) other.invalidate();
        syncOverlays();
    }

    void showHint(String text) {
        cur.showHint(text);
    }

    /** Picks up a face changed elsewhere (the settings page) without animating. */
    void syncFace() {
        int f = ClockView.clampFace(prefs.face());
        if (f == face) return;
        interruptSettle();
        resetPages();
        face = f;
        cur.setFaceIndex(f);
        host.onFaceChanged(f);
        syncOverlays();
    }

    // ------------------------------------------------------------------ touch

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        gestures.onTouchEvent(e);
        if (velocity == null) velocity = VelocityTracker.obtain();
        velocity.addMovement(e);

        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                if (settle != null) {
                    // catch the moving page and carry on dragging from where it is
                    interruptSettle();
                    dragging = true;
                    startOffset = offset;
                } else {
                    dragging = false;
                    startOffset = 0f;
                }
                break;

            case MotionEvent.ACTION_MOVE: {
                float dx = e.getX() - downX;
                float dy = e.getY() - downY;
                if (!dragging && Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy) * 1.2f) {
                    dragging = true;
                    startOffset = 0f;
                    downX = e.getX(); // start from zero so the page does not jump by the slop distance
                    dx = 0f;
                }
                if (dragging) setOffset(startOffset + dx);
                break;
            }

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    velocity.computeCurrentVelocity(1000, maxVelocity);
                    float vx = e.getActionMasked() == MotionEvent.ACTION_CANCEL ? 0f : velocity.getXVelocity();
                    finishDrag(vx);
                }
                dragging = false;
                velocity.recycle();
                velocity = null;
                break;

            default:
                break;
        }
        return true;
    }

    // ------------------------------------------------------------------ paging

    private void setOffset(float o) {
        float w = getWidth();
        if (w <= 0f) return;
        o = Math.max(-w, Math.min(w, o));
        int d = PagerMath.dirFor(o);
        if (d != 0 && (!pageReady || d != dir)) preparePage(d);
        offset = o;
        cur.setTranslationX(o);
        if (pageReady) other.setTranslationX(PagerMath.neighbourOffset(o, dir, w));
    }

    private void preparePage(int d) {
        dir = d;
        otherFace = PagerMath.neighbour(face, d, COUNT);
        other.setFaceIndex(otherFace);
        if (!pageReady) {
            cur.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            other.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            other.setVisibility(View.VISIBLE);
            pageReady = true;
        }
    }

    private void finishDrag(float vx) {
        if (!pageReady) return;
        float w = getWidth();
        boolean commit = PagerMath.shouldCommit(offset, vx, w, flingVelocity);
        animateTo(PagerMath.targetOffset(commit, dir, w), commit, vx);
    }

    private void animateTo(float target, final boolean commit, float vx) {
        interruptSettle();
        float from = offset;
        ValueAnimator a = ValueAnimator.ofFloat(from, target);
        a.setDuration(PagerMath.settleMillis(from, target, vx, getWidth()));
        a.setInterpolator(new DecelerateInterpolator(1.4f));
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                setOffset((Float) animation.getAnimatedValue());
            }
        });
        a.addListener(new AnimatorListenerAdapter() {
            private boolean canceled;

            @Override
            public void onAnimationCancel(Animator animation) {
                canceled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (!canceled) finishSettle(commit);
            }
        });
        settle = a;
        a.start();
    }

    private void finishSettle(boolean commit) {
        settle = null;
        if (commit) {
            ClockView old = cur;
            cur = other;
            other = old;
            face = otherFace;
            prefs.setFace(face);
            host.onFaceChanged(face);
        }
        resetPages();
        if (commit) {
            syncOverlays();
            cur.showHint(ClockView.NAMES[face] + "   " + (face + 1) + " of " + COUNT);
        }
    }

    private void interruptSettle() {
        if (settle != null) {
            ValueAnimator s = settle;
            settle = null;
            s.cancel();
        }
    }

    /** Puts both pages at rest: current page home, other page hidden, GPU layers released. */
    private void resetPages() {
        offset = 0f;
        pageReady = false;
        cur.setTranslationX(0f);
        other.setTranslationX(0f);
        other.setVisibility(View.INVISIBLE);
        cur.setLayerType(View.LAYER_TYPE_NONE, null);
        other.setLayerType(View.LAYER_TYPE_NONE, null);
    }

    /** Slides to a chosen face (used by the settings page). Falls back to an instant change if not showing. */
    void goToFace(int target) {
        target = ClockView.clampFace(target);
        if (target == face) return;
        interruptSettle();
        resetPages();
        float w = getWidth();
        if (w <= 0f || !isShown()) {
            face = target;
            cur.setFaceIndex(face);
            prefs.setFace(face);
            host.onFaceChanged(face);
            return;
        }
        dir = target > face ? 1 : -1;
        otherFace = target;
        other.setFaceIndex(target);
        cur.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        other.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        other.setTranslationX(PagerMath.neighbourOffset(0f, dir, w));
        other.setVisibility(View.VISIBLE);
        pageReady = true;
        animateTo(-dir * w, true, 0f);
    }
}
