# Landscape Clock

Turns an Android phone into a landscape desk clock with nine watch faces, live weather, air quality (AQI)
and your upcoming calendar events. Screen stays on, immersive fullscreen, no ads, no accounts, no API keys.

![All nine faces](docs/preview.png)
*Preview rendered from the app's real drawing code on a desktop Java harness (fonts differ slightly from the phone).*

## Get the APK (pick one)

### A. GitHub, no software to install (about 4 minutes)
1. Create a free account at github.com, then **New repository** (private is fine).
2. Upload **everything in this folder**, including the hidden `.github` folder (drag the contents into the
   repository page, or use *Add file → Upload files*). `.github/workflows/build.yml` must be included.
3. Open the **Actions** tab. The "Build APK" run starts by itself; wait for the green tick (about 3 minutes).
4. Open the run, download the **LandscapeClock-APK** artifact (a zip), unzip it, and copy `app-debug.apk` to your phone.
5. Tap the file to install. Android will ask you to allow "Install unknown apps" for your file manager or browser.

### B. Android Studio
1. Install Android Studio, choose **Open**, and select this folder. Let Gradle sync (it downloads what it needs).
2. **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
3. The file is `app/build/outputs/apk/debug/app-debug.apk`. If Studio asks about Gradle, use **8.7** and JDK **17**.

### C. Command line
With JDK 17, the Android SDK (platform 34) and Gradle 8.7 installed: `gradle assembleDebug`.

## Using it
- **Swipe left / right** to change watch face. **Tap** for a reminder of the gestures.
- **Press and hold** for settings: watch face, °C/°F, 12/24-hour, US or India AQI, seconds, city, permissions.
- Faces: Digital, Terminal, Dusk, Classic (analog), Paper (analog), Quiet, Flip, Ring, Night.
  Night is deep red on black, dims the screen right down, and drifts a few pixels each minute to protect OLED panels.
- On first launch it asks for **Calendar** and **Location** permission. Both are optional:
  without location it estimates your city from your internet connection, or you can set one by name.

## Where the data comes from
- Weather and air quality: [Open-Meteo.com](https://open-meteo.com) (air quality from Copernicus CAMS). Free, no key.
  Please keep the attribution if you share the app.
- Events: the calendar on your phone (any calendar synced to it, including Google Calendar).
- India AQI is an **estimate** computed from live PM2.5/PM10 using CPCB breakpoints. The official CPCB figure
  uses 24-hour averages, so expect it to differ from government dashboards. US AQI comes straight from Open-Meteo.

## Privacy
Calendar titles are shown on screen, so anyone looking at the phone can read them. Your approximate coordinates are
sent to Open-Meteo (and, only as fallbacks, to ipwho.is / ipapi.co for an IP-based position and to bigdatacloud.net
for a place name). Nothing is stored anywhere except on the phone.

## Project layout
Plain Android framework, Java, **zero third-party dependencies**. `ClockView.java` draws every face on a Canvas;
`DataRepo.java` fetches weather/AQI/events; `MainActivity.java` handles fullscreen, permissions and settings.
Requires Android 7.0 (API 24) or newer.
