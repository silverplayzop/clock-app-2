package app.landscapeclock;

import java.util.ArrayList;
import java.util.List;

/** Everything the clock view needs to draw. Only ever touched on the main thread. */
final class Model {
    static final class Weather {
        boolean valid;
        double temp, feels, high, low, wind; // temperatures in Celsius, wind in km/h
        int humidity;
        int code = 3;
        boolean isDay = true;
        long sunrise, sunset; // epoch millis, 0 if unknown
        long fetchedAt;
    }

    static final class Air {
        boolean valid;
        int usAqi = -1;
        double pm25 = Double.NaN;
        double pm10 = Double.NaN;
    }

    static final class Event {
        String title = "";
        long start, end;
        boolean allDay;
    }

    Weather weather = new Weather();
    Air air = new Air();
    List<Event> events = new ArrayList<>();
    boolean calendarGranted;
    String place = "";
    String weatherStatus = "Loading weather…";
    int batteryPct = -1;
    boolean charging;
}
