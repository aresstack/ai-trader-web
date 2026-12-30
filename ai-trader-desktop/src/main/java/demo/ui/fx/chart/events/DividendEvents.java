package demo.ui.fx.chart.events;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.chart.ChartEvents.Event;
import com.aresstack.aitrader.application.chart.ChartEvents.Kind;
import com.aresstack.aitrader.application.chart.ChartEvents.Query;
import com.aresstack.aitrader.application.chart.ChartEvents.Source;
import com.aresstack.aitrader.application.events.EventPhrases;
import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.domain.DividendRecord;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.events.EventTiming;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/** The dividends of a share: the days without it from the calendar, and the years before from the company's figures. */
final class DividendEvents implements Source {
    /** Only a chart this long shows a payment the calendar does not know any more. */
    private static final int CALENDAR_DAYS = 100;
    /** The provider lists the day of payment, the calendar the day without the dividend; both mean the same one. */
    private static final int SAME_DIVIDEND_DAYS = 45;

    private final Supplier<UpcomingEvents> dates;
    private final SecurityInformation companies;
    private final Subject subject;
    private final Settled settled;
    private final Opening opening;
    private final Clock clock;

    /** @param companies the figures of the companies; null where there are none */
    DividendEvents(Supplier<UpcomingEvents> dates, SecurityInformation companies, Subject subject, Settled settled, Opening opening, Clock clock) {
        this.dates = dates;
        this.companies = companies;
        this.subject = subject;
        this.settled = settled;
        this.opening = opening;
        this.clock = clock;
    }

    @Override public Set<Kind> kinds() {
        return Set.of(Kind.DIVIDEND);
    }

    @Override public String missing(Kind kind, Instrument instrument) {
        if (subject.share(instrument) != null || subject.open(instrument)) return "";
        return subject.index(instrument) ? "Ein Index zahlt keine Dividende." : "Dividenden sind nur für Aktien bekannt.";
    }

    @Override public List<Event> events(Query query) {
        Instrument charted = query.instrument();
        LocalDate today = LocalDate.now(clock.withZone(EventTime.ZONE));
        LocalDate from = EventTime.dayOf(query.from());
        String whose = subject.named(charted);
        List<Event> events = new ArrayList<>();
        List<LocalDate> days = new ArrayList<>();
        for (UpcomingEvent date : dates.get().between(charted, from, today.plusDays(1))) {
            if (date.type() != UpcomingEvent.Type.EX_DIVIDEND || date.entry().isEmpty()) continue;
            EventTiming timing = date.entry().get().timing();
            days.add(timing.date());
            String amount = EventPhrases.dividend(date.entry().get().details());
            events.add(new Event("dividend-" + charted.id() + "-" + timing.date(), Kind.DIVIDEND, "", EventTime.answerable(timing), EventTime.day(date.day(), today),
                    "Dividende" + whose + (amount.isEmpty() ? "" : ": " + amount),
                    whose.isEmpty() ? "Ab diesem Tag wird die Aktie ohne die Dividende gehandelt. Der Kurs fällt dann meist um diesen Betrag."
                            : "Ab diesem Tag wird die Aktie ohne die Dividende gehandelt. Inhaber des Scheins bekommen sie nicht.", false, ReportEvents.CALENDAR));
        }
        Instrument share = subject.share(charted);
        if (share == null || companies == null || !from.isBefore(today.minusDays(CALENDAR_DAYS))) return events;
        settled.read(charted, "dividends " + share.isin(), () -> companies.ensureFundamentals(share.isin()));
        companies.fundamentals(share.isin()).stream().flatMap(figures -> figures.dividends().stream())
                .filter(paid -> paid.date() != null && paid.amount() != null && paid.amount().signum() > 0)
                .filter(paid -> days.stream().noneMatch(day -> Math.abs(ChronoUnit.DAYS.between(day, paid.date())) <= SAME_DIVIDEND_DAYS))
                .forEach(paid -> events.add(paid(paid, whose, charted, today)));
        return events;
    }

    private static Event paid(DividendRecord paid, String whose, Instrument charted, LocalDate today) {
        String title = "Dividende" + whose + (paid.period().isBlank() ? "" : " für " + paid.period()) + ": " + BriefingText.price(paid.amount(), paid.currency()) + " je Aktie";
        String yield = paid.yield() == null || paid.yield().signum() <= 0 ? "" : "Das waren " + BriefingText.percent(paid.yield().doubleValue()) + " des Kurses.";
        return new Event("dividend-" + charted.id() + "-" + paid.date(), Kind.DIVIDEND, "", EventTime.startOf(paid.date()), EventTime.day(paid.date(), today),
                title, yield, false, ReportEvents.COMPANY);
    }

    @Override public void open(Event event, Instrument instrument, Listing listing) {
        LocalDate day = LocalDate.parse(event.id().substring(event.id().length() - 10));
        if (event.open().equals(ReportEvents.CALENDAR)) {
            dates.get().between(instrument, day.minusDays(1), day.plusDays(1)).stream().filter(date -> date.type() == UpcomingEvent.Type.EX_DIVIDEND)
                    .findFirst().ifPresent(opening::calendar);
        } else {
            opening.company(subject.of(instrument));
        }
    }
}
