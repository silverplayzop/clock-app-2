package app.landscapeclock;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Draws the whole clock screen on a Canvas: one of several watch faces plus the weather, air quality
 * and calendar panel. Updates once per second, aligned to the wall-clock second.
 */
final class ClockView extends View {

    static final String[] NAMES = {
            "Digital", "Terminal", "Dusk", "Classic", "Paper", "Quiet", "Flip", "Ring", "Night"
    };
    static final int FACE_NIGHT = 8;

    // ------------------------------------------------------------------ themes

    private static final Typeface THIN = Typeface.create("sans-serif-thin", Typeface.NORMAL);
    private static final Typeface LIGHT = Typeface.create("sans-serif-light", Typeface.NORMAL);
    private static final Typeface REG = Typeface.create("sans-serif", Typeface.NORMAL);
    private static final Typeface MED = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final Typeface COND_BOLD = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    private static final Typeface MONO = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL);
    private static final Typeface MONO_BOLD = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD);

    private static final class Theme {
        final int bgTop, bgBottom, text, sub, accent, card;
        final boolean light;
        final Typeface timeFace, body, strong;

        Theme(int bgTop, int bgBottom, int text, int sub, int accent, int card, boolean light,
              Typeface timeFace, Typeface body, Typeface strong) {
            this.bgTop = bgTop;
            this.bgBottom = bgBottom;
            this.text = text;
            this.sub = sub;
            this.accent = accent;
            this.card = card;
            this.light = light;
            this.timeFace = timeFace;
            this.body = body;
            this.strong = strong;
        }
    }

    private static final Theme[] THEMES = {
            /* 0 Digital  */ new Theme(0xFF070B18, 0xFF111B3A, 0xFFF2F6FF, 0xFF8FA3CC, 0xFF5CC8FF, 0x14FFFFFF, false, THIN, REG, MED),
            /* 1 Terminal */ new Theme(0xFF010603, 0xFF03120A, 0xFF3DFF8A, 0xFF1E9E52, 0xFFC8FF4D, 0x1A3DFF8A, false, MONO_BOLD, MONO, MONO_BOLD),
            /* 2 Dusk     */ new Theme(0xFF1D0F3A, 0xFF8A2F5B, 0xFFFFF4E8, 0xFFF2B8A8, 0xFFFFC46B, 0x24FFFFFF, false, COND_BOLD, REG, MED),
            /* 3 Classic  */ new Theme(0xFF08090C, 0xFF14161C, 0xFFEDEFF4, 0xFF8C92A3, 0xFFFF4D3D, 0x12FFFFFF, false, LIGHT, REG, MED),
            /* 4 Paper    */ new Theme(0xFFE9EEF2, 0xFFD5DEE6, 0xFF14202B, 0xFF55677A, 0xFFD7263D, 0x0D000000, true, LIGHT, REG, MED),
            /* 5 Quiet    */ new Theme(0xFF000000, 0xFF000000, 0xFFFFFFFF, 0xFF7C8190, 0xFFFFFFFF, 0x14FFFFFF, false, THIN, LIGHT, REG),
            /* 6 Flip     */ new Theme(0xFF0E0F13, 0xFF0E0F13, 0xFFF4F4F4, 0xFF8A8D96, 0xFFFFB020, 0x14FFFFFF, false, MED, REG, MED),
            /* 7 Ring     */ new Theme(0xFF050A14, 0xFF0B1B30, 0xFFEAF6FF, 0xFF7FA0BD, 0xFF2EE6C5, 0x14FFFFFF, false, LIGHT, REG, MED),
            /* 8 Night    */ new Theme(0xFF000000, 0xFF000000, 0xFFC8451F, 0xFF6E2A14, 0xFFC8451F, 0x10C8451F, false, THIN, LIGHT, REG),
    };

    // ------------------------------------------------------------------ state

    private final Prefs prefs;
    private final Model model;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();
    private final Calendar cal = Calendar.getInstance();
    private final SimpleDateFormat fmtLong = new SimpleDateFormat("EEEE, d MMMM", Locale.getDefault());
    private final SimpleDateFormat fmtDay = new SimpleDateFormat("EEE d MMM", Locale.getDefault());
    private final SimpleDateFormat fmt12 = new SimpleDateFormat("h:mm a", Locale.getDefault());
    private final SimpleDateFormat fmt24 = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat fmtWeek = new SimpleDateFormat("EEEE", Locale.getDefault());
    private final SimpleDateFormat fmtDM = new SimpleDateFormat("d MMMM", Locale.getDefault());
    private final SimpleDateFormat fmtShort = new SimpleDateFormat("EEE d", Locale.getDefault());

    private int face;
    private boolean running;
    private long lastBattery;
    private String hint;
    private long hintUntil;
    private long hintStart;
    private final Theme[] themeCache = new Theme[THEMES.length];
    private int themeVer = -1;
    private final Path bolt = new Path();

    private int hour24, hour12, minute, second;
    private boolean pm;

    ClockView(Context context, Prefs prefs, Model model) {
        super(context);
        this.prefs = prefs;
        this.model = model;
        this.face = clampFace(prefs.face());
    }

    static int clampFace(int f) {
        return (f < 0 || f >= NAMES.length) ? 0 : f;
    }

    // ------------------------------------------------------------------ lifecycle / input

    void start() {
        running = true;
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    void stop() {
        running = false;
        handler.removeCallbacks(tick);
    }

    /** Shows a face without touching preferences; the pager and the settings preview decide what is shown. */
    void setFaceIndex(int f) {
        face = clampFace(f);
        invalidate();
    }

    void showHint(String text) {
        hint = text;
        hintStart = System.currentTimeMillis();
        hintUntil = hintStart + 2600L;
        invalidate();
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            long now = System.currentTimeMillis();
            if (now - lastBattery > 30000L) {
                lastBattery = now;
                readBattery();
            }
            invalidate();
            handler.postDelayed(this, 1000L - (now % 1000L) + 2L);
        }
    };

    private void readBattery() {
        try {
            Intent i = getContext().registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (i == null) return;
            int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            int status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            if (level >= 0 && scale > 0) model.batteryPct = Math.round(level * 100f / scale);
            model.charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                    || status == BatteryManager.BATTERY_STATUS_FULL;
        } catch (Exception ignored) {
            // battery info is optional
        }
    }

    // ------------------------------------------------------------------ time helpers

    private void updateTime(long now) {
        TimeZone tz = TimeZone.getDefault();
        cal.setTimeZone(tz);
        cal.setTimeInMillis(now);
        hour24 = cal.get(Calendar.HOUR_OF_DAY);
        minute = cal.get(Calendar.MINUTE);
        second = cal.get(Calendar.SECOND);
        pm = hour24 >= 12;
        hour12 = (hour24 % 12 == 0) ? 12 : hour24 % 12;
        fmtLong.setTimeZone(tz);
        fmtDay.setTimeZone(tz);
        fmt12.setTimeZone(tz);
        fmt24.setTimeZone(tz);
        fmtWeek.setTimeZone(tz);
        fmtDM.setTimeZone(tz);
        fmtShort.setTimeZone(tz);
    }

    private String hhmm(boolean padHour) {
        if (prefs.h24()) return Util.pad2(hour24) + ":" + Util.pad2(minute);
        return (padHour ? Util.pad2(hour12) : String.valueOf(hour12)) + ":" + Util.pad2(minute);
    }

    private String ampm() {
        return prefs.h24() ? "" : (pm ? "PM" : "AM");
    }

    private String clockOf(long t) {
        return (prefs.h24() ? fmt24 : fmt12).format(new Date(t));
    }

    private String deg(double celsius) {
        return String.valueOf(Math.round(prefs.fahrenheit() ? Util.cToF(celsius) : celsius)) + "°";
    }

    private String dayWord(long t, long now) {
        Calendar a = Calendar.getInstance();
        a.setTimeInMillis(now);
        a.set(Calendar.HOUR_OF_DAY, 0);
        a.set(Calendar.MINUTE, 0);
        a.set(Calendar.SECOND, 0);
        a.set(Calendar.MILLISECOND, 0);
        a.add(Calendar.DAY_OF_MONTH, 1);
        long tomorrow = a.getTimeInMillis();
        a.add(Calendar.DAY_OF_MONTH, 1);
        long dayAfter = a.getTimeInMillis();
        if (t < tomorrow) return "Today";
        if (t < dayAfter) return "Tomorrow";
        return fmtDay.format(new Date(t));
    }

    private String whenLabel(Model.Event e, long now) {
        if (e.allDay) {
            if (e.start <= now) return "All day today";
            return dayWord(e.start, now) + ", all day";
        }
        if (e.start <= now) return "Now, until " + clockOf(e.end);
        long mins = (e.start - now) / 60000L;
        if (mins < 60) return "In " + Math.max(1L, mins) + " min, " + clockOf(e.start);
        return dayWord(e.start, now) + ", " + clockOf(e.start);
    }

    private List<Model.Event> upcoming(long now) {
        List<Model.Event> out = new ArrayList<>();
        for (Model.Event e : model.events) {
            if (e.end > now) out.add(e);
        }
        return out;
    }

    private int aqiValue() {
        Model.Air a = model.air;
        if (!a.valid) return -1;
        return prefs.aqiIndia() ? Aqi.india(a.pm25, a.pm10) : a.usAqi;
    }

    // ------------------------------------------------------------------ text helpers

    /** Draws text, shrinking it to fit maxW when maxW > 0. Returns the drawn width. */
    private float text(Canvas c, String s, float x, float y, float size, int color, Typeface tf,
                       Paint.Align align, float maxW) {
        tp.setTypeface(tf);
        tp.setTextSize(size);
        tp.setColor(color);
        tp.setTextAlign(align);
        float w = tp.measureText(s);
        if (maxW > 0 && w > maxW && w > 0) {
            tp.setTextSize(size * maxW / w);
            w = tp.measureText(s);
        }
        c.drawText(s, x, y, tp);
        return w;
    }

    /** Draws text, ellipsizing it to fit maxW. */
    private void textEllipsized(Canvas c, String s, float x, float y, float size, int color, Typeface tf,
                                Paint.Align align, float maxW) {
        tp.setTypeface(tf);
        tp.setTextSize(size);
        tp.setColor(color);
        tp.setTextAlign(align);
        CharSequence t = TextUtils.ellipsize(s, tp, Math.max(1f, maxW), TextUtils.TruncateAt.END);
        c.drawText(t, 0, t.length(), x, y, tp);
    }

    /** Returns the largest size <= size at which s fits within maxW. */
    private float fit(String s, Typeface tf, float size, float maxW) {
        tp.setTypeface(tf);
        tp.setTextSize(size);
        float w = tp.measureText(s);
        return (w > maxW && w > 0) ? size * maxW / w : size;
    }

    private void bar(Canvas c, float x, float y, float w, float h, float frac, int track, int color) {
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        rf.set(x, y, x + w, y + h);
        fill.setColor(track);
        c.drawRoundRect(rf, h / 2f, h / 2f, fill);
        rf.set(x, y, x + Math.max(h, w * frac), y + h);
        fill.setColor(color);
        c.drawRoundRect(rf, h / 2f, h / 2f, fill);
    }

    private void card(Canvas c, float l, float t, float r, float b, float radius, int color) {
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(color);
        rf.set(l, t, r, b);
        c.drawRoundRect(rf, radius, radius, fill);
    }

    // ------------------------------------------------------------------ main draw

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth();
        float h = getHeight();
        if (w < 10f || h < 10f) return;
        long now = System.currentTimeMillis();
        updateTime(now);
        Theme t = themeFor(clampFace(face));

        fill.setStyle(Paint.Style.FILL);
        fill.setStrokeCap(Paint.Cap.BUTT);
        fill.setShader(new LinearGradient(0f, 0f, 0f, h, t.bgTop, t.bgBottom, Shader.TileMode.CLAMP));
        c.drawRect(0f, 0f, w, h, fill);
        fill.setShader(null);

        switch (clampFace(face)) {
            case 0:
            case 1:
            case 2:
                drawDigital(c, w, h, t, now);
                break;
            case 3:
            case 4:
                drawAnalog(c, w, h, t, now);
                break;
            case 5:
                drawQuiet(c, w, h, t, now);
                break;
            case 6:
                drawFlip(c, w, h, t, now);
                break;
            case 7:
                drawRing(c, w, h, t, now);
                break;
            default:
                drawNight(c, w, h, t, now);
                break;
        }
        drawBattery(c, w, h, t);
        drawHint(c, w, h, now);
    }

    private void drawHint(Canvas c, float w, float h, long now) {
        if (hint == null || now > hintUntil) return;
        float a = Util.fadeAlpha(now - hintStart, hintUntil - now, 160L, 380L);
        if (a < 0.02f) {
            postInvalidateOnAnimation();
            return;
        }
        float size = h * 0.040f;
        tp.setTypeface(REG);
        tp.setTextSize(size);
        float tw = tp.measureText(hint) + size * 2.4f;
        float th = size * 2.4f;
        float bottom = h - h * 0.035f;
        card(c, w / 2f - tw / 2f, bottom - th, w / 2f + tw / 2f, bottom, th / 2f,
                Util.withAlpha(0xFF000000, (int) (0xDD * a)));
        text(c, hint, w / 2f, bottom - th / 2f + size * 0.35f, size,
                Util.withAlpha(0xFFFFFFFF, (int) (255 * a)), REG, Paint.Align.CENTER, 0f);
        if (a < 1f) postInvalidateOnAnimation(); // keep frames coming (vsync-aligned) only while fading
    }

    // ------------------------------------------------------------------ themes with per-face overrides

    /** Cached theme for a face: the built-in look plus any colours or fonts the user changed. */
    private Theme themeFor(int f) {
        int ver = prefs.styleVersion();
        if (ver != themeVer) {
            Arrays.fill(themeCache, null);
            themeVer = ver;
        }
        Theme t = themeCache[f];
        if (t == null) {
            t = buildTheme(f);
            themeCache[f] = t;
        }
        return t;
    }

    private Theme buildTheme(int f) {
        Theme b = THEMES[f];
        int bgTop = prefs.color(f, "bgTop", b.bgTop);
        int bgBottom = prefs.color(f, "bgBottom", b.bgBottom);
        boolean bgCustom = prefs.hasColor(f, "bgTop") || prefs.hasColor(f, "bgBottom");
        int card = b.card;
        if (prefs.hasColor(f, "card")) {
            card = Util.withAlpha(prefs.color(f, "card", card), b.card >>> 24); // keep the panel's translucency
        }
        return new Theme(bgTop, bgBottom,
                prefs.color(f, "text", b.text), prefs.color(f, "sub", b.sub), prefs.color(f, "accent", b.accent),
                card,
                bgCustom ? Util.isLightBackground(bgTop, bgBottom) : b.light,
                Fonts.resolve(prefs.font(f, "fTime"), b.timeFace),
                Fonts.resolve(prefs.font(f, "fBody"), b.body),
                Fonts.resolve(prefs.font(f, "fStrong"), b.strong));
    }

    /** Built-in colour for a role, so the settings page can show what "default" looks like. */
    static int defaultColor(int face, String role) {
        Theme b = THEMES[clampFace(face)];
        switch (role) {
            case "text": return b.text;
            case "sub": return b.sub;
            case "accent": return b.accent;
            case "card": return b.card;
            case "bgTop": return b.bgTop;
            default: return b.bgBottom;
        }
    }

    // ------------------------------------------------------------------ battery indicator (all faces)

    /**
     * A proper battery icon with a big percentage, in the top margin on every face. Colour shows the level
     * (green / amber / red) and a bolt appears while charging.
     */
    private void drawBattery(Canvas c, float w, float h, Theme t) {
        if (!prefs.showBattery() || model.batteryPct < 0) return;
        int pct = Math.max(0, Math.min(100, model.batteryPct));
        boolean chg = model.charging;

        float m = h * 0.07f;
        float ih = h * 0.052f;              // icon height
        float iw = ih * 2.0f;               // icon width
        float nub = ih * 0.14f;             // terminal width
        float cy = m * 0.49f;               // centred inside the top margin, clear of every panel
        float right = w - m - nub;
        float left = right - iw;
        float top = cy - ih / 2f;

        c.save();
        if (clampFace(face) == FACE_NIGHT) {  // same burn-in drift as the Night face itself
            float sh = h * 0.006f;
            c.translate(((minute % 5) - 2) * sh, (((minute / 5) % 5) - 2) * sh);
        }
        fill.setShader(null);

        // outline
        float sw = Math.max(2f, ih * 0.10f);
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeWidth(sw);
        fill.setColor(Util.withAlpha(t.text, 0xF0));
        rf.set(left + sw / 2f, top + sw / 2f, right - sw / 2f, top + ih - sw / 2f);
        c.drawRoundRect(rf, ih * 0.22f, ih * 0.22f, fill);

        // terminal
        fill.setStyle(Paint.Style.FILL);
        rf.set(right + nub * 0.1f, cy - ih * 0.17f, right + nub, cy + ih * 0.17f);
        c.drawRoundRect(rf, nub * 0.4f, nub * 0.4f, fill);

        // level
        float pad = sw * 1.7f;
        float fw = Math.max(ih * 0.12f, (iw - 2f * pad) * pct / 100f);
        fill.setColor(Util.batteryColor(pct, chg));
        rf.set(left + pad, top + pad, left + pad + fw, top + ih - pad);
        c.drawRoundRect(rf, ih * 0.12f, ih * 0.12f, fill);

        // charging bolt, to the left of the icon
        float textRight = left - ih * 0.30f;
        if (chg) {
            float bw = ih * 0.55f;
            float bx = left - ih * 0.20f - bw;
            float by = cy - ih / 2f;
            bolt.reset();
            bolt.moveTo(bx + bw * 0.62f, by);
            bolt.lineTo(bx + bw * 0.05f, by + ih * 0.56f);
            bolt.lineTo(bx + bw * 0.45f, by + ih * 0.56f);
            bolt.lineTo(bx + bw * 0.30f, by + ih);
            bolt.lineTo(bx + bw * 0.95f, by + ih * 0.38f);
            bolt.lineTo(bx + bw * 0.53f, by + ih * 0.38f);
            bolt.close();
            fill.setColor(0xFF34C759);
            c.drawPath(bolt, fill);
            textRight = bx - ih * 0.25f;
        }

        // percentage
        if (prefs.batteryPercent()) {
            // low battery tints the number amber/red so it is noticed from across the room
            int numColor = (!chg && pct <= 30) ? Util.batteryColor(pct, false) : t.text;
            text(c, pct + "%", textRight, cy + ih * 0.37f, ih * 1.1f, numColor, MED, Paint.Align.RIGHT, 0f);
        }
        fill.setStyle(Paint.Style.FILL);
        c.restore();
    }

    // ------------------------------------------------------------------ face: Digital / Terminal / Dusk

    private void drawDigital(Canvas c, float w, float h, Theme t, long now) {
        float m = h * 0.07f;
        float panelL = w * 0.60f;
        float zl = m;
        float zr = panelL - m;
        float cx = (zl + zr) / 2f;

        String time = hhmm(false);
        float size = fit(time, t.timeFace, h * 0.60f, zr - zl);
        float base = h * 0.44f + 0.355f * size;
        float tw = text(c, time, cx, base, size, t.text, t.timeFace, Paint.Align.CENTER, 0f);
        float capTop = base - 0.71f * size;

        if (!prefs.h24()) {
            text(c, ampm(), cx + tw / 2f, capTop - h * 0.025f, h * 0.06f, t.accent, t.strong, Paint.Align.RIGHT, 0f);
        }
        float left = cx - tw / 2f;
        float barY = base + h * 0.045f;
        if (prefs.showSeconds()) {
            bar(c, left, barY, tw, h * 0.010f, (second + 1) / 60f, Util.withAlpha(t.text, 0x2A), t.accent);
        }
        float lineBase = barY + h * 0.095f;
        float ds = h * 0.056f;
        float secW = 0f;
        if (prefs.showSeconds()) {
            secW = text(c, ":" + Util.pad2(second), left + tw, lineBase, ds, t.accent, t.strong, Paint.Align.RIGHT, 0f);
        }
        text(c, fmtLong.format(new Date(now)), left, lineBase, ds, t.sub, t.body, Paint.Align.LEFT, tw - secW - ds);

        card(c, panelL, m, w - m, h - m, h * 0.035f, t.card);
        drawPanel(c, panelL, m, w - m, h - m, t, now);
    }

    // ------------------------------------------------------------------ face: Classic / Paper (analog)

    private void hand(Canvas c, float cx, float cy, float angle, float len, float tail, float width, int color) {
        c.save();
        c.rotate(angle, cx, cy);
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeCap(Paint.Cap.ROUND);
        fill.setStrokeWidth(width);
        fill.setColor(color);
        c.drawLine(cx, cy + tail, cx, cy - len, fill);
        c.restore();
        fill.setStyle(Paint.Style.FILL);
        fill.setStrokeCap(Paint.Cap.BUTT);
    }

    private void drawAnalog(Canvas c, float w, float h, Theme t, long now) {
        float m = h * 0.07f;
        float r = Math.min(h * 0.43f, w * 0.27f);
        float cx = Math.max(r + m, w * 0.28f);
        float cy = h / 2f;

        // dial
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(t.light ? 0xFFFFFFFF : 0xFF0F1116);
        c.drawCircle(cx, cy, r, fill);
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeWidth(r * 0.025f);
        fill.setColor(Util.withAlpha(t.text, 0x99));
        c.drawCircle(cx, cy, r, fill);

        fill.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < 60; i++) {
            boolean big = i % 5 == 0;
            float a = (float) Math.toRadians(i * 6.0);
            float sa = (float) Math.sin(a);
            float ca = (float) Math.cos(a);
            float r0 = r * (big ? 0.85f : 0.915f);
            float r1 = r * 0.955f;
            fill.setStrokeWidth(r * (big ? 0.028f : 0.010f));
            fill.setColor(big ? t.text : t.sub);
            c.drawLine(cx + sa * r0, cy - ca * r0, cx + sa * r1, cy - ca * r1, fill);
        }
        fill.setStrokeCap(Paint.Cap.BUTT);
        fill.setStyle(Paint.Style.FILL);

        for (int n = 1; n <= 12; n++) {
            float a = (float) Math.toRadians(n * 30.0);
            float ns = r * 0.14f;
            float x = cx + (float) Math.sin(a) * r * 0.71f;
            float y = cy - (float) Math.cos(a) * r * 0.71f;
            text(c, String.valueOf(n), x, y + 0.355f * ns, ns, t.text, t.strong, Paint.Align.CENTER, 0f);
        }

        // complications
        Model.Weather wx = model.weather;
        if (wx.valid) {
            text(c, deg(wx.temp) + (prefs.fahrenheit() ? "F" : "C"), cx, cy - r * 0.34f, r * 0.12f,
                    t.sub, t.body, Paint.Align.CENTER, r * 0.5f);
        }
        text(c, fmtShort.format(new Date(now)), cx, cy + r * 0.42f, r * 0.12f, t.sub, t.body,
                Paint.Align.CENTER, r * 0.5f);

        // hands
        float hourA = (hour12 + minute / 60f + second / 3600f) * 30f;
        float minA = (minute + second / 60f) * 6f;
        hand(c, cx, cy, hourA, r * 0.50f, r * 0.06f, r * 0.050f, t.text);
        hand(c, cx, cy, minA, r * 0.77f, r * 0.06f, r * 0.034f, t.text);
        if (prefs.showSeconds()) {
            hand(c, cx, cy, second * 6f, r * 0.86f, r * 0.17f, r * 0.012f, t.accent);
        }
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(t.accent);
        c.drawCircle(cx, cy, r * 0.04f, fill);

        // right side: digital time, date, panel
        float rl = cx + r + m * 1.1f;
        float rr = w - m;
        String time = hhmm(false);
        float size = fit(time, t.timeFace, h * 0.17f, (rr - rl) * 0.80f);
        float base = m + size * 0.74f;
        float tw = text(c, time, rl, base, size, t.text, t.timeFace, Paint.Align.LEFT, 0f);
        if (!prefs.h24()) {
            text(c, ampm(), rl + tw + size * 0.12f, base, size * 0.34f, t.accent, t.strong, Paint.Align.LEFT, 0f);
        }
        float dateBase = base + h * 0.075f;
        text(c, fmtLong.format(new Date(now)), rl, dateBase, h * 0.048f, t.sub, t.body, Paint.Align.LEFT, rr - rl);

        float pt = dateBase + h * 0.035f;
        card(c, rl, pt, rr, h - m, h * 0.035f, t.card);
        drawPanel(c, rl, pt, rr, h - m, t, now);
    }

    // ------------------------------------------------------------------ face: Quiet (minimal)

    private void drawQuiet(Canvas c, float w, float h, Theme t, long now) {
        float m = h * 0.07f;
        float cx = w / 2f;
        text(c, fmtLong.format(new Date(now)), cx, m + h * 0.05f, h * 0.05f, t.sub, t.body,
                Paint.Align.CENTER, w * 0.8f);

        String time = hhmm(false);
        float maxW = w * (prefs.h24() ? 0.88f : 0.80f);
        float size = fit(time, t.timeFace, h * 0.58f, maxW);
        float base = h * 0.43f + 0.355f * size;
        float tw = text(c, time, cx, base, size, t.text, t.timeFace, Paint.Align.CENTER, 0f);
        if (!prefs.h24()) {
            text(c, ampm(), cx + tw / 2f + h * 0.02f, base - 0.71f * size + h * 0.06f, h * 0.06f, t.sub, t.body,
                    Paint.Align.LEFT, 0f);
        }
        if (prefs.showSeconds()) {
            bar(c, cx - tw / 2f, base + h * 0.05f, tw, h * 0.006f, (second + 1) / 60f,
                    Util.withAlpha(t.text, 0x26), t.text);
        }
        drawChips(c, w * 0.06f, h * 0.745f, w * 0.94f, h - m, t, now);
    }

    // ------------------------------------------------------------------ face: Flip

    private void flipCard(Canvas c, float x, float y, float cw, float ch, String digit, Theme t) {
        float radius = cw * 0.10f;
        card(c, x, y, x + cw, y + ch, radius, 0xFF1A1D24);
        c.save();
        c.clipRect(x, y, x + cw, y + ch / 2f);
        card(c, x, y, x + cw, y + ch, radius, 0xFF22262F);
        c.restore();
        float size = ch * 0.80f;
        text(c, digit, x + cw / 2f, y + ch / 2f + 0.355f * size, size, t.text, t.timeFace, Paint.Align.CENTER, 0f);
        float th = Math.max(2f, ch * 0.012f);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(0xFF000000);
        c.drawRect(x, y + ch / 2f - th / 2f, x + cw, y + ch / 2f + th / 2f, fill);
    }

    private void drawFlip(Canvas c, float w, float h, Theme t, long now) {
        float m = h * 0.07f;
        text(c, fmtLong.format(new Date(now)), w / 2f, m + h * 0.05f, h * 0.05f, t.sub, t.body,
                Paint.Align.CENTER, w * 0.8f);

        float ch = Math.min(h * 0.41f, (w - 2f * m) / 3.5f);
        float cw = ch * 0.74f;
        float g = ch * 0.06f;
        float colonGap = ch * 0.30f;
        float total = 4f * cw + 2f * g + colonGap;
        float x = (w - total) / 2f;
        float y = h * 0.18f;

        String hh = Util.pad2(prefs.h24() ? hour24 : hour12);
        String mm = Util.pad2(minute);
        flipCard(c, x, y, cw, ch, hh.substring(0, 1), t);
        x += cw + g;
        flipCard(c, x, y, cw, ch, hh.substring(1, 2), t);
        x += cw;

        fill.setStyle(Paint.Style.FILL);
        fill.setColor(t.accent);
        c.drawCircle(x + colonGap / 2f, y + ch * 0.37f, ch * 0.035f, fill);
        c.drawCircle(x + colonGap / 2f, y + ch * 0.63f, ch * 0.035f, fill);
        x += colonGap;

        flipCard(c, x, y, cw, ch, mm.substring(0, 1), t);
        x += cw + g;
        flipCard(c, x, y, cw, ch, mm.substring(1, 2), t);

        float left = (w - total) / 2f;
        float barY = y + ch + h * 0.035f;
        if (prefs.showSeconds()) {
            bar(c, left, barY, total, h * 0.008f, (second + 1) / 60f, Util.withAlpha(t.text, 0x22), t.accent);
        }
        if (!prefs.h24()) {
            text(c, ampm(), left + total, barY + h * 0.065f, h * 0.045f, t.accent, t.strong, Paint.Align.RIGHT, 0f);
        }
        drawChips(c, w * 0.06f, h * 0.745f, w * 0.94f, h - m, t, now);
    }

    // ------------------------------------------------------------------ face: Ring

    private void drawRing(Canvas c, float w, float h, Theme t, long now) {
        float m = h * 0.07f;
        float r = Math.min(h * 0.42f, w * 0.25f);
        float cx = Math.max(r + m, w * 0.27f);
        float cy = h / 2f;
        float sw = r * 0.07f;

        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeWidth(sw);
        fill.setStrokeCap(Paint.Cap.BUTT);
        fill.setColor(Util.withAlpha(t.text, 0x24));
        c.drawCircle(cx, cy, r - sw / 2f, fill);

        float sweep = prefs.showSeconds() ? (second + 1) * 6f : 360f;
        fill.setColor(t.accent);
        fill.setStrokeCap(Paint.Cap.ROUND);
        rf.set(cx - r + sw / 2f, cy - r + sw / 2f, cx + r - sw / 2f, cy + r - sw / 2f);
        c.drawArc(rf, -90f, sweep, false, fill);
        fill.setStyle(Paint.Style.FILL);
        fill.setStrokeCap(Paint.Cap.BUTT);

        text(c, fmtWeek.format(new Date(now)), cx, cy - r * 0.36f, r * 0.12f, t.sub, t.body,
                Paint.Align.CENTER, r * 1.3f);
        String time = hhmm(false);
        float size = fit(time, t.timeFace, r * 0.58f, r * 1.45f);
        text(c, time, cx, cy + 0.355f * size, size, t.text, t.timeFace, Paint.Align.CENTER, 0f);
        if (!prefs.h24()) {
            text(c, ampm(), cx, cy + r * 0.34f, r * 0.10f, t.accent, t.strong, Paint.Align.CENTER, 0f);
        }
        text(c, fmtDM.format(new Date(now)), cx, cy + r * 0.52f, r * 0.12f, t.sub, t.body,
                Paint.Align.CENTER, r * 1.3f);

        float pl = cx + r + m;
        card(c, pl, m, w - m, h - m, h * 0.035f, t.card);
        drawPanel(c, pl, m, w - m, h - m, t, now);
    }

    // ------------------------------------------------------------------ face: Night

    private void drawNight(Canvas c, float w, float h, Theme t, long now) {
        float m = h * 0.07f;
        float sh = h * 0.006f; // tiny drift to protect OLED screens from burn-in
        c.save();
        c.translate(((minute % 5) - 2) * sh, (((minute / 5) % 5) - 2) * sh);

        float cx = w / 2f;
        String time = hhmm(false);
        float size = fit(time, t.timeFace, h * 0.62f, w * (prefs.h24() ? 0.80f : 0.74f));
        float base = h * 0.49f + 0.355f * size;
        float tw = text(c, time, cx, base, size, t.text, t.timeFace, Paint.Align.CENTER, 0f);
        if (!prefs.h24()) {
            text(c, ampm(), cx + tw / 2f + h * 0.02f, base, h * 0.06f, t.sub, t.body, Paint.Align.LEFT, 0f);
        }
        text(c, fmtLong.format(new Date(now)), cx, base + h * 0.12f, h * 0.055f, t.sub, t.body,
                Paint.Align.CENTER, w * 0.8f);

        StringBuilder left = new StringBuilder();
        Model.Weather wx = model.weather;
        if (wx.valid) {
            left.append(deg(wx.temp)).append(prefs.fahrenheit() ? "F" : "C").append("   ")
                    .append(Wmo.describe(wx.code));
        }
        int aqi = aqiValue();
        if (aqi >= 0) {
            if (left.length() > 0) left.append("   ");
            left.append("AQI ").append(aqi);
        }
        float yb = h - m;
        float ss = h * 0.045f;
        text(c, left.toString(), m, yb, ss, t.sub, t.body, Paint.Align.LEFT, w * 0.50f);

        List<Model.Event> ev = upcoming(now);
        if (!ev.isEmpty()) {
            Model.Event e = ev.get(0);
            textEllipsized(c, whenLabel(e, now) + "  " + e.title, w - m, yb, ss, t.sub, t.body,
                    Paint.Align.RIGHT, w * 0.42f);
        }
        c.restore();
    }

    // ------------------------------------------------------------------ shared: panel and blocks

    /** The big info panel: weather, air quality, upcoming events and a footer. */
    private void drawPanel(Canvas c, float l, float t0, float r, float b, Theme t, long now) {
        float ph = b - t0;
        float pad = ph * 0.045f;
        float x0 = l + pad;
        float x1 = r - pad;
        float y = t0 + pad;
        float inner = ph - 2f * pad;
        float gap = inner * 0.030f;
        float wh = inner * 0.27f;
        float ah = inner * 0.16f;
        float fh = inner * 0.065f;

        drawWeather(c, x0, y, x1, y + wh, t);
        y += wh + gap;
        drawAqi(c, x0, y, x1, y + ah, t);
        y += ah + gap;
        float evBottom = b - pad - fh - gap;
        drawEvents(c, x0, y, x1, evBottom, t, now, 99);
        drawFooter(c, x0, evBottom + gap, x1, b - pad, t);
    }

    /** Three side-by-side blocks (weather, air quality, next event) for the wide faces. */
    private void drawChips(Canvas c, float x0, float y0, float x1, float y1, Theme t, long now) {
        float gap = (x1 - x0) * 0.03f;
        float cw = ((x1 - x0) - 2f * gap) / 3f;
        drawWeather(c, x0, y0, x0 + cw, y1, t);
        drawAqi(c, x0 + cw + gap, y0, x0 + 2f * cw + gap, y1, t);
        drawEvents(c, x0 + 2f * (cw + gap), y0, x1, y1, t, now, 1);
    }

    private void drawWeather(Canvas c, float x0, float y0, float x1, float y1, Theme t) {
        Model.Weather wx = model.weather;
        float h = y1 - y0;
        float wd = x1 - x0;
        if (!wx.valid) {
            text(c, model.weatherStatus, x0, y0 + h * 0.55f, h * 0.22f, t.sub, t.body, Paint.Align.LEFT, wd);
            return;
        }
        float icon = Math.min(h * 0.92f, wd * 0.34f);
        WeatherIcons.draw(c, x0 + icon / 2f, y0 + h / 2f, icon, wx.code, wx.isDay, t.light, fill);
        fill.setStyle(Paint.Style.FILL);
        fill.setStrokeCap(Paint.Cap.BUTT);

        float tx = x0 + icon + h * 0.12f;
        float tw = x1 - tx;
        boolean f = prefs.fahrenheit();
        String num = String.valueOf(Math.round(f ? Util.cToF(wx.temp) : wx.temp));
        String unit = f ? "°F" : "°C";
        float numSize = h * 0.56f;
        float unitSize = numSize * 0.42f;
        tp.setTypeface(t.strong);
        tp.setTextSize(numSize);
        float nw = tp.measureText(num);
        tp.setTextSize(unitSize);
        float uw = tp.measureText(unit);
        float scale = Math.min(1f, tw / (nw + uw + h * 0.05f));
        numSize *= scale;
        unitSize *= scale;
        float base = y0 + h * 0.52f;
        float drawn = text(c, num, tx, base, numSize, t.text, t.strong, Paint.Align.LEFT, 0f);
        text(c, unit, tx + drawn + h * 0.03f, base - numSize * 0.71f + unitSize * 0.85f, unitSize, t.sub, t.body,
                Paint.Align.LEFT, 0f);

        text(c, Wmo.describe(wx.code) + ", feels " + deg(wx.feels), tx, y0 + h * 0.75f, h * 0.165f, t.text, t.body,
                Paint.Align.LEFT, tw);
        double wind = f ? Util.kmhToMph(wx.wind) : wx.wind;
        String l3 = "High " + deg(wx.high) + "   Low " + deg(wx.low) + "   " + wx.humidity + "% humidity   "
                + Math.round(wind) + (f ? " mph" : " km/h");
        text(c, l3, tx, y0 + h * 0.95f, h * 0.145f, t.sub, t.body, Paint.Align.LEFT, tw);
    }

    private void drawAqi(Canvas c, float x0, float y0, float x1, float y1, Theme t) {
        float h = y1 - y0;
        float wd = x1 - x0;
        int value = aqiValue();
        if (value < 0) {
            text(c, "Air quality unavailable", x0, y0 + h * 0.58f, h * 0.26f, t.sub, t.body, Paint.Align.LEFT, wd);
            return;
        }
        boolean in = prefs.aqiIndia();
        int level = Aqi.level(value, in);
        int col = Aqi.COLORS[level];

        float pw = Math.min(h * 1.6f, wd * 0.38f);
        float ph = h * 0.86f;
        float top = y0 + (h - ph) / 2f;
        card(c, x0, top, x0 + pw, top + ph, ph / 2f, col);
        float ns = ph * 0.52f;
        text(c, String.valueOf(value), x0 + pw / 2f, top + ph / 2f + 0.355f * ns, ns, Aqi.textColorOn(level),
                t.strong, Paint.Align.CENTER, pw * 0.78f);

        float tx = x0 + pw + h * 0.16f;
        float tw = x1 - tx;
        text(c, Aqi.name(level, in), tx, y0 + h * 0.47f, h * 0.30f, t.text, t.strong, Paint.Align.LEFT, tw);
        Model.Air a = model.air;
        StringBuilder sb = new StringBuilder(in ? "India AQI (est.)" : "US AQI");
        if (!Double.isNaN(a.pm25)) sb.append("   PM2.5 ").append(Math.round(a.pm25));
        if (!Double.isNaN(a.pm10)) sb.append("   PM10 ").append(Math.round(a.pm10));
        text(c, sb.toString(), tx, y0 + h * 0.82f, h * 0.21f, t.sub, t.body, Paint.Align.LEFT, tw);
    }

    private void drawEvents(Canvas c, float x0, float y0, float x1, float y1, Theme t, long now, int maxRows) {
        float h = y1 - y0;
        float wd = x1 - x0;
        float baseRow = getHeight() * 0.100f;
        float headH = baseRow * 0.5f;
        if (h < headH * 1.2f) return;

        text(c, "Upcoming", x0, y0 + headH * 0.78f, headH * 0.70f, t.accent, t.strong, Paint.Align.LEFT, wd * 0.6f);

        if (!model.calendarGranted) {
            text(c, "Calendar is off. Hold the screen, then tap Permissions.", x0, y0 + headH + baseRow * 0.55f,
                    baseRow * 0.30f, t.sub, t.body, Paint.Align.LEFT, wd);
            return;
        }
        List<Model.Event> ev = upcoming(now);
        if (ev.isEmpty()) {
            text(c, "Nothing coming up", x0, y0 + headH + baseRow * 0.58f, baseRow * 0.36f, t.sub, t.body,
                    Paint.Align.LEFT, wd);
            return;
        }
        // Rows may shrink to 80% of their ideal height so one more event fits; spare room stretches them a little.
        float avail = h - headH;
        int n = (int) (avail / (baseRow * 0.8f));
        n = Math.min(Math.min(n, maxRows), ev.size());
        if (n < 1) n = (avail >= baseRow * 0.6f) ? 1 : 0;
        float rowH = n > 0 ? Math.min(baseRow * 1.12f, avail / n) : baseRow;

        for (int i = 0; i < n; i++) {
            Model.Event e = ev.get(i);
            float ry = y0 + headH + i * rowH;
            float bw = Math.max(3f, rowH * 0.06f);
            card(c, x0, ry + rowH * 0.08f, x0 + bw, ry + rowH * 0.84f, bw / 2f, t.accent);
            float tx = x0 + bw + rowH * 0.16f;
            float tw = x1 - tx;
            text(c, whenLabel(e, now), tx, ry + rowH * 0.33f, rowH * 0.28f, t.sub, t.body, Paint.Align.LEFT, tw);
            textEllipsized(c, e.title, tx, ry + rowH * 0.78f, rowH * 0.37f, t.text, t.body, Paint.Align.LEFT, tw);
        }
        if (ev.size() > n) {
            text(c, "+" + (ev.size() - n) + " more", x1, y0 + headH * 0.78f, headH * 0.58f, t.sub, t.body,
                    Paint.Align.RIGHT, wd * 0.35f);
        }
    }

    private void drawFooter(Canvas c, float x0, float y0, float x1, float y1, Theme t) {
        float h = y1 - y0;
        float base = y0 + h * 0.74f;
        float size = h * 0.66f;

        StringBuilder sb = new StringBuilder();
        if (model.place != null && !model.place.isEmpty()) sb.append(model.place);
        Model.Weather wx = model.weather;
        if (wx.valid && wx.sunrise > 0 && wx.sunset > 0) {
            if (sb.length() > 0) sb.append("   ");
            sb.append("Sunrise ").append(clockOf(wx.sunrise)).append("   Sunset ").append(clockOf(wx.sunset));
        }
        String left = sb.toString();

        float bw = 0f;
        text(c, left, x0, base, size, t.sub, t.body, Paint.Align.LEFT, (x1 - x0) - bw - h * 0.6f);
    }
}
