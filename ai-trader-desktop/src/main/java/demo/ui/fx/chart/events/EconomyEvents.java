package demo.ui.fx.chart.events;

import com.aresstack.aitrader.application.chart.ChartEvents.Event;
import com.aresstack.aitrader.application.chart.ChartEvents.Kind;
import com.aresstack.aitrader.application.chart.ChartEvents.Query;
import com.aresstack.aitrader.application.chart.ChartEvents.Source;
import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarReader;
import com.aresstack.aitrader.application.events.CalendarSelection;
import com.aresstack.aitrader.application.events.CalendarText;
import com.aresstack.aitrader.application.events.EventCountries;
import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Figures of the economy and decisions of the central banks, as far as they usually move this security. They do so for
 * minutes; a chart of weeks shows the central banks only, and that of a single share not even them.
 */
final class EconomyEvents implements Source {
    private static final int SHORT_DAYS = 12;

    private final Supplier<CalendarReader> calendar;
    private final Subject subject;
    private final Opening opening;
    private final Clock clock;

    /** @param calendar the program's calendar; null inside while there is none */
    EconomyEvents(Supplier<CalendarReader> calendar, Subject subject, Opening opening, Clock clock) {
        this.calendar = calendar;
        this.subject = subject;
        this.opening = opening;
        this.clock = clock;
    }

    @Override public Set<Kind> kinds() {
        return Set.of(Kind.ECONOMY);
    }

    @Override public List<Event> events(Query query) {
        CalendarReader reader = calendar.get();
        if (reader == null) return List.of();
        LocalDate today = LocalDate.now(clock.withZone(EventTime.ZONE));
        LocalDate from = EventTime.dayOf(query.from());
        Instrument charted = query.instrument();
        boolean shown = !query.daily() && !from.isBefore(today.minusDays(SHORT_DAYS));
        if (!shown && subject.share(charted) != null) return List.of();
        return reader.between(from, today.plusDays(1)).stream()
                .filter(item -> item.group() == CalendarItem.Group.CENTRAL_BANK && item.size() == CalendarItem.Size.LARGE
                        || shown && (item.group() == CalendarItem.Group.ECONOMY || item.group() == CalendarItem.Group.CENTRAL_BANK) && CalendarSelection.IMPORTANT.shows(item))
                .filter(item -> concerns(item.country(), charted)).map(item -> event(item, today)).toList();
    }

    /** What is quoted in dollars follows the USA; everything else also the euro area, Germany and its own country. */
    private boolean concerns(String country, Instrument charted) {
        if (country.startsWith(EventCountries.USA)) return true;
        Instrument about = subject.of(charted);
        if (about.isin().startsWith("US") || about.currency().equals("USD")) return false;
        String home = about.isin().length() < 2 ? "" : EventCountries.name(about.isin().substring(0, 2));
        return country.equals(EventCountries.EURO_AREA) || country.equals(EventCountries.GERMANY) || country.equals(home);
    }

    private static Event event(CalendarItem item, LocalDate today) {
        String figures = CalendarText.note(item);
        String meaning = CalendarText.meaning(item);
        String text = figures.isEmpty() ? meaning : Character.toUpperCase(figures.charAt(0)) + figures.substring(1) + "." + (meaning.isEmpty() ? "" : " " + meaning);
        return new Event("economy-" + item.key(), Kind.ECONOMY, "", EventTime.answerable(item.moment().timing()), EventTime.when(item.moment(), today), item.title(),
                text, item.size() == CalendarItem.Size.LARGE, ReportEvents.CALENDAR);
    }

    @Override public void open(Event event, Instrument instrument, Listing listing) {
        LocalDate day = EventTime.dayOf(event.at());
        calendar.get().between(day.minusDays(1), day.plusDays(1)).stream().filter(item -> event.id().equals("economy-" + item.key())).findFirst()
                .ifPresent(item -> opening.calendar(new UpcomingEvent(UpcomingEvent.Type.ECONOMY, item.day(), Optional.of(item.moment()), item.estimated(),
                        item.title(), "", OptionalDouble.empty(), Optional.of(item.entry()))));
    }
}
