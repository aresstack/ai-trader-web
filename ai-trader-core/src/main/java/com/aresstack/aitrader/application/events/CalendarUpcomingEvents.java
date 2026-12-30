package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.stream.Stream;

/** {@link UpcomingEvents} from the shared calendar. */
public final class CalendarUpcomingEvents implements UpcomingEvents {
    private static final Set<EventKind> COMPANY = EnumSet.of(EventKind.EARNINGS_RELEASE, EventKind.EX_DIVIDEND, EventKind.GENERAL_MEETING,
            EventKind.STOCK_SPLIT, EventKind.CAPITAL_MEASURE);
    private static final Set<EventKind> MARKET = EnumSet.of(EventKind.ECONOMIC_RELEASE, EventKind.CENTRAL_BANK, EventKind.EXPIRY);
    private static final Comparator<UpcomingEvent> ORDER = Comparator.comparing(UpcomingEvent::day)
            .thenComparing(event -> event.moment().map(GermanMoment::order).orElse(java.time.LocalTime.MIN)).thenComparing(UpcomingEvent::type);
    /** How far ahead a next report is looked for; every company reports at least twice a year. */
    private static final int AHEAD_DAYS = 200;
    /** So long whoever may wait is ready to wait for the company behind a product. */
    private static final Duration LOOKUP = Duration.ofSeconds(12);

    private final EventCalendar calendar;
    private final InstrumentLinks links;
    private final EarningsHistory history;
    private final ReportForecast forecast;

    /**
     * @param history  knows the usual move after a report; null when there is none
     * @param forecast estimates the report no source names; null when there is none
     */
    public CalendarUpcomingEvents(EventCalendar calendar, InstrumentLinks links, EarningsHistory history, ReportForecast forecast) {
        this.calendar = calendar;
        this.links = links == null ? InstrumentLinks.direct() : links;
        this.history = history;
        this.forecast = forecast;
    }

    public CalendarUpcomingEvents(EventCalendar calendar, InstrumentLinks links, EarningsHistory history) {
        this(calendar, links, history, null);
    }

    private LocalDate today() {
        return LocalDate.now(calendar.clock().withZone(GermanMoment.ZONE));
    }

    @Override public List<UpcomingEvent> between(Instrument instrument, LocalDate from, LocalDate to) {
        if (instrument == null || to.isBefore(from)) return List.of();
        InstrumentLinks.Link link = links.of(instrument);
        List<UpcomingEvent> events = new ArrayList<>();
        // An event late in New York or early in Tokyo is another day here: look one day wider, then sort out by the German day.
        for (CalendarEntry entry : entries(link.keys(), COMPANY, from.minusDays(1), to.plusDays(1))) {
            GermanMoment moment = GermanMoment.of(entry.timing()).orElseThrow();
            if (moment.day().isBefore(from) || moment.day().isAfter(to)) continue;
            // The dividend goes to the holder of the share, not to the holder of a warrant on it.
            events.add(company(entry, moment, link.product()));
        }
        estimate(instrument, link).filter(event -> !event.day().isBefore(from) && !event.day().isAfter(to)).ifPresent(events::add);
        LocalDate expiry = link.expiry();
        if (expiry != null && !expiry.isBefore(from) && !expiry.isAfter(to)) events.add(expiry(expiry));
        events.sort(ORDER);
        return List.copyOf(events);
    }

    /** The next report as former ones let expect it, while no source names its day. */
    private Optional<UpcomingEvent> estimate(Instrument instrument, InstrumentLinks.Link link) {
        if (forecast == null || !links.reports(instrument)) return Optional.empty();
        return forecast.next(links.company(instrument)).map(entry -> company(entry, GermanMoment.of(entry.timing()).orElseThrow(), link.product()));
    }

    private List<CalendarEntry> entries(Set<String> keys, Set<EventKind> kinds, LocalDate from, LocalDate to) {
        if (keys.isEmpty()) return List.of();
        return calendar.entries(EventQuery.between(from, to).ofKinds(kinds).forSubjects(keys));
    }

    private UpcomingEvent company(CalendarEntry entry, GermanMoment moment, boolean product) {
        LocalDate today = today();
        boolean estimated = entry.status() == EventStatus.ESTIMATED;
        return switch (entry.kind()) {
            case EX_DIVIDEND -> {
                String amount = EventPhrases.dividend(entry.details());
                String text = "Ex-Tag " + EventPhrases.on(moment.day(), today) + (amount.isEmpty() ? "" : ": " + amount) + ". "
                        + (product ? "Der Kurs der Aktie fällt dann meist um diesen Betrag; Inhaber des Scheins bekommen die Dividende nicht."
                        : "Der Kurs fällt dann meist um diesen Betrag.");
                yield new UpcomingEvent(UpcomingEvent.Type.EX_DIVIDEND, moment.day(), Optional.of(moment), estimated, "Ex-Tag", text, OptionalDouble.empty(), Optional.of(entry));
            }
            case GENERAL_MEETING -> new UpcomingEvent(UpcomingEvent.Type.MEETING, moment.day(), Optional.of(moment), estimated, "Hauptversammlung",
                    "Hauptversammlung " + EventPhrases.on(moment.day(), today) + ".", OptionalDouble.empty(), Optional.of(entry));
            case STOCK_SPLIT, CAPITAL_MEASURE -> {
                String title = entry.timing().rawText().isEmpty() ? entry.kind().label() : entry.timing().rawText();
                yield new UpcomingEvent(UpcomingEvent.Type.CAPITAL, moment.day(), Optional.of(moment), estimated, title,
                        title + " " + EventPhrases.on(moment.day(), today) + ". " + (product ? CapitalStep.PRODUCTS : CapitalStep.of(entry).meaning()),
                        OptionalDouble.empty(), Optional.of(entry));
            }
            default -> {
                OptionalDouble usual = usual(entry.subject());
                yield new UpcomingEvent(UpcomingEvent.Type.REPORT, moment.day(), Optional.of(moment), estimated, "Quartalszahlen",
                        report(entry, moment, today, estimated, usual, product), usual, Optional.of(entry));
            }
        };
    }

    private OptionalDouble usual(EventSubject subject) {
        return history == null ? OptionalDouble.empty() : history.usual(subject);
    }

    @Override public void prepare(Instrument instrument) {
        if (history != null && instrument != null) history.request(company(instrument));
    }

    @Override public Optional<EarningsRecord> history(Instrument instrument) {
        return history == null || instrument == null ? Optional.empty() : history.known(company(instrument));
    }

    @Override public Optional<EarningsRecord> readHistory(Instrument instrument) {
        if (history == null || instrument == null) return Optional.empty();
        // Only the underlying of a product leads to a company, and only the ticker to its documents.
        Instant end = Instant.now().plus(LOOKUP);
        try {
            while (searching(instrument) && Instant.now().isBefore(end)) Thread.sleep(100);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return history(instrument);
        }
        return Optional.of(history.fresh(company(instrument)));
    }

    /** As the calendar names it, because that is how it is looked for elsewhere, completed by what the security itself tells. */
    private EventSubject company(Instrument instrument) {
        EventSubject company = links.company(instrument);
        return nextReport(instrument).flatMap(UpcomingEvent::entry).map(entry -> entry.subject().completedBy(company)).orElse(company);
    }

    /** "Quartalszahlen am Donnerstag, 15. Januar, nach Börsenschluss (ab 22:00 Uhr). Üblich sind danach ±6 %."; for a product with the name of the company. */
    private static String report(CalendarEntry entry, GermanMoment moment, LocalDate today, boolean estimated, OptionalDouble usual, boolean product) {
        boolean over = entry.details() instanceof EventDetails.Earnings earnings && earnings.epsActual() != null;
        String what = product ? "Quartalszahlen von " + CompanyNames.of(entry.subject()) : "Quartalszahlen";
        String text = ReportForecast.made(entry) ? what + " voraussichtlich " + EventPhrases.around(moment.day(), today) + ", vor einem Jahr kamen sie am "
                + ReportForecast.yearBefore(entry) + "."
                : estimated ? what + " voraussichtlich " + EventPhrases.on(moment.day(), today) + ", der Tag ist noch nicht bestätigt."
                : over ? "Die " + what + " kamen " + EventPhrases.on(moment.day(), today) + "." : what + " " + EventPhrases.on(moment, today) + ".";
        return usual.isEmpty() ? text : text + " Üblich sind danach ±" + BriefingText.percent(usual.getAsDouble()) + (product ? " bei der Aktie." : ".");
    }

    private UpcomingEvent expiry(LocalDate day) {
        return new UpcomingEvent(UpcomingEvent.Type.EXPIRY, day, Optional.empty(), false, "Fälligkeit",
                "Der Schein läuft " + EventPhrases.on(day, today()) + " aus. Bis dahin muss die Bewegung da sein, danach bleibt der innere Wert oder nichts.",
                OptionalDouble.empty(), Optional.empty());
    }

    @Override public Optional<UpcomingEvent> nextReport(Instrument instrument) {
        LocalDate today = today();
        return between(instrument, today, today.plusDays(AHEAD_DAYS)).stream().filter(event -> event.type() == UpcomingEvent.Type.REPORT)
                .filter(event -> !(event.entry().map(CalendarEntry::details).orElse(null) instanceof EventDetails.Earnings earnings) || earnings.epsActual() == null)
                .findFirst();
    }

    @Override public boolean reports(Instrument instrument) {
        return instrument == null || links.reports(instrument);
    }

    @Override public boolean searching(Instrument instrument) {
        return instrument != null && !links.of(instrument).settled();
    }

    @Override public List<UpcomingEvent> warnings(Instrument instrument, LocalDate from, LocalDate to) {
        List<UpcomingEvent> own = UpcomingEvents.super.warnings(instrument, from, to);
        if (instrument != null) {
            // An estimated report may come some days earlier, and then it falls into the days asked for.
            own = Stream.concat(own.stream(), between(instrument, to.plusDays(1), to.plusDays(ReportRhythm.AROUND_DAYS)).stream()
                    .filter(event -> event.type() == UpcomingEvent.Type.REPORT && event.estimated())).toList();
        }
        if (instrument == null || links.reports(instrument) || !links.of(instrument).product() && !instrument.isIndex()) return own;
        // Every month has several such dates; whoever buys now is surprised by the next ones only.
        LocalDate next = from.plusDays(1);
        while (next.getDayOfWeek().getValue() > DayOfWeek.FRIDAY.getValue()) next = next.plusDays(1);
        return Stream.concat(own.stream(), market(from, to.isBefore(next) ? to : next).stream()).sorted(ORDER).toList();
    }

    @Override public boolean reportsKnown(Instrument instrument, LocalDate to) {
        if (instrument == null) return false;
        if (!links.reports(instrument)) return true;
        InstrumentLinks.Link link = links.of(instrument);
        LocalDate today = today();
        // A known next report also says that none comes before it.
        if (entries(link.keys(), EnumSet.of(EventKind.EARNINGS_RELEASE), today, today.plusDays(AHEAD_DAYS)).stream().findAny().isPresent()) return true;
        // So does an estimate, and a report that may come in these days is told by the warnings.
        if (estimate(instrument, link).isPresent()) return true;
        // The market-wide lists cover US companies only; for others an empty calendar means nothing.
        boolean american = link.keys().stream().anyMatch(key -> key.startsWith("US") && key.length() == 12) || !link.product() && american(instrument);
        return american && calendar.uncovered(EventQuery.between(today, to.isBefore(today) ? today : to).ofKinds(EnumSet.of(EventKind.EARNINGS_RELEASE))).isEmpty();
    }

    private static boolean american(Instrument instrument) {
        return instrument.isin().toUpperCase(Locale.ROOT).startsWith("US");
    }

    @Override public List<UpcomingEvent> market(LocalDate from, LocalDate to) {
        if (to.isBefore(from)) return List.of();
        Collection<CalendarEntry> entries = calendar.entries(EventQuery.between(from.minusDays(1), to.plusDays(1)).ofKinds(MARKET));
        LocalDate today = today();
        return new CalendarItems(EconomicTopics.standard(), List.of(), Set.of()).of(entries).stream()
                .filter(CalendarSelection.IMPORTANT::shows).filter(item -> !item.day().isBefore(from) && !item.day().isAfter(to))
                .map(item -> new UpcomingEvent(item.group() == CalendarItem.Group.CENTRAL_BANK ? UpcomingEvent.Type.CENTRAL_BANK : UpcomingEvent.Type.ECONOMY,
                        item.day(), Optional.of(item.moment()), item.estimated(), item.title(),
                        item.title() + " " + EventPhrases.on(item.moment(), today) + ".", OptionalDouble.empty(), Optional.of(item.entry())))
                .sorted(ORDER).toList();
    }

    @Override public AutoCloseable onChange(Runnable listener) {
        AutoCloseable dates = calendar.onChange(changes -> listener.run());
        AutoCloseable underlyings = links.onChange(listener);
        AutoCloseable moves = history == null ? () -> { } : history.onChange(subject -> listener.run());
        AutoCloseable estimates = forecast == null ? () -> { } : forecast.onChange(listener);
        return () -> {
            dates.close();
            underlyings.close();
            moves.close();
            estimates.close();
        };
    }
}
