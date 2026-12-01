package app.landscapeclock;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Which apps currently have notifications waiting. Fed by NotifyService, shown by NotificationStrip. */
final class NotifyHub {

    /** Called on the main thread; {@code arrivedPkg} is the app that just posted, or null for a bulk change. */
    interface Listener {
        void onChanged(String arrivedPkg);
    }

    static final class Entry {
        final String pkg;
        int count;
        long last;
        Bitmap icon;
        String letter = "?";

        Entry(String pkg) {
            this.pkg = pkg;
        }
    }

    private static final Object LOCK = new Object();
    private static final LinkedHashMap<String, Entry> BY_PKG = new LinkedHashMap<>();
    private static final HashMap<String, String> KEY_TO_PKG = new HashMap<>();
    private static final HashMap<String, Bitmap> ICONS = new HashMap<>();
    private static final HashMap<String, String> LETTERS = new HashMap<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final CopyOnWriteArrayList<Listener> LISTENERS = new CopyOnWriteArrayList<>();

    private NotifyHub() {}

    static void addListener(Listener l) {
        if (!LISTENERS.contains(l)) LISTENERS.add(l);
    }

    static void removeListener(Listener l) {
        LISTENERS.remove(l);
    }

    /** A notification was posted or updated. */
    static void add(Context ctx, String key, String pkg) {
        synchronized (LOCK) {
            KEY_TO_PKG.put(key, pkg);
            Entry e = BY_PKG.get(pkg);
            if (e == null) {
                e = new Entry(pkg);
                e.icon = iconFor(ctx, pkg);
                e.letter = letterFor(ctx, pkg);
                BY_PKG.put(pkg, e);
            }
            e.count = countOf(pkg);
            e.last = System.currentTimeMillis();
        }
        fire(pkg);
    }

    /** A notification was dismissed or cleared. */
    static void remove(String key) {
        boolean changed = false;
        synchronized (LOCK) {
            String pkg = KEY_TO_PKG.remove(key);
            if (pkg != null) {
                int n = countOf(pkg);
                if (n == 0) BY_PKG.remove(pkg);
                else BY_PKG.get(pkg).count = n;
                changed = true;
            }
        }
        if (changed) fire(null);
    }

    static void clear() {
        synchronized (LOCK) {
            BY_PKG.clear();
            KEY_TO_PKG.clear();
        }
        fire(null);
    }

    /** Up to {@code max} apps, most recent first. */
    static List<Entry> snapshot(int max) {
        ArrayList<Entry> out;
        synchronized (LOCK) {
            out = new ArrayList<>(BY_PKG.values());
        }
        Collections.sort(out, new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                return Long.compare(b.last, a.last);
            }
        });
        return out.size() > max ? new ArrayList<>(out.subList(0, max)) : out;
    }

    private static int countOf(String pkg) {
        int n = 0;
        for (String p : KEY_TO_PKG.values()) if (p.equals(pkg)) n++;
        return n;
    }

    private static void fire(final String arrived) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                for (Listener l : LISTENERS) l.onChanged(arrived);
            }
        });
    }

    // ------------------------------------------------------------------ app icons

    private static Bitmap iconFor(Context ctx, String pkg) {
        Bitmap b = ICONS.get(pkg);
        if (b != null) return b;
        try {
            Drawable d = ctx.getPackageManager().getApplicationIcon(pkg);
            int px = 128;
            b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, px, px);
            d.draw(new Canvas(b));
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return null; // the strip draws a letter badge instead
        }
        if (ICONS.size() > 40) ICONS.clear();
        ICONS.put(pkg, b);
        return b;
    }

    private static String letterFor(Context ctx, String pkg) {
        String l = LETTERS.get(pkg);
        if (l != null) return l;
        String label = null;
        try {
            PackageManager pm = ctx.getPackageManager();
            label = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
            // fall back to the package name below
        }
        if (label == null || label.trim().isEmpty()) {
            int dot = pkg.lastIndexOf('.');
            label = dot >= 0 && dot + 1 < pkg.length() ? pkg.substring(dot + 1) : pkg;
        }
        l = label.trim().substring(0, 1).toUpperCase(java.util.Locale.ROOT);
        LETTERS.put(pkg, l);
        return l;
    }
}
