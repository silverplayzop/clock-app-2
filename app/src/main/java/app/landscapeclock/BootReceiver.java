package app.landscapeclock;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** After a restart: put Do Not Disturb back if the clock was force-stopped while it had changed it, and resume the charger listener. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        Prefs prefs = new Prefs(context);
        NotificationGuard.release(context, prefs);
        if (prefs.openOnCharge()) ChargeLauncherService.sync(context, prefs);
    }
}
