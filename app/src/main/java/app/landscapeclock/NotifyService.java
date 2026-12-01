package app.landscapeclock;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Lets the clock see which apps have notifications (the user grants this in Android's "Notification access").
 * It only reads which app posted something; the text of your messages is never touched or stored.
 */
public class NotifyService extends NotificationListenerService {
    private static NotifyService instance;
    private Prefs prefs;

    /** Whether the user has granted notification access to this app. */
    static boolean hasAccess(Context c) {
        String flat = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        if (flat == null || flat.isEmpty()) return false;
        ComponentName me = new ComponentName(c, NotifyService.class);
        for (String s : flat.split(":")) {
            ComponentName cn = ComponentName.unflattenFromString(s);
            if (cn != null && cn.equals(me)) return true;
        }
        return false;
    }

    /** Re-reads the active notifications (after the setting was switched on, or when the clock comes back). */
    static void resync() {
        NotifyService s = instance;
        if (s != null) s.rebuild();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = new Prefs(this);
    }

    @Override
    public void onListenerConnected() {
        instance = this;
        rebuild();
    }

    @Override
    public void onListenerDisconnected() {
        instance = null;
        NotifyHub.clear();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        consider(sbn);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        NotifyHub.remove(sbn.getKey());
    }

    private void rebuild() {
        NotifyHub.clear();
        if (!prefs.notifIcons()) return;
        try {
            StatusBarNotification[] active = getActiveNotifications();
            if (active == null) return;
            for (StatusBarNotification sbn : active) consider(sbn);
        } catch (RuntimeException ignored) {
            // not connected (yet), or access was just revoked
        }
    }

    private void consider(StatusBarNotification sbn) {
        if (!prefs.notifIcons() || sbn == null) return;
        Notification n = sbn.getNotification();
        boolean ongoing = sbn.isOngoing() || (n.flags & Notification.FLAG_ONGOING_EVENT) != 0;
        boolean summary = (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0;
        boolean fgs = (n.flags & Notification.FLAG_FOREGROUND_SERVICE) != 0;
        if (Util.showNotification(sbn.getPackageName(), getPackageName(), ongoing, summary, fgs, n.category)) {
            NotifyHub.add(this, sbn.getKey(), sbn.getPackageName());
        }
    }
}
