package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.today.DayPhase;
import com.aresstack.aitrader.application.today.Kept;
import com.aresstack.aitrader.application.today.TodayCard;
import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayMoment;
import com.aresstack.aitrader.application.today.TodayTarget;
import com.aresstack.aitrader.application.today.TodayText;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * The dates of the day by their time: reports of the user's own companies and of the large American ones, central
 * banks, economic figures, expiry days, dividends. In the evening the next trading day joins in, at the weekend the
 * card shows the week that comes.
 */
public final class EventsCard implements TodayCard {
    public static final String KEY = "events";
    private static final int MOST = 5;
    /** What weighs less moves no market and concerns nothing of the user's. */
    private static final double ENOUGH = 30;
    /** So far ahead the calendar's sources are asked. */
    private static final int AHEAD = 8;

    private final EventCalendar calendar;
    private final OwnValues values;
    private final Supplier<Set<String>> held;
    private final Kept<Boolean> refreshed;

    /**
     * @param held identifiers of what stands behind the open positions, as the calendar resolves them; may be empty
     */
    public EventsCard(EventCalendar calendar, OwnValues values, Supplier<Set<String>> held, Supplier<Instant> now, Executor worker, LongSupplier nanos) {
        this.calendar = Objects.requireNonNull(calendar, "calendar");
        this.values = Objects.requireNonNull(values, "values");
        this.held = Objects.requireNonNull(held, "held");
        // The sources keep their own pace towards their providers; asking them again costs nothing when nothing is due.
        refreshed = new Kept<>(worker, nanos, Duration.ofMinutes(30), Duration.ofMinutes(5), () -> {
            LocalDate today = now.get().atZone(TodayMoment.ZONE).toLocalDate();
            calendar.refresh(EventQuery.between(today, today.plusDays(AHEAD)));
            return true;
        });
    }

    @Override public String key() { return KEY; }
    @Override public String title() { return "Heute wichtig"; }
    @Override public String meaning() { return "Termine nach deutscher Zeit: Zahlen deiner Werte und großer US-Unternehmen, Notenbanken, Konjunktur, Verfallstage, Dividenden."; }
    @Override public TodayTarget target() { return TodayTarget.window(PanelKind.EVENT_CALENDAR); }

    @Override public int rank(DayPhase phase) {
        return switch (phase) {
            case MORNING -> 10;
            case TRADING -> 30;
            case EVENING -> 20;
            case WEEKEND -> 20;
        };
    }

    /** Something that happens, ready to be shown and weighed. */
    private record Date(LocalDate day, Instant order, double weight, TodayLine line) {
    }

    @Override public TodayContent load(TodayMoment moment) {
        refreshed.get();
        LocalDate today = moment.today();
        LocalDate from = moment.weekend() ? today.plusDays(1) : today;
        LocalDate to = until(moment);
        OwnValues.Values own = values.values();
        Set<String> keys = new HashSet<>(own.keys());
        keys.addAll(held.get());

        List<Date> dates = new ArrayList<>();
        // An American evening is the next day here, so one day more is read and sorted by its German date.
        EventQuery span = EventQuery.between(from.minusDays(1), to);
        Set<String> mine = new HashSet<>();
        if (!keys.isEmpty()) calendar.entries(span.forSubjects(keys)).forEach(entry -> mine.add(entry.id()));
        List<CalendarEntry> all = calendar.entries(span.ofKinds(EnumSet.complementOf(EnumSet.of(EventKind.DIVIDEND_PAYMENT, EventKind.ECONOMIC_RELEASE))));
        for (CalendarEntry entry : all) {
            if (entry.kind() == EventKind.EARNINGS_CALL && release(entry, all)) continue;
            date(entry, mine.contains(entry.id()), own.subjects(), moment).ifPresent(dates::add);
        }
        dates.addAll(figures(calendar.entries(span.ofKinds(Set.of(EventKind.ECONOMIC_RELEASE))), moment));
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            LocalDate that = day;
            boolean known = all.stream().anyMatch(entry -> entry.kind() == EventKind.EXPIRY && that.equals(entry.timing().date()));
            if (!known) expiry(day, moment).ifPresent(dates::add);
            if (day.isAfter(today)) resting(day, moment).ifPresent(dates::add);
        }
        for (OwnValues.Own value : own.own()) ending(value, moment).ifPresent(dates::add);

        List<TodayLine> lines = dates.stream().filter(date -> !date.day().isBefore(from) && !date.day().isAfter(to) && date.weight() >= ENOUGH)
                .sorted(Comparator.comparingDouble(Date::weight).reversed().thenComparing(Date::order)).limit(MOST)
                .sorted(Comparator.comparing(Date::day).thenComparing(Date::order)).map(Date::line).toList();
        boolean pending = refreshed.pending() || own.pending();
        String title = title(moment, to);
        if (!lines.isEmpty()) return TodayContent.of(lines).titled(title).pending(pending);
        if (pending) return TodayContent.PENDING;
        return TodayContent.nothing(moment.weekend() ? "Nichts Wichtiges im Kalender." : "Heute steht nichts Wichtiges an.").titled(title);
    }

    // ── Which days ─────────────────────────────────────────────

    /** The last day the card looks at. */
    private static LocalDate until(TodayMoment moment) {
        LocalDate today = moment.today();
        LocalDate next = TodayMoment.nextTradingDay(today);
        return switch (moment.phase()) {
            case MORNING, TRADING -> today;
            case EVENING -> next;
            case WEEKEND -> next.with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY));
        };
    }

    private static String title(TodayMoment moment, LocalDate to) {
        LocalDate today = moment.today();
        if (moment.phase() == DayPhase.EVENING) return "Heute und " + (to.equals(today.plusDays(1)) ? "morgen" : TodayText.weekday(to));
        if (!moment.weekend()) return "";
        LocalDate next = TodayMoment.nextTradingDay(today);
        return next.isAfter(today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))) ? "Nächste Woche" : "Die nächsten Tage";
    }

    // ── Reports, dividends, meetings, central banks ────────────

    /** A call belongs to the report of the same day and is not told beside it. */
    private static boolean release(CalendarEntry call, List<CalendarEntry> all) {
        return all.stream().anyMatch(entry -> entry.kind() == EventKind.EARNINGS_RELEASE && entry.subject().sameAs(call.subject())
                && entry.timing().dated() && Math.abs(entry.timing().date().toEpochDay() - call.timing().date().toEpochDay()) <= 1);
    }

    private Optional<Date> date(CalendarEntry entry, boolean mine, List<OwnValues.Own> own, TodayMoment moment) {
        double weight = switch (entry.kind()) {
            case EARNINGS_RELEASE, EARNINGS_CALL -> mine ? 100 : size(entry.subject());
            case EX_DIVIDEND -> mine ? 90 : 0;
            case GENERAL_MEETING -> mine ? 40 : 0;
            case CENTRAL_BANK -> title(entry).toLowerCase(Locale.ROOT).matches(".*(\\bfed\\b|fomc|ezb|ecb|usa).*") ? 95 : 50;
            case EXPIRY -> 60;
            case POLITICS -> 45;
            default -> 0;
        };
        if (weight < ENOUGH) return Optional.empty();
        When when = When.of(entry.timing(), moment);
        boolean over = when.over() || reported(entry);
        TodayLine line = TodayLine.of(entry.id(), entry.subject().company() ? TodayText.name(entry.subject().name()) : title(entry))
                .lead(when.lead()).note(note(entry, over)).past(over).own(mine).detail(detail(entry, when));
        TodayTarget target = TodayTarget.in(PanelKind.EVENT_CALENDAR, entry.id());
        OwnValues.Own value = !mine ? null : own.stream().filter(item -> item.keys().stream().anyMatch(entry.subject()::identifiedBy)).findFirst().orElse(null);
        if (value != null) line = named(line, value).to(target.about(value.instrument(), value.listing()));
        else line = line.to(target);
        return Optional.of(new Date(when.day(), when.order(), weighed(weight, over, mine, moment), line));
    }

    /** The user knows the security by the name it has in the depot or the watchlist; a ticker alone says little. */
    private static TodayLine named(TodayLine line, OwnValues.Own value) {
        String name = TodayText.name(value.instrument().name());
        return line.text().isBlank() || line.text().length() > name.length() && !name.isBlank()
                ? new TodayLine(line.key(), line.lead(), name, line.note(), line.value(), line.change(), line.trend(), line.course(), line.detail(), line.past(), line.own(), line.target())
                : line;
    }

    /** What is over steps back; in the evening it has been read already. */
    private static double weighed(double weight, boolean over, boolean mine, TodayMoment moment) {
        if (!over) return weight;
        return weight * (moment.phase() == DayPhase.EVENING && !mine ? 0.35 : 0.7);
    }

    /** How much a report counts for the whole market, by the size of the company in dollars. */
    private static double size(EventSubject company) {
        double value = company.marketCap() == null || !company.marketCapCurrency().isEmpty() && !"USD".equalsIgnoreCase(company.marketCapCurrency()) ? 0
                : company.marketCap().doubleValue() / 1e9;
        return value >= 1000 ? 80 : value >= 500 ? 72 : value >= 200 ? 62 : value >= 100 ? 52 : value >= 50 ? 36 : 0;
    }

    private static boolean reported(CalendarEntry entry) {
        return entry.details() instanceof EventDetails.Earnings earnings && earnings.epsActual() != null;
    }

    private static String title(CalendarEntry entry) {
        return entry.details() instanceof EventDetails.Economic economic && !economic.title().isBlank() ? economic.title()
                : entry.subject().name().isBlank() ? entry.kind().label() : entry.subject().name();
    }

    private static String note(CalendarEntry entry, boolean over) {
        return switch (entry.kind()) {
            case EARNINGS_RELEASE, EARNINGS_CALL -> earnings(entry, over);
            case EX_DIVIDEND -> "Erster Tag ohne die Dividende" + (entry.details() instanceof EventDetails.Dividend dividend && dividend.amount() != null
                    ? " von " + TodayText.price(dividend.amount(), dividend.currency()) + " je Aktie" : "");
            case GENERAL_MEETING -> "Hauptversammlung";
            case EXPIRY -> "Optionen und Terminkontrakte laufen aus";
            default -> "";
        };
    }

    private static String earnings(CalendarEntry entry, boolean over) {
        String unsure = !over && entry.status() == EventStatus.ESTIMATED ? ", Termin noch nicht bestätigt" : "";
        if (!(entry.details() instanceof EventDetails.Earnings earnings)) return "Quartalszahlen" + unsure;
        BigDecimal expected = earnings.epsEstimate();
        BigDecimal actual = earnings.epsActual();
        if (actual != null && expected != null) {
            int better = actual.compareTo(expected);
            return "Quartalszahlen " + (better > 0 ? "besser als erwartet: " : better < 0 ? "schlechter als erwartet: " : "wie erwartet: ")
                    + TodayText.price(actual, earnings.currency()) + (better == 0 ? "" : " statt " + TodayText.price(expected, earnings.currency())) + " je Aktie";
        }
        if (actual != null) return "Quartalszahlen: " + TodayText.price(actual, earnings.currency()) + " je Aktie";
        return "Quartalszahlen" + (expected == null ? "" : ", erwartet " + TodayText.price(expected, earnings.currency()) + " je Aktie") + unsure;
    }

    private static String detail(CalendarEntry entry, When when) {
        List<String> parts = new ArrayList<>();
        if (!entry.subject().name().isBlank() && entry.subject().company()) parts.add(entry.subject().name());
        parts.add(entry.kind().label() + ", " + when.spoken());
        if (entry.kind() == EventKind.EX_DIVIDEND) parts.add("Wer die Aktie ab heute kauft, bekommt diese Dividende nicht mehr. Der Kurs fällt meist um etwa diesen Betrag.");
        if (entry.kind() == EventKind.EARNINGS_RELEASE && entry.details() instanceof EventDetails.Earnings earnings && earnings.revenueEstimate() != null) {
            parts.add("Umsatz erwartet: " + large(earnings.revenueEstimate(), earnings.currency())
                    + (earnings.revenueActual() == null ? "" : ", gemeldet: " + large(earnings.revenueActual(), earnings.currency())));
        }
        if (entry.conflicting()) parts.add("Die Quellen nennen verschiedene Tage.");
        return String.join("\n", parts);
    }

    private static String large(BigDecimal value, String currency) {
        double size = Math.abs(value.doubleValue());
        String unit = "USD".equalsIgnoreCase(currency) ? " $" : "EUR".equalsIgnoreCase(currency) ? " €" : currency.isBlank() ? "" : " " + currency;
        return size >= 1e9 ? TodayText.number(value.doubleValue() / 1e9, 1) + " Mrd." + unit : TodayText.number(value.doubleValue() / 1e6, 0) + " Mio." + unit;
    }

    // ── Economic figures ───────────────────────────────────────

    /** One published value with what it is called here. */
    private record Named(CalendarEntry entry, EconomicFigure figure, When when) {
        EventDetails.Economic details() {
            return (EventDetails.Economic) entry.details();
        }
    }

    /**
     * One line for each country and time: a report brings a dozen figures at once, of which the weightiest speaks for
     * all. Figures without a time stay apart.
     */
    private static List<Date> figures(List<CalendarEntry> entries, TodayMoment moment) {
        Map<String, List<Named>> together = new LinkedHashMap<>();
        for (CalendarEntry entry : entries) {
            if (!(entry.details() instanceof EventDetails.Economic economic) || !entry.timing().dated()) continue;
            EconomicFigure figure = EconomicFigure.of(economic.title()).orElse(null);
            if (figure == null) continue;
            When when = When.of(entry.timing(), moment);
            String place = EconomicFigure.place(entry.subject().country());
            together.computeIfAbsent(when.day() + "|" + place + "|" + (entry.timing().exactTime() == null ? figure.name() : when.order()), key -> new ArrayList<>())
                    .add(new Named(entry, figure, when));
        }
        List<Date> dates = new ArrayList<>();
        for (List<Named> group : together.values()) {
            Named first = group.stream().max(Comparator.comparingDouble((Named named) -> named.figure().weight()).thenComparing(EventsCard::telling)).orElseThrow();
            String country = first.entry().subject().country();
            boolean over = first.when().over() || first.details().actual() != null;
            double weight = first.figure().weight() * (first.figure().placed() ? EconomicFigure.reach(country) : 1);
            Set<String> others = new java.util.LinkedHashSet<>();
            group.stream().sorted(Comparator.comparingDouble((Named named) -> named.figure().weight()).reversed()).map(named -> named.figure().name())
                    .filter(name -> !name.equals(first.figure().name())).forEach(others::add);
            StringBuilder detail = new StringBuilder(first.figure().meaning()).append('\n').append(TodayText.capital(first.when().spoken()));
            if (!others.isEmpty()) detail.append("\nZur selben Zeit: ").append(String.join(", ", others)).append('.');
            dates.add(new Date(first.when().day(), first.when().order(), weighed(weight, over, false, moment),
                    TodayLine.of(first.entry().id(), first.figure().in(country)).lead(first.when().lead()).note(readings(first.details())).past(over)
                            .detail(detail.toString()).to(TodayTarget.in(PanelKind.EVENT_CALENDAR, first.entry().id()))));
        }
        return dates;
    }

    /** Of several values of the same figure the yearly rate with an expectation tells the most. */
    private static int telling(Named named) {
        String title = named.details().title().toLowerCase(Locale.ROOT);
        return (named.details().consensus() != null ? 2 : 0) + (title.contains("yoy") || title.contains("jahr") ? 1 : 0);
    }

    private static String readings(EventDetails.Economic figure) {
        if (figure.actual() != null) {
            if (figure.consensus() == null) return reading(figure.actual()) + (figure.previous() == null ? "" : ", zuvor " + reading(figure.previous()));
            return figure.actual().value().compareTo(figure.consensus().value()) == 0 ? reading(figure.actual()) + ", wie erwartet"
                    : reading(figure.actual()) + " statt erwarteter " + reading(figure.consensus());
        }
        List<String> parts = new ArrayList<>();
        if (figure.consensus() != null) parts.add("erwartet " + reading(figure.consensus()));
        if (figure.previous() != null) parts.add("zuletzt " + reading(figure.previous()));
        return String.join(", ", parts);
    }

    private static String reading(EventDetails.Reading reading) {
        BigDecimal value = reading.value().stripTrailingZeros();
        String number = TodayText.number(value.doubleValue(), Math.max(0, Math.min(3, Math.max(reading.value().scale(), 0))));
        return switch (reading.unit()) {
            case "" -> number;
            case "K" -> number + " Tsd.";
            case "M" -> number + " Mio.";
            case "B" -> number + " Mrd.";
            case "T" -> number + " Bio.";
            case "$ B" -> number + " Mrd. $";
            case "$ M" -> number + " Mio. $";
            default -> number + " " + reading.unit();
        };
    }

    // ── What follows from the calendar alone ───────────────────

    /** The third Friday of a month: options expire, in March, June, September and December futures as well. */
    private static Optional<Date> expiry(LocalDate day, TodayMoment moment) {
        LocalDate third = day.withDayOfMonth(1).with(TemporalAdjusters.dayOfWeekInMonth(3, DayOfWeek.FRIDAY));
        while (!TodayMoment.xetra().tradingDay(third)) third = third.minusDays(1);
        if (!third.equals(day)) return Optional.empty();
        boolean large = day.getMonthValue() % 3 == 0;
        When when = When.on(day, moment);
        return Optional.of(new Date(day, when.order(), large ? 64 : 44, TodayLine.of("expiry-" + day, large ? "Großer Verfallstag" : "Verfallstag für Optionen")
                .lead(when.lead()).note(large ? "Optionen und Terminkontrakte laufen aus" : "").past(when.over())
                .detail("An diesem Tag laufen Optionen" + (large ? " und Terminkontrakte" : "") + " auf Aktien und Indizes aus. Die Kurse können dann ohne Nachricht stärker schwanken.")
                .to(TodayTarget.window(PanelKind.EVENT_CALENDAR))));
    }

    /** A weekday on which an exchange stays closed or closes early. */
    private static Optional<Date> resting(LocalDate day, TodayMoment moment) {
        if (day.getDayOfWeek().getValue() > 5) return Optional.empty();
        TradingCalendar xetra = TodayMoment.xetra();
        TradingCalendar newYork = TodayMoment.newYork();
        boolean here = xetra.tradingDay(day);
        boolean there = newYork.tradingDay(day);
        When when = When.on(day, moment);
        String text;
        double weight;
        if (!here || !there) {
            text = !here && !there ? "Börsen geschlossen" : here ? "New York geschlossen" : "Xetra geschlossen";
            weight = 74;
        } else if (newYork.shortDay(day)) {
            text = "New York schließt um " + TodayText.time(newYork.sessionEnd(day)) + " Uhr";
            weight = 56;
        } else if (xetra.shortDay(day)) {
            text = "Xetra schließt um " + TodayText.time(xetra.sessionEnd(day)) + " Uhr";
            weight = 56;
        } else {
            return Optional.empty();
        }
        String name = (here ? newYork : xetra).holiday(day).or(() -> newYork.holiday(day)).or(() -> xetra.holiday(day)).orElse("");
        return Optional.of(new Date(day, day.atStartOfDay(TodayMoment.ZONE).toInstant(), weight,
                TodayLine.of("closed-" + day, text).lead(when.lead()).note(name).to(TodayTarget.window(PanelKind.EVENT_CALENDAR))));
    }

    /** The last day of a product the user holds or watches. */
    private static Optional<Date> ending(OwnValues.Own value, TodayMoment moment) {
        LocalDate day = value.behind() == null ? null : value.behind().expiry();
        if (day == null) return Optional.empty();
        When when = When.on(day, moment);
        return Optional.of(new Date(day, when.order(), value.held() ? 97 : 60, TodayLine.of("ends-" + value.instrument().id(), TodayText.name(value.instrument().name()))
                .lead(when.lead()).note("Letzter Tag, danach verfällt der Schein").past(when.over()).own(true)
                .detail("Laufzeitende " + TodayText.day(day) + ". Der letzte Handelstag kann einen Tag früher sein.").to(TodayTarget.chart(value.instrument(), value.listing()))));
    }

    // ── When ───────────────────────────────────────────────────

    /**
     * A date in German time.
     *
     * @param order  where it stands within its day
     * @param lead   what stands before the line: "14:30", "vor 15:30", "ab 22:00", with the weekday on another day
     * @param spoken the same as a sentence says it
     */
    private record When(LocalDate day, Instant order, String lead, String spoken, boolean over) {
        /** A whole day. */
        static When on(LocalDate day, TodayMoment moment) {
            return new When(day, day.plusDays(1).atStartOfDay(TodayMoment.ZONE).toInstant().minusSeconds(1), weekday(day, moment).strip(),
                    TodayText.ahead(day, moment.today()), day.isBefore(moment.today()));
        }

        static When of(EventTiming timing, TodayMoment moment) {
            MarketSession session = MarketSession.of(timing.marketZone()).orElse(null);
            if (timing.exactTime() != null || session != null && (timing.phase() == MarketPhase.BEFORE_OPEN || timing.phase() == MarketPhase.AFTER_CLOSE)) {
                boolean exact = timing.exactTime() != null;
                boolean early = !exact && timing.phase() == MarketPhase.BEFORE_OPEN;
                Instant at = (exact ? timing.date().atTime(timing.exactTime()) : timing.date().atTime(early ? session.open() : session.close()))
                        .atZone(timing.marketZone()).toInstant();
                LocalDate day = at.atZone(TodayMoment.ZONE).toLocalDate();
                String word = exact ? "" : early ? "vor " : "ab ";
                boolean over = exact || early ? !moment.now().isBefore(at) : day.isBefore(moment.today());
                return new When(day, early ? at.minusSeconds(60) : at, weekday(day, moment) + word + TodayText.time(at),
                        TodayText.ahead(day, moment.today()) + (exact ? " um " : " " + word) + TodayText.time(at) + " Uhr", over);
            }
            When whole = on(timing.date(), moment);
            return new When(whole.day(), whole.order(), whole.lead(), whole.spoken() + ", Uhrzeit nicht bekannt", whole.over());
        }

        private static String weekday(LocalDate day, TodayMoment moment) {
            return day.equals(moment.today()) ? "" : TodayText.shortWeekday(day) + " ";
        }
    }
}
