package app.landscapeclock;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity implements ClockView.Host {
    private static final int REQ_PERMISSIONS = 7;

    private Prefs prefs;
    private Model model;
    private ClockView clock;
    private DataRepo repo;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        prefs = new Prefs(this);
        model = new Model();
        clock = new ClockView(this, prefs, model, this);
        setContentView(clock);

        repo = new DataRepo(this, prefs, model, new Runnable() {
            @Override
            public void run() {
                clock.invalidate();
            }
        });
        model.calendarGranted =
                checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED;

        applyBrightness(prefs.face());
        askPermissionsOnce();
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemUi();
        clock.start();
        repo.start();
    }

    @Override
    protected void onPause() {
        clock.stop();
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

    // ------------------------------------------------------------------ system UI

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

    // ------------------------------------------------------------------ ClockView.Host

    @Override
    public void onFaceChanged(int face) {
        applyBrightness(face);
    }

    @Override
    public void onOpenMenu() {
        showMenu();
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
        repo.refresh(true);
    }

    // ------------------------------------------------------------------ settings

    private void showDialog(AlertDialog.Builder builder) {
        AlertDialog d = builder.create();
        d.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface dialog) {
                hideSystemUi();
            }
        });
        d.show();
    }

    private void showMenu() {
        String loc;
        if (!prefs.autoLocation() && prefs.hasManual()) {
            loc = "Location: " + prefs.placeName();
        } else {
            loc = "Location: automatic";
        }
        final String[] items = {
                "Watch face: " + ClockView.NAMES[prefs.face()],
                "Temperature: " + (prefs.fahrenheit() ? "Fahrenheit" : "Celsius"),
                "Time format: " + (prefs.h24() ? "24-hour" : "12-hour"),
                "Air quality: " + (prefs.aqiIndia() ? "India (estimated)" : "US"),
                "Seconds: " + (prefs.showSeconds() ? "shown" : "hidden"),
                loc + (prefs.autoLocation() ? "" : " (tap to use automatic)"),
                "Set a city…",
                "Calendar and location permissions…",
                "Refresh now",
                "About the data…"
        };
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle("Settings");
        b.setItems(items, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                switch (which) {
                    case 0:
                        chooseFace();
                        return;
                    case 1:
                        prefs.setFahrenheit(!prefs.fahrenheit());
                        break;
                    case 2:
                        prefs.setH24(!prefs.h24());
                        break;
                    case 3:
                        prefs.setAqiIndia(!prefs.aqiIndia());
                        break;
                    case 4:
                        prefs.setShowSeconds(!prefs.showSeconds());
                        break;
                    case 5:
                        if (!prefs.autoLocation()) {
                            prefs.setAutoLocation(true);
                            repo.refresh(true);
                        }
                        break;
                    case 6:
                        askCity();
                        return;
                    case 7:
                        openAppSettings();
                        return;
                    case 8:
                        repo.refresh(true);
                        break;
                    case 9:
                        Toast.makeText(MainActivity.this,
                                "Weather and air quality: Open-Meteo.com (air quality data from CAMS, Copernicus). "
                                        + "Events come from your phone's calendar.", Toast.LENGTH_LONG).show();
                        return;
                    default:
                        break;
                }
                clock.invalidate();
                showMenu();
            }
        });
        b.setNegativeButton("Close", null);
        showDialog(b);
    }

    private void chooseFace() {
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle("Watch face");
        b.setSingleChoiceItems(ClockView.NAMES, prefs.face(), new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                clock.setFace(which);
                dialog.dismiss();
            }
        });
        b.setNegativeButton("Cancel", null);
        showDialog(b);
    }

    private void askCity() {
        final EditText input = new EditText(this);
        input.setHint("City name, for example Ghaziabad");
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        input.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);

        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle("Set a city");
        b.setView(input);
        b.setPositiveButton("Search", new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                String q = input.getText().toString().trim();
                if (q.isEmpty()) return;
                repo.searchCity(q, new DataRepo.Done() {
                    @Override
                    public void run(boolean ok, String message) {
                        Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
        b.setNegativeButton("Cancel", null);
        showDialog(b);
    }

    private void openAppSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "Open Android Settings, Apps, Landscape Clock, Permissions", Toast.LENGTH_LONG).show();
        }
    }
}
