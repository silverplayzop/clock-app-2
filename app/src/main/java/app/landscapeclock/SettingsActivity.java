package app.landscapeclock;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.CalendarContract;
import android.provider.Settings;
import android.text.InputType;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;

/**
 * The settings page, opened by pressing and holding the clock. Everything is built in code:
 * main settings, a face list, and a per-face editor (colours and fonts) with a live preview.
 */
public class SettingsActivity extends Activity {
    private static final int BG = 0xFF0E1014;
    private static final int BAR = 0xFF171A21;
    private static final int TEXT = 0xFFF1F4FA;
    private static final int SUB = 0xFF8E97A8;
    private static final int ACCENT = 0xFF5CC8FF;
    private static final int LINE = 0x22FFFFFF;

    private static final int[] PALETTE = {
            0xFFFFFFFF, 0xFFF2F6FF, 0xFFD9D9D9, 0xFFA6A6A6, 0xFF7A7A7A, 0xFF4D4D4D, 0xFF262626, 0xFF000000,
            0xFFFF3B30, 0xFFFF6B4A, 0xFFFF9500, 0xFFFFB020, 0xFFFFCC00, 0xFFFFE066, 0xFFFFC46B, 0xFFF2B8A8,
            0xFFC8FF4D, 0xFF4CD964, 0xFF3DFF8A, 0xFF2EE6C5, 0xFF5CC8FF, 0xFF0A84FF, 0xFF5E5CE6, 0xFF8FA3CC,
            0xFFBF5AF2, 0xFFFF2D92, 0xFFD7263D, 0xFF8A2F5B, 0xFF1D0F3A, 0xFF0B1B30, 0xFF070B18, 0xFF111B3A,
    };

    private interface Pick {
        void pick(int which);
    }

    private Prefs prefs;
    private float density;
    private TextView titleView;
    private FrameLayout body;
    private final ArrayList<Runnable> stack = new ArrayList<>(); // page builders; the last one is showing
    private ScrollView scroller;                                  // scroll view of the showing page, if any
    private ClockView preview;                                    // live preview on the face editor page
    private int previewFace = -1;

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        density = getResources().getDisplayMetrics().density;
        getWindow().setStatusBarColor(BAR);
        getWindow().setNavigationBarColor(BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(BAR);

        TextView back = label("\u2190", 26, TEXT);
        back.setGravity(Gravity.CENTER);
        back.setPadding(dp(20), 0, dp(20), 0);
        back.setBackground(pressable());
        back.setClickable(true);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onBackPressed();
            }
        });
        bar.addView(back, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        titleView = label("Settings", 20, TEXT);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(titleView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        body = new FrameLayout(this);
        root.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        push(new Runnable() {
            @Override
            public void run() {
                showMain();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (preview != null) preview.start();
        if (prefs.openOnCharge()) ChargeLauncherService.sync(this, prefs); // permission may have just been granted
        if (!stack.isEmpty()) refresh();                                    // status rows reflect the new permissions
    }

    @Override
    protected void onPause() {
        if (preview != null) preview.stop();
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (stack.size() > 1) {
            stack.remove(stack.size() - 1);
            stack.get(stack.size() - 1).run();
        } else {
            super.onBackPressed();
        }
    }

    // ------------------------------------------------------------------ navigation helpers

    private void push(Runnable builder) {
        stack.add(builder);
        builder.run();
    }

    /** Rebuilds the showing page (to refresh labels) and keeps its scroll position. */
    private void refresh() {
        final int y = scroller != null ? scroller.getScrollY() : 0;
        stack.get(stack.size() - 1).run();
        if (scroller != null) {
            final ScrollView s = scroller;
            s.post(new Runnable() {
                @Override
                public void run() {
                    s.scrollTo(0, y);
                }
            });
        }
    }

    private void setPage(String title, View content, ScrollView sv) {
        scroller = sv;
        titleView.setText(title);
        body.removeAllViews();
        body.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void dropPreview() {
        if (preview != null) {
            preview.stop();
            preview = null;
            previewFace = -1;
        }
    }

    // ------------------------------------------------------------------ small view helpers

    private int dp(float v) {
        return Math.round(v * density);
    }

    private TextView label(String s, float sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    private Drawable pressable() {
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(0x22FFFFFF));
        d.addState(new int[]{}, new ColorDrawable(0x00000000));
        return d;
    }

    private LinearLayout newList() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable divider = new GradientDrawable();
        divider.setColor(LINE);
        divider.setSize(1, Math.max(1, dp(1)));
        l.setDividerDrawable(divider);
        l.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
        return l;
    }

    private ScrollView scrollOf(LinearLayout list) {
        ScrollView sv = new ScrollView(this);
        sv.addView(list, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return sv;
    }

    private void header(LinearLayout list, String s) {
        TextView t = label(s.toUpperCase(), 12, ACCENT);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLetterSpacing(0.08f);
        t.setPadding(dp(20), dp(22), dp(20), dp(8));
        list.addView(t);
    }

    private LinearLayout rowShell() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(20), dp(12), dp(20), dp(12));
        r.setMinimumHeight(dp(56));
        r.setBackground(pressable());
        r.setClickable(true);
        return r;
    }

    private View row(String title, String value, final Runnable click) {
        LinearLayout r = rowShell();
        r.addView(label(title, 17, TEXT), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (value != null) {
            TextView v = label(value, 15, SUB);
            v.setGravity(Gravity.END);
            v.setPadding(dp(12), 0, 0, 0);
            r.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        r.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                click.run();
            }
        });
        return r;
    }

    private View switchRow(String title, String subtitle, boolean on, CompoundButton.OnCheckedChangeListener l) {
        LinearLayout r = rowShell();
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(label(title, 17, TEXT));
        if (subtitle != null) texts.addView(label(subtitle, 13, SUB));
        r.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final Switch sw = new Switch(this);
        sw.setChecked(on);
        sw.setOnCheckedChangeListener(l);
        r.addView(sw);
        r.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sw.toggle();
            }
        });
        return r;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private void choose(String title, String[] options, int current, final Pick pick) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setSingleChoiceItems(options, current, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        d.dismiss();
                        pick.pick(which);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ------------------------------------------------------------------ page: main settings

    private void showMain() {
        dropPreview();
        LinearLayout list = newList();

        header(list, "Watch face");
        list.addView(row("Watch face", ClockView.NAMES[ClockView.clampFace(prefs.face())], new Runnable() {
            @Override
            public void run() {
                choose("Watch face", ClockView.NAMES, ClockView.clampFace(prefs.face()), new Pick() {
                    @Override
                    public void pick(int which) {
                        prefs.setFace(which);
                        refresh();
                    }
                });
            }
        }));
        list.addView(row("Face customization", "Colors and fonts  \u203A", new Runnable() {
            @Override
            public void run() {
                push(new Runnable() {
                    @Override
                    public void run() {
                        showFaceList();
                    }
                });
            }
        }));

        header(list, "Units and format");
        list.addView(row("Temperature", tempLabel(), new Runnable() {
            @Override
            public void run() {
                String auto = "Automatic (" + (prefs.systemFahrenheit() ? "Fahrenheit" : "Celsius") + ", from your phone)";
                choose("Temperature", new String[]{auto, "Celsius", "Fahrenheit"}, prefs.tempMode(), new Pick() {
                    @Override
                    public void pick(int which) {
                        prefs.setTempMode(which);
                        refresh();
                    }
                });
            }
        }));
        list.addView(row("Time format", timeLabel(), new Runnable() {
            @Override
            public void run() {
                String auto = "Automatic (" + (prefs.systemH24() ? "24-hour" : "12-hour") + ", from your phone)";
                choose("Time format", new String[]{auto, "12-hour", "24-hour"}, prefs.timeMode(), new Pick() {
                    @Override
                    public void pick(int which) {
                        prefs.setTimeMode(which);
                        refresh();
                    }
                });
            }
        }));
        list.addView(switchRow("Show seconds", null, prefs.showSeconds(), new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean on) {
                prefs.setShowSeconds(on);
            }
        }));
        list.addView(row("Air quality scale", prefs.aqiIndia() ? "India (estimated)" : "US", new Runnable() {
            @Override
            public void run() {
                choose("Air quality scale", new String[]{"US AQI", "India AQI (estimated)"},
                        prefs.aqiIndia() ? 1 : 0, new Pick() {
                            @Override
                            public void pick(int which) {
                                prefs.setAqiIndia(which == 1);
                                refresh();
                            }
                        });
            }
        }));

        header(list, "Battery indicator");
        list.addView(switchRow("Show battery indicator", "Shown top right on every face", prefs.showBattery(),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton b, boolean on) {
                        prefs.setShowBattery(on);
                    }
                }));
        list.addView(row("Battery size", new String[]{"Small", "Medium", "Large"}[prefs.batterySize()], new Runnable() {
            @Override
            public void run() {
                choose("Battery size", new String[]{"Small", "Medium", "Large"}, prefs.batterySize(), new Pick() {
                    @Override
                    public void pick(int which) {
                        prefs.setBatterySize(which);
                        refresh();
                    }
                });
            }
        }));
        list.addView(switchRow("Show battery percentage", null, prefs.batteryPercent(),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton b, boolean on) {
                        prefs.setBatteryPercent(on);
                    }
                }));
        list.addView(switchRow("Charging animation", "A moving glint and a pulsing bolt while charging",
                prefs.chargeAnim(), new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton b, boolean on) {
                        prefs.setChargeAnim(on);
                    }
                }));

        header(list, "Charging");
        list.addView(switchRow("Open when charging starts", "Opens the clock as soon as you plug in the charger",
                prefs.openOnCharge(), new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton b, boolean on) {
                        setOpenOnCharge(on);
                    }
                }));
        if (prefs.openOnCharge()) {
            if (Settings.canDrawOverlays(this)) {
                list.addView(row("Status", "Ready", new Runnable() {
                    @Override
                    public void run() {
                        showChargeHelp();
                    }
                }));
            } else {
                list.addView(row("Needs permission", "Display over other apps  \u203A", new Runnable() {
                    @Override
                    public void run() {
                        openOverlaySettings();
                    }
                }));
            }
            list.addView(switchRow("Show above the lock screen",
                    "Calendar events and your place name become visible without unlocking",
                    prefs.lockScreenOnCharge(), new CompoundButton.OnCheckedChangeListener() {
                        @Override
                        public void onCheckedChanged(CompoundButton b, boolean on) {
                            prefs.setLockScreenOnCharge(on);
                        }
                    }));
        }

        header(list, "Notifications");
        list.addView(switchRow("Show notification icons",
                "The app's icon pops up with a red dot when it has a notification", prefs.notifIcons(),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton b, boolean on) {
                        setNotifIcons(on);
                    }
                }));
        if (prefs.notifIcons() && !NotifyService.hasAccess(this)) {
            list.addView(row("Needs permission", "Notification access  \u203A", new Runnable() {
                @Override
                public void run() {
                    openListenerSettings();
                }
            }));
        }
        list.addView(switchRow("Hide pop-ups while the clock is open",
                "Uses Do Not Disturb: messages are silent while the clock is open; calls and alarms still ring",
                prefs.hidePopups(), new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton b, boolean on) {
                        setHidePopups(on);
                    }
                }));
        if (prefs.hidePopups() && !NotificationGuard.hasAccess(this)) {
            list.addView(row("Needs permission", "Do Not Disturb access  \u203A", new Runnable() {
                @Override
                public void run() {
                    openPolicySettings();
                }
            }));
        }
        if (NotificationGuard.engaged(prefs)) {
            list.addView(row("Restore my Do Not Disturb settings", "Use if sounds stay muted", new Runnable() {
                @Override
                public void run() {
                    NotificationGuard.release(SettingsActivity.this, prefs);
                    toast("Do Not Disturb restored");
                    refresh();
                }
            }));
        }
        list.addView(row("Permission greyed out?", "Help", new Runnable() {
            @Override
            public void run() {
                new AlertDialog.Builder(SettingsActivity.this)
                        .setTitle("If a permission is greyed out")
                        .setMessage("Android 13 and later block some permissions for apps installed from an APK file "
                                + "until you allow it: open Android Settings, Apps, Landscape Clock, tap the three "
                                + "dots at the top right, choose \"Allow restricted settings\", then try again.")
                        .setPositiveButton("OK", null)
                        .show();
            }
        }));

        header(list, "Calendar");
        long[] picked = prefs.calendarIds();
        String calValue = picked == null ? "As in Calendar app" : (picked.length + " selected");
        list.addView(row("Calendars shown", calValue, new Runnable() {
            @Override
            public void run() {
                chooseCalendars();
            }
        }));
        list.addView(switchRow("Hide declined events", "Events you said no to are not shown", prefs.hideDeclined(),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton b, boolean on) {
                        prefs.setHideDeclined(on);
                    }
                }));

        header(list, "Location and data");
        String loc = prefs.autoLocation() ? "Automatic"
                : (prefs.placeName().isEmpty() ? "A city you chose" : prefs.placeName());
        list.addView(row("Location", loc, new Runnable() {
            @Override
            public void run() {
                choose("Location", new String[]{"Automatic (your phone's location)", "A city I choose\u2026"},
                        prefs.autoLocation() ? 0 : 1, new Pick() {
                            @Override
                            public void pick(int which) {
                                if (which == 0) {
                                    if (!prefs.autoLocation()) prefs.setAutoLocation(true);
                                    refresh();
                                } else {
                                    askCity();
                                }
                            }
                        });
            }
        }));
        list.addView(row("Calendar and location permissions", "Open app settings", new Runnable() {
            @Override
            public void run() {
                openAppSettings();
            }
        }));
        list.addView(row("Refresh weather now", null, new Runnable() {
            @Override
            public void run() {
                prefs.requestRefresh();
                toast("Refreshing when you go back to the clock");
            }
        }));

        header(list, "About");
        list.addView(row("About the data", null, new Runnable() {
            @Override
            public void run() {
                new AlertDialog.Builder(SettingsActivity.this)
                        .setTitle("About the data")
                        .setMessage("Weather and air quality come from Open-Meteo.com (air quality data from CAMS, "
                                + "Copernicus). Events come from your phone's calendar.")
                        .setPositiveButton("OK", null)
                        .show();
            }
        }));
        list.addView(row("Version", versionName(), new Runnable() {
            @Override
            public void run() {
                // informational only
            }
        }));

        ScrollView sv = scrollOf(list);
        setPage("Settings", sv, sv);
    }

    // ------------------------------------------------------------------ charging and notification helpers

    private void setOpenOnCharge(boolean on) {
        prefs.setOpenOnCharge(on);
        if (on) {
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 31);
            }
            if (!Settings.canDrawOverlays(this)) {
                toast("Allow \"Display over other apps\" so the clock can open itself");
                openOverlaySettings();
            }
        }
        ChargeLauncherService.sync(this, prefs);
        refresh();
    }

    private void setNotifIcons(boolean on) {
        prefs.setNotifIcons(on);
        if (on && !NotifyService.hasAccess(this)) {
            toast("Turn on Notification access for Landscape Clock");
            openListenerSettings();
        }
        NotifyService.resync();
        refresh();
    }

    private void setHidePopups(boolean on) {
        prefs.setHidePopups(on);
        if (on && !NotificationGuard.hasAccess(this)) {
            toast("Turn on Do Not Disturb access for Landscape Clock");
            openPolicySettings();
        }
        if (!on) NotificationGuard.release(this, prefs);
        refresh();
    }

    private void openOverlaySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            openAppSettings();
        }
    }

    private void openListenerSettings() {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                Intent i = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS);
                i.putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                        new android.content.ComponentName(this, NotifyService.class).flattenToString());
                startActivity(i);
            } else {
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            }
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            } catch (Exception e2) {
                openAppSettings();
            }
        }
    }

    private void openPolicySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
        } catch (Exception e) {
            openAppSettings();
        }
    }

    private void showChargeHelp() {
        new AlertDialog.Builder(this)
                .setTitle("Open when charging starts")
                .setMessage("A small background service listens for the charger and opens the clock. If it does not "
                        + "open, check that \"Display over other apps\" is allowed and that battery optimization is "
                        + "off for Landscape Clock (some phones also have an \"Autostart\" or \"Pop-up windows while "
                        + "running in the background\" setting).")
                .setPositiveButton("OK", null)
                .show();
    }

    private String tempLabel() {
        switch (prefs.tempMode()) {
            case Prefs.FIRST:
                return "Celsius";
            case Prefs.SECOND:
                return "Fahrenheit";
            default:
                return "Automatic (" + (prefs.systemFahrenheit() ? "Fahrenheit" : "Celsius") + ")";
        }
    }

    private String timeLabel() {
        switch (prefs.timeMode()) {
            case Prefs.FIRST:
                return "12-hour";
            case Prefs.SECOND:
                return "24-hour";
            default:
                return "Automatic (" + (prefs.systemH24() ? "24-hour" : "12-hour") + ")";
        }
    }

    private String versionName() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return pi.versionName == null ? "" : pi.versionName;
        } catch (Exception e) {
            return "";
        }
    }

    /** Lists every calendar on the phone (all accounts) so you can pick exactly which ones the clock shows. */
    private void chooseCalendars() {
        if (checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            toast("Allow calendar access first");
            openAppSettings();
            return;
        }
        final ArrayList<Long> ids = new ArrayList<>();
        final ArrayList<String> labels = new ArrayList<>();
        final ArrayList<Boolean> visible = new ArrayList<>();
        Cursor c = null;
        try {
            c = getContentResolver().query(CalendarContract.Calendars.CONTENT_URI,
                    new String[]{CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                            CalendarContract.Calendars.ACCOUNT_NAME, CalendarContract.Calendars.VISIBLE},
                    null, null, CalendarContract.Calendars.ACCOUNT_NAME + " ASC, "
                            + CalendarContract.Calendars.CALENDAR_DISPLAY_NAME + " ASC");
            while (c != null && c.moveToNext()) {
                ids.add(c.getLong(0));
                String name = c.getString(1);
                String account = c.getString(2);
                labels.add((name == null || name.trim().isEmpty() ? "(unnamed)" : name.trim())
                        + (account == null ? "" : "  \u2022  " + account));
                visible.add(c.getInt(3) == 1);
            }
        } catch (Exception e) {
            toast("Could not read the calendars on this phone");
            return;
        } finally {
            if (c != null) c.close();
        }
        if (ids.isEmpty()) {
            toast("No calendars found on this phone");
            return;
        }

        long[] saved = prefs.calendarIds();
        final boolean[] checked = new boolean[ids.size()];
        for (int i = 0; i < checked.length; i++) {
            boolean on = visible.get(i); // default: what the Calendar app has ticked
            if (saved != null) {
                on = false;
                for (long id : saved) if (id == ids.get(i)) on = true;
            }
            checked[i] = on;
        }
        new AlertDialog.Builder(this)
                .setTitle("Calendars shown")
                .setMultiChoiceItems(labels.toArray(new String[0]), checked,
                        new android.content.DialogInterface.OnMultiChoiceClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface d, int which, boolean isChecked) {
                                checked[which] = isChecked;
                            }
                        })
                .setPositiveButton("Save", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        int n = 0;
                        for (boolean b : checked) if (b) n++;
                        long[] out = new long[n];
                        int k = 0;
                        for (int i = 0; i < checked.length; i++) if (checked[i]) out[k++] = ids.get(i);
                        prefs.setCalendarIds(out);
                        refresh();
                    }
                })
                .setNeutralButton("Use Calendar app's choice", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        prefs.setCalendarIds(null);
                        refresh();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void askCity() {
        final EditText input = new EditText(this);
        input.setHint("City name, for example Ghaziabad");
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        input.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        new AlertDialog.Builder(this)
                .setTitle("Set a city")
                .setView(input)
                .setPositiveButton("Search", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        String q = input.getText().toString().trim();
                        if (q.isEmpty()) return;
                        toast("Searching\u2026");
                        DataRepo.geocode(prefs, q, new DataRepo.Done() {
                            @Override
                            public void run(boolean ok, String message) {
                                toast(message);
                                refresh();
                            }
                        });
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void openAppSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            toast("Open Android Settings, Apps, Landscape Clock, Permissions");
        }
    }

    // ------------------------------------------------------------------ page: face list

    private void showFaceList() {
        dropPreview();
        LinearLayout list = newList();
        header(list, "Choose a face to customize");
        for (int i = 0; i < ClockView.NAMES.length; i++) {
            final int f = i;
            list.addView(row(ClockView.NAMES[i], prefs.isCustomized(i) ? "Customized" : "Default",
                    new Runnable() {
                        @Override
                        public void run() {
                            push(new Runnable() {
                                @Override
                                public void run() {
                                    showFaceEditor(f);
                                }
                            });
                        }
                    }));
        }
        ScrollView sv = scrollOf(list);
        setPage("Face customization", sv, sv);
    }

    // ------------------------------------------------------------------ page: face editor

    private void showFaceEditor(final int f) {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int longSide = Math.max(dm.widthPixels, dm.heightPixels);
        int shortSide = Math.min(dm.widthPixels, dm.heightPixels);
        int paneW = (int) (longSide * 0.46f);
        int pvW = paneW - dp(28);
        int pvH = Math.round(pvW * (float) shortSide / longSide); // same shape as the real screen

        if (preview == null || previewFace != f) {
            dropPreview();
            preview = new ClockView(this, prefs, Model.sample());
            previewFace = f;
            preview.setFaceIndex(f);
        }
        if (preview.getParent() != null) ((ViewGroup) preview.getParent()).removeView(preview);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setPadding(dp(14), dp(16), dp(14), dp(16));
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(0x55FFFFFF);
        frame.setPadding(dp(1), dp(1), dp(1), dp(1));
        frame.addView(preview, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        BatteryOverlay previewBattery = new BatteryOverlay(this, prefs);
        previewBattery.setFaceStyle(preview.textColor(), preview.isNightFace());
        previewBattery.onPrefsChanged();
        frame.addView(previewBattery, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END));
        left.addView(frame, new LinearLayout.LayoutParams(pvW, pvH));
        TextView note = label("Live preview with sample data. Changes apply only to the "
                + ClockView.NAMES[f] + " face.", 13, SUB);
        note.setPadding(0, dp(12), 0, 0);
        left.addView(note);

        LinearLayout list = newList();
        header(list, "Colors");
        list.addView(colorRow(f, "text", "Main text and numbers"));
        list.addView(colorRow(f, "sub", "Secondary text"));
        list.addView(colorRow(f, "accent", "Accent"));
        list.addView(colorRow(f, "card", "Panel"));
        list.addView(colorRow(f, "bgTop", "Background top"));
        list.addView(colorRow(f, "bgBottom", "Background bottom"));
        header(list, "Fonts");
        list.addView(fontRow(f, "fTime", "Time digits"));
        list.addView(fontRow(f, "fBody", "Words and labels"));
        list.addView(fontRow(f, "fStrong", "Bold text and numbers"));
        header(list, "Reset");
        list.addView(row("Reset this face to default", null, new Runnable() {
            @Override
            public void run() {
                prefs.resetFace(f);
                styleChanged();
                toast("Face reset to default");
            }
        }));
        ScrollView sv = scrollOf(list);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(left, new LinearLayout.LayoutParams(paneW, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(sv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        setPage(ClockView.NAMES[f] + " face", root, sv);
        preview.start();
    }

    private void styleChanged() {
        if (preview != null) preview.invalidate();
        refresh();
    }

    private View colorRow(final int f, final String role, final String title) {
        LinearLayout r = rowShell();
        r.addView(label(title, 16, TEXT), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (prefs.hasColor(f, role)) {
            TextView tag = label("Custom", 12, ACCENT);
            tag.setPadding(0, 0, dp(10), 0);
            r.addView(tag);
        }
        int eff = prefs.color(f, role, ClockView.defaultColor(f, role));
        View dot = new View(this);
        dot.setBackground(swatch(0xFF000000 | (eff & 0xFFFFFF)));
        r.addView(dot, new LinearLayout.LayoutParams(dp(30), dp(30)));
        r.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickColor(f, role, title);
            }
        });
        return r;
    }

    private GradientDrawable swatch(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        g.setStroke(dp(2), 0x88FFFFFF);
        return g;
    }

    private View fontRow(final int f, final String role, final String title) {
        return row(title, Fonts.label(prefs.font(f, role)), new Runnable() {
            @Override
            public void run() {
                pickFont(f, role, title);
            }
        });
    }

    private void pickColor(final int f, final String role, String title) {
        int current = prefs.color(f, role, ClockView.defaultColor(f, role));
        final AlertDialog[] dlg = new AlertDialog[1];

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(4));
        final int perRow = 8;
        for (int r = 0; r < PALETTE.length / perRow; r++) {
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < perRow; c++) {
                final int color = PALETTE[r * perRow + c];
                View s = new View(this);
                s.setBackground(swatch(color));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(34), dp(34));
                lp.setMargins(dp(4), dp(4), dp(4), dp(4));
                s.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        prefs.setColor(f, role, color);
                        if (dlg[0] != null) dlg[0].dismiss();
                        styleChanged();
                    }
                });
                line.addView(s, lp);
            }
            box.addView(line);
        }
        final EditText hex = new EditText(this);
        hex.setText(Util.colorToHex(current));
        hex.setSingleLine(true);
        hex.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        hex.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        box.addView(hex, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        ScrollView sv = new ScrollView(this);
        sv.addView(box);

        dlg[0] = new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(sv)
                .setPositiveButton("Apply hex", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        Integer c = Util.parseHexColor(hex.getText().toString());
                        if (c == null) {
                            toast("Enter a color like #FFAA00");
                        } else {
                            prefs.setColor(f, role, c);
                            styleChanged();
                        }
                    }
                })
                .setNeutralButton("Default", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        prefs.clearColor(f, role);
                        styleChanged();
                    }
                })
                .setNegativeButton("Cancel", null)
                .create();
        dlg[0].show();
    }

    private void pickFont(final int f, final String role, String title) {
        String[] labels = new String[Fonts.LABELS.length + 1];
        labels[0] = "Default";
        System.arraycopy(Fonts.LABELS, 0, labels, 1, Fonts.LABELS.length);
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, labels) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView v = (TextView) super.getView(position, convertView, parent);
                v.setTypeface(position == 0 ? Typeface.DEFAULT : Fonts.get(Fonts.IDS[position - 1]));
                v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
                return v;
            }
        };
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setAdapter(adapter, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        if (which == 0) prefs.clearFont(f, role);
                        else prefs.setFont(f, role, Fonts.IDS[which - 1]);
                        styleChanged();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
