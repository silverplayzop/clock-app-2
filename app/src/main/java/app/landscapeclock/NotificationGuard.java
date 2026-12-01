package app.landscapeclock;

import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;

/**
 * Hides the system's pop-up notifications while the clock is open, using Do Not Disturb's visual rules.
 *
 * <p>Android gives apps no direct way to stop other apps' pop-ups, so this switches on Do Not Disturb in a mode that
 * lets calls, repeat callers, alarms and media through and suppresses the pop-up for everything else. Messages and
 * other app sounds are therefore silent while the clock is open. Your own Do Not Disturb setup is saved first and put
 * back as soon as the clock is left; if something goes wrong the saved copy is restored the next time it runs.
 */
final class NotificationGuard {
    private NotificationGuard() {}

    private static NotificationManager nm(Context c) {
        return (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
    }

    static boolean hasAccess(Context c) {
        NotificationManager m = nm(c);
        return m != null && m.isNotificationPolicyAccessGranted();
    }

    /** True while we have changed Do Not Disturb and not yet put it back. */
    static boolean engaged(Prefs prefs) {
        return prefs.dndSaved() != null;
    }

    static void engage(Context c, Prefs prefs) {
        NotificationManager m = nm(c);
        if (m == null || !m.isNotificationPolicyAccessGranted() || engaged(prefs)) return;
        if (m.getCurrentInterruptionFilter() != NotificationManager.INTERRUPTION_FILTER_ALL) return; // already in DND: leave it alone
        try {
            NotificationManager.Policy old = m.getNotificationPolicy();
            int conv = Build.VERSION.SDK_INT >= 30 ? old.priorityConversationSenders : 0;
            prefs.setDndSaved(new int[]{m.getCurrentInterruptionFilter(), old.priorityCategories,
                    old.priorityCallSenders, old.priorityMessageSenders, old.suppressedVisualEffects, conv});

            int categories = NotificationManager.Policy.PRIORITY_CATEGORY_CALLS
                    | NotificationManager.Policy.PRIORITY_CATEGORY_REPEAT_CALLERS
                    | NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS
                    | NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA;
            int effects = Build.VERSION.SDK_INT >= 28
                    ? NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK
                    : NotificationManager.Policy.SUPPRESSED_EFFECT_SCREEN_ON;
            m.setNotificationPolicy(new NotificationManager.Policy(categories,
                    NotificationManager.Policy.PRIORITY_SENDERS_ANY, NotificationManager.Policy.PRIORITY_SENDERS_ANY,
                    effects));
            m.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY);
        } catch (SecurityException e) {
            restore(c, prefs); // could not finish: put back whatever we did change
        }
    }

    /** Puts the user's Do Not Disturb setup back exactly as it was. Safe to call at any time. */
    static void release(Context c, Prefs prefs) {
        int[] saved = prefs.dndSaved();
        if (saved == null) return;
        restore(c, prefs);
    }

    private static void restore(Context c, Prefs prefs) {
        int[] saved = prefs.dndSaved();
        NotificationManager m = nm(c);
        if (saved == null || m == null) return;
        try {
            if (m.isNotificationPolicyAccessGranted()) {
                NotificationManager.Policy p = Build.VERSION.SDK_INT >= 30
                        ? new NotificationManager.Policy(saved[1], saved[2], saved[3], saved[4], saved[5])
                        : new NotificationManager.Policy(saved[1], saved[2], saved[3], saved[4]);
                m.setNotificationPolicy(p);
                m.setInterruptionFilter(saved[0]);
            }
        } catch (SecurityException ignored) {
            // access was withdrawn; nothing more we can do
        }
        prefs.clearDndSaved();
    }
}
