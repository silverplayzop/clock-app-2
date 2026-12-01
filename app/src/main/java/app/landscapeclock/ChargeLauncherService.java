package app.landscapeclock;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * Opens the clock when the charger is plugged in.
 *
 * <p>Android no longer delivers "charger connected" to apps that are not running, so while this option is on a
 * small foreground service stays alive (with a quiet notification) and listens for it. Opening an app from the
 * background also needs the "Display over other apps" permission; on Android 15 that permission only counts while
 * the app has a visible window, so the service keeps a 1-pixel transparent one.
 */
public class ChargeLauncherService extends Service {
    static final String EXTRA_FROM_CHARGER = "from_charger";
    private static final String CHANNEL = "charge_launcher";
    private static final int NOTIFICATION_ID = 41;

    private Prefs prefs;
    private View anchor;
    private boolean registered;

    private final BroadcastReceiver power = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!prefs.openOnCharge()) return;
            Intent launch = new Intent(context, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                    .putExtra(EXTRA_FROM_CHARGER, true);
            try {
                context.startActivity(launch);
            } catch (RuntimeException ignored) {
                // Android refused a background launch; the permission screen in Settings explains what is needed
            }
        }
    };

    /** Starts or stops the service to match the setting. Safe to call whenever the setting or permissions change. */
    static void sync(Context c, Prefs p) {
        Intent i = new Intent(c, ChargeLauncherService.class);
        try {
            if (p.openOnCharge()) {
                if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
                else c.startService(i);
            } else {
                c.stopService(i);
            }
        } catch (RuntimeException ignored) {
            // not allowed to start a foreground service right now; it is retried when the app is next opened
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = new Prefs(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(NOTIFICATION_ID, buildNotification()); // must happen promptly after startForegroundService
        if (!prefs.openOnCharge()) {
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!registered) {
            registerReceiver(power, new IntentFilter(Intent.ACTION_POWER_CONNECTED));
            registered = true;
        }
        addAnchor();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (registered) {
            try {
                unregisterReceiver(power);
            } catch (IllegalArgumentException ignored) {
                // already gone
            }
            registered = false;
        }
        removeAnchor();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private Notification buildNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Open when charging",
                    NotificationManager.IMPORTANCE_LOW));
            b = new Notification.Builder(this, CHANNEL);
        } else {
            b = new Notification.Builder(this);
        }
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, SettingsActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return b.setSmallIcon(android.R.drawable.ic_lock_idle_charging)
                .setContentTitle("Landscape Clock")
                .setContentText("Opens automatically when charging starts")
                .setOngoing(true)
                .setContentIntent(open)
                .build();
    }

    private void addAnchor() {
        if (anchor != null || !Settings.canDrawOverlays(this)) return;
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(1, 1, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        View v = new View(this);
        try {
            wm.addView(v, lp);
            anchor = v;
        } catch (RuntimeException ignored) {
            anchor = null;
        }
    }

    private void removeAnchor() {
        if (anchor == null) return;
        try {
            ((WindowManager) getSystemService(WINDOW_SERVICE)).removeView(anchor);
        } catch (RuntimeException ignored) {
            // already removed
        }
        anchor = null;
    }
}
