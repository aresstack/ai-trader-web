package demo.ui.fx.chart.events;

import com.aresstack.aitrader.application.chart.ChartEvents.Event;
import com.aresstack.aitrader.application.chart.ChartEvents.Kind;
import com.aresstack.aitrader.application.chart.ChartEvents.Query;
import com.aresstack.aitrader.application.chart.ChartEvents.Source;
import com.aresstack.aitrader.application.events.EarningsRecord;
import com.aresstack.aitrader.application.events.EventPhrases;
import com.aresstack.aitrader.application.events.GermanMoment;
import com.aresstack.aitrader.application.events.PastReport;
import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.briefing.ReportReactions;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketSession;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The quarterly reports of the company behind the charted security: the last two years as they are kept with their
 * figures, and what the calendar knows of the last days.
 */
final class ReportEvents implements Source {
    /** The calendar alone answers a chart of a few days; the former reports of a company cost several pages. */
    private static final int CALENDAR_DAYS = 14;
    /** Two sources mean the same report when their days are this close. */
    private static final int SAME_REPORT_DAYS = 3;
    /** Within this many days before and after today every company has a report. */
    private static final int A_QUARTER = 100;
    static final String CALENDAR = "Termin im Kalender öffnen", DOCUMENT = "Bericht im Browser öffnen", COMPANY = "Unternehmen öffnen";

    private final Supplier<UpcomingEvents> dates;
    private final Subject subject;
    private final Settled settled;
    private final Opening opening;
    private final Clock clock;

    ReportEvents(Supplier<UpcomingEvents> dates, Subject subject, Settled settled, Opening opening, Clock clock) {
        this.dates = dates;
        this.subject = subject;
        this.settled = settled;
        this.opening = opening;
        this.clock = clock;
    }

    @Override public Set<Kind> kinds() {
        return Set.of(Kind.REPORT);
    }

    @Override public String missing(Kind kind, Instrument instrument) {
        if (dates.get().reports(instrument)) return "";
        return subject.index(instrument) ? "Ein Index veröffentlicht keine Quartalszahlen." : "Dahinter steht kein Unternehmen, das Quartalszahlen veröffentlicht.";
    }

    @Override public List<Event> events(Query query) {
        UpcomingEvents known = dates.get();
        Instrument charted = query.instrument();
        if (!known.reports(charted)) return List.of();
        LocalDate today = LocalDate.now(clock.withZone(EventTime.ZONE));
        LocalDate from = EventTime.dayOf(query.from());
        if (from.isBefore(today.minusDays(CALENDAR_DAYS))) settled.read(charted, "reports " + charted.id(), () -> known.prepare(charted));
        List<UpcomingEvent> calendar = known.between(charted, from.minusDays(SAME_REPORT_DAYS), today.plusDays(1)).stream()
                .filter(date -> date.type() == UpcomingEvent.Type.REPORT && date.entry().isPresent()).toList();
        EarningsRecord record = known.history(charted).orElse(null);
        List<PastReport> former = record == null ? List.of() : record.reports();
        String whose = subject.named(charted);
        ZoneId zone = record == null ? MarketSession.BERLIN : zone(record.subject(), known.between(charted, today.minusDays(A_QUARTER), today.plusDays(A_QUARTER)));
        List<Event> events = new ArrayList<>();
        for (PastReport report : former) {
            UpcomingEvent date = calendar.stream().filter(entry -> near(entry.day(), report.day())).findFirst().orElse(null);
            events.add(former(report, zone, date, whose, charted, today));
        }
        for (UpcomingEvent date : calendar) {
            // An estimated day that passed without a result was a guess, not a report.
            if (former.stream().anyMatch(report -> near(report.day(), date.day())) || date.estimated() && !published(date)) continue;
            events.add(dated(date, whose, charted, today));
        }
        return events;
    }

    private static boolean near(LocalDate one, LocalDate other) {
        return Math.abs(ChronoUnit.DAYS.between(one, other)) <= SAME_REPORT_DAYS;
    }

    private static boolean published(UpcomingEvent date) {
        return date.entry().orElseThrow().details() instanceof EventDetails.Earnings figures && (figures.epsActual() != null || figures.revenueActual() != null);
    }

    private static Event former(PastReport report, ZoneId zone, UpcomingEvent date, String whose, Instrument charted, LocalDate today) {
        EventTiming timing = date != null ? date.entry().orElseThrow().timing() : EventTiming.on(report.day(), report.phase(), zone);
        // What the price made of it is told by the chart from its own prices.
        String result = new PastReport(report.day(), report.phase(), report.period(), report.figures(), report.surprise(), OptionalDouble.empty(), null, false, "").sentence();
        String open = date != null ? CALENDAR : !report.link().isEmpty() ? DOCUMENT : COMPANY;
        return event(report.day(), timing, report.verdict(), result, whose, open, charted, today);
    }

    private static Event dated(UpcomingEvent date, String whose, Instrument charted, LocalDate today) {
        var entry = date.entry().orElseThrow();
        EventDetails.Earnings figures = entry.details() instanceof EventDetails.Earnings earnings ? earnings : null;
        PastReport report = new PastReport(entry.timing().date(), entry.timing().phase(), entry.period(), figures, ReportReactions.surprise(entry.details()),
                OptionalDouble.empty(), null, false, "");
        String expected = EventPhrases.expectation(entry.details());
        String text = published(date) ? report.sentence() : expected.isEmpty() ? "" : "Erwartet: " + expected + ".";
        return event(entry.timing().date(), entry.timing(), report.verdict(), text, whose, CALENDAR, charted, today);
    }

    private static Event event(LocalDate day, EventTiming timing, String verdict, String text, String whose, String open, Instrument charted, LocalDate today) {
        return new Event("report-" + charted.id() + "-" + day, Kind.REPORT, "", EventTime.answerable(timing),
                EventTime.when(GermanMoment.of(timing).orElseThrow(), today), "Quartalszahlen" + whose + (verdict.isEmpty() ? "" : " " + verdict), text, true, open);
    }

    /** Whose close "after the close" means. The calendar knows it also of the companies in New York that have their seat elsewhere. */
    private static ZoneId zone(EventSubject company, List<UpcomingEvent> dates) {
        return dates.stream().filter(date -> date.type() == UpcomingEvent.Type.REPORT).flatMap(date -> date.entry().stream()).map(entry -> entry.timing().marketZone())
                .findFirst().orElseGet(() -> {
                    boolean american = company.isin().isEmpty() ? !company.symbol().isEmpty() : company.isin().startsWith("US");
                    return american ? MarketSession.NEW_YORK : MarketSession.BERLIN;
                });
    }

    @Override public void open(Event event, Instrument instrument, Listing listing) {
        LocalDate day = LocalDate.parse(event.id().substring(event.id().length() - 10));
        switch (event.open()) {
            case CALENDAR -> dates.get().between(instrument, day.minusDays(SAME_REPORT_DAYS), day.plusDays(SAME_REPORT_DAYS)).stream()
                    .filter(date -> date.type() == UpcomingEvent.Type.REPORT).findFirst().ifPresent(opening::calendar);
            case DOCUMENT -> dates.get().history(instrument).stream().flatMap(record -> record.reports().stream())
                    .filter(report -> report.day().equals(day)).findFirst().ifPresent(report -> opening.page(report.link()));
            default -> opening.company(subject.of(instrument));
        }
    }
}
