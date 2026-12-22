package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventWatch;

import java.nio.file.Path;
import java.time.Clock;

/**
 * The one event calendar of the running application. Every view that shows events, report dates
 * in a list or a holding period check reads this calendar, and every source records into it.
 * Without {@link #install(Path)}, e.g. in a test of another view, it is an empty calendar that keeps nothing.
 */
public final class EventCalendarHome {
    private static volatile EventCalendarHome instance = new EventCalendarHome(new EventCalendar(Clock.systemDefaultZone()));

    private final EventCalendar calendar;
    private final EventWatch watch;

    private EventCalendarHome(EventCalendar calendar) {
        this.calendar = calendar;
        this.watch = new EventWatch(calendar);
    }

    /** The shared calendar. */
    public static EventCalendar get() {
        return instance.calendar;
    }

    /** The shared watch of planned holding periods against the calendar. */
    public static EventWatch watch() {
        return instance.watch;
    }

    /** Loads the calendar from the data directory; called once when the feature is installed. */
    public static EventCalendar install(Path file, Clock clock) {
        return use(new EventCalendar(clock, new JsonEventStore(file)));
    }

    /** Replaces the shared calendar, e.g. by one with a fixed clock in a test. */
    public static EventCalendar use(EventCalendar calendar) {
        EventCalendarHome before = instance;
        instance = new EventCalendarHome(calendar);
        before.watch.close();
        return calendar;
    }
}
