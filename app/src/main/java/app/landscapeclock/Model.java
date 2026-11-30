package app.landscapeclock;

import java.util.ArrayList;
import java.util.Calendar;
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

    /** Made-up data for the face-customisation preview, so every face looks complete even offline. */
    static Model sample() {
        Model m = new Model();
        long now = System.currentTimeMillis();
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(now);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);

        Weather w = new Weather();
        w.valid = true;
        w.temp = 23.4;
        w.feels = 25.1;
        w.high = 29.0;
        w.low = 17.6;
        w.wind = 11.0;
        w.humidity = 56;
        w.code = 2;
        w.isDay = true;
        c.set(Calendar.HOUR_OF_DAY, 6);
        c.set(Calendar.MINUTE, 41);
        w.sunrise = c.getTimeInMillis();
        c.set(Calendar.HOUR_OF_DAY, 17);
        c.set(Calendar.MINUTE, 28);
        w.sunset = c.getTimeInMillis();
        w.fetchedAt = now;
        m.weather = w;

        Air a = new Air();
        a.valid = true;
        a.usAqi = 82;
        a.pm25 = 28;
        a.pm10 = 61;
        m.air = a;

        Event e1 = new Event();
        e1.title = "Design review";
        e1.start = now + 25L * 60000L;
        e1.end = e1.start + 45L * 60000L;
        Event e2 = new Event();
        e2.title = "Team stand-up";
        e2.start = now + 20L * 3600000L;
        e2.end = e2.start + 30L * 60000L;
        m.events.add(e1);
        m.events.add(e2);

        m.calendarGranted = true;
        m.place = "Ghaziabad";
        m.batteryPct = 76;
        m.charging = false;
        return m;
    }
}
