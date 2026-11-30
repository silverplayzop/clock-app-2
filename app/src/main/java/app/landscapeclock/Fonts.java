package app.landscapeclock;

import android.graphics.Typeface;

/** The handful of built-in Android typefaces offered in face customisation. */
final class Fonts {
    static final String[] IDS = {
            "thin", "light", "regular", "medium", "black", "condensed", "condensed-bold",
            "serif", "mono", "mono-bold", "casual", "cursive"
    };
    static final String[] LABELS = {
            "Thin", "Light", "Regular", "Medium", "Black", "Condensed", "Condensed bold",
            "Serif", "Monospace", "Monospace bold", "Casual", "Handwriting"
    };

    private static final Typeface[] FACES = {
            Typeface.create("sans-serif-thin", Typeface.NORMAL),
            Typeface.create("sans-serif-light", Typeface.NORMAL),
            Typeface.create("sans-serif", Typeface.NORMAL),
            Typeface.create("sans-serif-medium", Typeface.NORMAL),
            Typeface.create("sans-serif-black", Typeface.NORMAL),
            Typeface.create("sans-serif-condensed", Typeface.NORMAL),
            Typeface.create("sans-serif-condensed", Typeface.BOLD),
            Typeface.create("serif", Typeface.NORMAL),
            Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL),
            Typeface.create(Typeface.MONOSPACE, Typeface.BOLD),
            Typeface.create("casual", Typeface.NORMAL),
            Typeface.create("cursive", Typeface.NORMAL),
    };

    private Fonts() {}

    static Typeface get(String id) {
        for (int i = 0; i < IDS.length; i++) {
            if (IDS[i].equals(id)) return FACES[i];
        }
        return null;
    }

    /** The typeface for a saved id, or {@code fallback} when nothing (or something unknown) is saved. */
    static Typeface resolve(String id, Typeface fallback) {
        Typeface t = id == null ? null : get(id);
        return t != null ? t : fallback;
    }

    static String label(String id) {
        for (int i = 0; i < IDS.length; i++) {
            if (IDS[i].equals(id)) return LABELS[i];
        }
        return "Default";
    }
}
