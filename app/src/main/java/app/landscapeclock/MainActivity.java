package app.landscapeclock;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity implements ClockPager.Host {
    private static final int REQ_PERMISSIONS = 7;

    private Prefs prefs;
    private Model model;
    private ClockPager pager;
    private DataRepo repo;

    // What we last saw, so changes made on the settings page are applied when we come back.
    private int seenLocVersion;
    private int seenRefreshRequest;
    private int seenCalVersion;
    private int seenPermissions = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        configureFullScreen();

        prefs = new Prefs(this);
        model = new Model();
        pager = new ClockPager(this, prefs, model, this);
        setContentView(pager);

        repo = new DataRepo(this, prefs, model, new Runnable() {
            @Override
            public void run() {
                pager.refreshFaces();
            }
        });
        seenLocVersion = prefs.locVersion();
        seenRefreshRequest = prefs.refreshRequest();
        seenCalVersion = prefs.calVersion();
        model.calendarGranted =
                checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED;

        applyBrightness(prefs.face());
        handleLaunchIntent(getIntent());
        askPermissionsOnce();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleLaunchIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemUi();
        prefs.refreshSystem();   // the phone's unit / 12-24h choice may have changed
        pager.syncFace();        // the settings page may have picked a different face
        pager.start();
        repo.start();
        applyChangesFromSettings();
        applyNotificationMode();
        pager.refreshFaces();
    }

    @Override
    protected void onPause() {
        NotificationGuard.release(this, prefs); // always give Do Not Disturb back when the clock is not in front
        pager.stop();
        repo.stop();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        repo.shutdown();
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUi();
    }

    // ------------------------------------------------------------------ full screen

    /** Draw edge to edge, including behind a camera cutout; the faces keep their content clear of it. */
    private void configureFullScreen() {
        Window w = getWindow();
        w.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= 30
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            w.setAttributes(lp);
        }
        if (Build.VERSION.SDK_INT >= 30) w.setDecorFitsSystemWindows(false);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
    }

    private void hideSystemUi() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController wic = getWindow().getInsetsController();
            if (wic != null) {
                wic.hide(WindowInsets.Type.systemBars());
                wic.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    /** The Night face dims the screen right down; every other face uses the normal brightness. */
    private void applyBrightness(int face) {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = (face == ClockView.FACE_NIGHT)
                ? 0.05f
                : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        getWindow().setAttributes(lp);
    }

    // ------------------------------------------------------------------ opened by the charger

    /**
     * When the charger launcher opened us, wake the screen; show above the lock screen only if the user allowed it
     * (calendar events and the place name are visible there). A normal launch clears both.
     */
    private void handleLaunchIntent(Intent intent) {
        boolean fromCharger = intent != null && intent.getBooleanExtra(ChargeLauncherService.EXTRA_FROM_CHARGER, false);
        boolean overLock = fromCharger && prefs.lockScreenOnCharge();
        if (Build.VERSION.SDK_INT >= 27) {
            setTurnScreenOn(fromCharger);
            setShowWhenLocked(overLock);
        } else {
            int flags = WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED;
            getWindow().clearFlags(flags);
            if (fromCharger) getWindow().addFlags(WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
            if (overLock) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);
        }
    }

    // ------------------------------------------------------------------ applying settings changes

    private int permissionBits() {
        int bits = 0;
        if (checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) bits |= 1;
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) bits |= 2;
        return bits;
    }

    private void applyChangesFromSettings() {
        int perms = permissionBits();
        model.calendarGranted = (perms & 1) != 0;
        if (prefs.locVersion() != seenLocVersion) {
            seenLocVersion = prefs.locVersion();
            repo.locationChanged();                       // new place: clear old data and reload
        } else if (prefs.refreshRequest() != seenRefreshRequest) {
            repo.refresh(true);
        } else if (seenPermissions != -1 && perms != seenPermissions) {
            repo.refresh(true);                           // calendar or location access was just granted/revoked
        }
        if (prefs.calVersion() != seenCalVersion) {
            seenCalVersion = prefs.calVersion();
            repo.refreshCalendar();                       // different calendars were picked
        }
        seenRefreshRequest = prefs.refreshRequest();
        seenPermissions = perms;
    }

    /** Notification icons and (optionally) hiding the system pop-ups while the clock is in front. */
    private void applyNotificationMode() {
        if (prefs.hidePopups() && NotificationGuard.hasAccess(this)) {
            NotificationGuard.engage(this, prefs);
        } else {
            NotificationGuard.release(this, prefs);
        }
        NotifyService.resync();
    }

    // ------------------------------------------------------------------ ClockPager.Host

    @Override
    public void onFaceChanged(int face) {
        applyBrightness(face);
    }

    /** Press and hold on the clock opens the full settings page. */
    @Override
    public void onOpenMenu() {
        startActivity(new Intent(this, SettingsActivity.class));
    }

    // ------------------------------------------------------------------ permissions

    private void askPermissionsOnce() {
        if (prefs.askedPerms()) return;
        prefs.setAskedPerms();
        List<String> need = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.READ_CALENDAR);
        }
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if (!need.isEmpty()) {
            requestPermissions(need.toArray(new String[0]), REQ_PERMISSIONS);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        seenPermissions = permissionBits();
        repo.refresh(true);
    }
}
