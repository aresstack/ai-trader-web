package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarReader;
import com.aresstack.aitrader.application.events.CalendarSelection;
import com.aresstack.aitrader.application.events.CalendarText;
import com.aresstack.aitrader.application.events.EarningsRecord;
import com.aresstack.aitrader.application.events.EventPhrases;
import com.aresstack.aitrader.application.events.ExchangeDay;
import com.aresstack.aitrader.application.events.GermanMoment;
import com.aresstack.aitrader.application.events.ItemBrief;
import com.aresstack.aitrader.application.events.OwnValue;
import com.aresstack.aitrader.application.today.DayPhase;
import com.aresstack.aitrader.application.today.TodayCard;
import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayLine.Trend;
import com.aresstack.aitrader.application.today.TodayMoment;
import com.aresstack.aitrader.application.today.TodayTarget;
import com.aresstack.aitrader.application.today.TodayText;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.events.EventSubject;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/**
 * The dates of the day by their time: reports of the user's own companies and of the large American ones, central
 * banks, economic figures, expiry days, dividends. In the evening the next trading day joins in, at the weekend the
 * card shows the week that comes. What a quiet day leaves free is filled with what comes next.
 *
 * <p>What a date is called, when it happens here and how much it counts is said by the event calendar
 * ({@link CalendarReader}); this card chooses the few that fit on the page.
 */
public final class EventsCard implements TodayCard {
    public static final String KEY = "events";
    private static final int MOST = 5;
    private static final String QUIET = "Heute steht nichts Wichtiges an.";
    /** So many days ahead the card looks for what comes next. */
    private static final int AHEAD = 7;
    /** What the calendar's own scores are raised by: a holding comes before the central banks, a watched value beside them, one of the practice account between the two. */
    private static final double HELD = 100, WATCHED = 8, PRACTISED = 6;
    /** The least a report of a watched company counts, however small it is: it is not pushed out by those of large ones nobody here watches. */
    private static final double REPORT = 118;
    /** A day without trading changes every plan for it. */
    private static final double CLOSED = 130, SHORT = 105;
    /** The calendar reads its sources right after the start; whoever waits longer than this waits in vain. */
    private static final Duration PATIENCE = Duration.ofSeconds(90);

    /** What former reports did to the price of a company, as far as it is known. */
    public interface Reports {
        /** Never blocks; may begin to read about the company. Null while nothing is known. */
        EarningsRecord of(EventSubject company);

        static Reports none() {
            return company -> null;
        }
    }

    private final CalendarReader calendar;
    private final Predicate<LocalDate> known;
    private final Reports reports;
    private final OwnValues values;
    private final LongSupplier nanos;
    private long firstAsked;
    private boolean asked;

    /** @param known whether some source of the calendar has told about a day yet */
    public EventsCard(CalendarReader calendar, Predicate<LocalDate> known, Reports reports, OwnValues values, LongSupplier nanos) {
        this.calendar = Objects.requireNonNull(calendar, "calendar");
        this.known = Objects.requireNonNull(known, "known");
        this.reports = Objects.requireNonNull(reports, "reports");
        this.values = Objects.requireNonNull(values, "values");
        this.nanos = Objects.requireNonNull(nanos, "nanos");
    }

    @Override public String key() { return KEY; }
    @Override public String title() { return "Heute wichtig"; }
    @Override public String meaning() { return "Termine nach deutscher Zeit: Zahlen deiner Werte und großer US-Unternehmen, Notenbanken, Konjunktur, Verfallstage, Dividenden."; }
    @Override public TodayTarget target() { return TodayTarget.window(PanelKind.EVENT_CALENDAR); }
    /** Soon after the depot has become known its dates come forward. */
    @Override public Duration every(DayPhase phase) { return Duration.ofSeconds(phase == DayPhase.WEEKEND ? 20 : 5); }

    @Override public int rank(DayPhase phase) {
        return switch (phase) {
            case MORNING -> 10;
            case TRADING -> 30;
            case EVENING -> 20;
            case WEEKEND -> 20;
        };
    }

    /**
     * Something that happens, ready to be shown and weighed.
     *
     * @param time  what it is sorted by within its day
     * @param over  it has happened, so it steps back behind what is still to come
     */
    private record Date(LocalDate day, LocalTime time, boolean held, boolean over, double weight, TodayLine line) {
    }

    /** What matters most comes first: the depot, then what is still to come, then what is over. */
    private static final Comparator<Date> BY_WEIGHT = Comparator.comparing((Date date) -> !date.held()).thenComparing(Date::over)
            .thenComparing(Comparator.comparingDouble(Date::weight).reversed()).thenComparing(Date::day).thenComparing(Date::time);

    @Override public TodayContent load(TodayMoment moment) {
        LocalDate today = moment.today();
        LocalDate from = moment.weekend() ? today.plusDays(1) : today;
        LocalDate to = until(moment);
        OwnValues.Values own = values.values();
        boolean pending = own.pending() || reading(TodayMoment.nextTradingDay(from.minusDays(1)));
        List<TodayLine> lines = lines(dates(from, to, own, moment), MOST);
        if (moment.weekend()) {
            if (lines.isEmpty() && !pending) return TodayContent.nothing("Nichts Wichtiges im Kalender.").titled(title(moment, to));
            return lines.isEmpty() ? TodayContent.PENDING : TodayContent.of(lines).titled(title(moment, to)).pending(pending);
        }
        if (lines.isEmpty() && pending) return TodayContent.PENDING;
        int room = MOST - Math.max(1, lines.size());
        List<TodayLine> next = room == 0 ? List.of() : lines(dates(to.plusDays(1), to.plusDays(AHEAD), own, moment), room);
        if (lines.isEmpty() && next.isEmpty()) return TodayContent.nothing(QUIET).titled(title(moment, to));
        List<TodayLine> all = new ArrayList<>(lines.isEmpty() ? List.of(TodayLine.of("quiet", QUIET)) : lines);
        all.addAll(next);
        return TodayContent.of(all).titled(next.isEmpty() ? title(moment, to) : "Heute und die nächsten Tage").pending(pending);
    }

    /** Everything that matters between two days, both included, in no order. */
    private List<Date> dates(LocalDate from, LocalDate to, OwnValues.Values own, TodayMoment moment) {
        List<Date> dates = new ArrayList<>();
        for (CalendarItem item : calendar.between(from, to)) {
            if (CalendarSelection.IMPORTANT.shows(item)) dates.add(date(item, own.subjects(), moment));
        }
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            // What is different about today says the head of the page.
            if (day.isAfter(moment.today())) resting(day).ifPresent(dates::add);
        }
        for (OwnValues.Own value : own.own()) ending(value, from, to, moment).ifPresent(dates::add);
        return dates;
    }

    /** The weightiest of them, in the order in which they happen. */
    private static List<TodayLine> lines(List<Date> dates, int most) {
        return dates.stream().sorted(BY_WEIGHT).limit(most).sorted(Comparator.comparing(Date::day).thenComparing(Date::time)).map(Date::line).toList();
    }

    /** True while the calendar may still be reading what it says about the first day on the card. */
    private synchronized boolean reading(LocalDate day) {
        if (known.test(day)) return false;
        if (!asked) {
            asked = true;
            firstAsked = nanos.getAsLong();
            // At the very first start the calendar has weeks to read; what this page is about does not wait for them.
            calendar.readFirst(day, TodayMoment.nextTradingDay(day));
        }
        return nanos.getAsLong() - firstAsked < PATIENCE.toNanos();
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

    // ── What the calendar tells ────────────────────────────────

    private Date date(CalendarItem item, List<OwnValues.Own> own, TodayMoment moment) {
        EarningsRecord record = item.group() == CalendarItem.Group.REPORT ? reports.of(item.entry().subject()) : null;
        ItemBrief brief = ItemBrief.of(item, record);
        boolean over = over(item, moment);
        OwnValues.Own value = item.mine() ? own.stream().filter(known -> !Collections.disjoint(known.keys(), item.own().keys())).findFirst().orElse(null) : null;
        // The calendar goes by the depot that is chosen, which may be the practice account.
        boolean held = value != null ? value.held() : item.mine() && item.own().relation() != OwnValue.Relation.WATCHED;
        boolean practised = value != null && value.practised();
        // A date of an own value also names the security, for its menu.
        TodayTarget target = TodayTarget.in(PanelKind.EVENT_CALENDAR, item.key());
        TodayLine line = TodayLine.of(item.id(), item.title()).lead(lead(item.day(), item.moment().shortText(), moment)).note(note(item, brief)).past(over)
                .own(item.mine()).detail(detail(item, practised, record, moment)).to(value == null ? target : target.about(value.instrument(), value.listing()));
        if (brief.reaction().isPresent()) {
            double reaction = brief.reaction().getAsDouble();
            line = line.change(TodayText.percent(reaction), Trend.of(reaction));
        }
        return new Date(item.day(), order(item.moment()), held, over, weight(item, held, practised), line);
    }

    private static double weight(CalendarItem item, boolean held, boolean practised) {
        if (!item.mine()) return item.score();
        if (held) return item.score() + HELD;
        double watched = item.group() == CalendarItem.Group.REPORT ? Math.max(item.score() + WATCHED, REPORT) : item.score() + WATCHED;
        return practised ? watched + PRACTISED : watched;
    }

    /** On another day than today the weekday stands in front. */
    private static String lead(LocalDate day, String time, TodayMoment moment) {
        return ((day.equals(moment.today()) ? "" : TodayText.shortWeekday(day) + " ") + time).strip();
    }

    /** What is said for the whole day comes after everything with a time. */
    private static LocalTime order(GermanMoment moment) {
        if (moment.time() != null) return moment.time();
        if (moment.from() != null) return moment.from();
        return moment.until() != null && moment.until().isAfter(LocalTime.MIDNIGHT) ? moment.until().minusMinutes(1) : LocalTime.MAX;
    }

    private static boolean over(CalendarItem item, TodayMoment moment) {
        if (CalendarText.published(item) || item.day().isBefore(moment.today())) return true;
        if (item.day().isAfter(moment.today())) return false;
        LocalTime last = item.moment().exact() ? item.moment().time() : item.moment().until();
        return last != null && !moment.now().atZone(TodayMoment.ZONE).toLocalTime().isBefore(last);
    }

    private static String note(CalendarItem item, ItemBrief brief) {
        return switch (item.group()) {
            case REPORT -> brief.text().isEmpty() ? "Quartalszahlen" : "Quartalszahlen, " + brief.text();
            case EX_DIVIDEND -> {
                String amount = EventPhrases.dividend(item.entry().details());
                yield "Erster Tag ohne die Dividende" + (amount.isEmpty() ? "" : " von " + amount);
            }
            case EXPIRY -> "Optionen und Terminkontrakte laufen aus";
            default -> brief.text();
        };
    }

    private static String detail(CalendarItem item, boolean practised, EarningsRecord record, TodayMoment moment) {
        List<String> parts = new ArrayList<>();
        parts.add(CalendarText.when(item, moment.today()));
        if (item.mine()) {
            boolean behind = item.own().relation() == OwnValue.Relation.UNDERLYING;
            parts.add(!practised ? TodayText.capital(item.own().text()) : behind ? TodayText.capital(item.own().text()) + " im Übungskonto" : "Im Übungskonto");
        }
        switch (item.group()) {
            case REPORT -> {
                String expected = EventPhrases.expectation(CalendarText.earnings(item));
                if (!expected.isEmpty()) parts.add("Erwartet: " + expected);
                if (record != null) parts.add(record.sentence());
            }
            case EX_DIVIDEND -> parts.add("Wer die Aktie ab heute kauft, bekommt diese Dividende nicht mehr. Der Kurs fällt meist um etwa diesen Betrag.");
            default -> {
                String meaning = CalendarText.meaning(item);
                parts.add(!meaning.isEmpty() ? meaning : item.topic() == null ? "" : item.topic().why());
                List<String> names = CalendarText.rows(item).stream().map(CalendarText.Row::name).distinct().toList();
                if (names.size() > 1) parts.add("Enthält: " + String.join(", ", names));
            }
        }
        parts.add(CalendarText.certainty(item));
        parts.removeIf(String::isBlank);
        return String.join("\n", parts);
    }

    // ── What follows without the calendar ──────────────────────

    /** A weekday on which an exchange stays closed or closes early. */
    private static Optional<Date> resting(LocalDate day) {
        ExchangeDay exchanges = ExchangeDay.of(day, TodayMoment.newYork(), TodayMoment.xetra());
        if (exchanges.text().isEmpty()) return Optional.empty();
        boolean closed = !TodayMoment.newYork().tradingDay(day) || !TodayMoment.xetra().tradingDay(day);
        return Optional.of(new Date(day, LocalTime.MIN, false, false, closed ? CLOSED : SHORT, TodayLine.of("exchanges-" + day, exchanges.text())
                .lead(TodayText.shortWeekday(day)).note(exchanges.reason()).to(TodayTarget.window(PanelKind.EVENT_CALENDAR))));
    }

    /** The last day of a product the user holds or watches. */
    private static Optional<Date> ending(OwnValues.Own value, LocalDate from, LocalDate to, TodayMoment moment) {
        LocalDate day = value.behind() == null ? null : value.behind().expiry();
        if (day == null || day.isBefore(from) || day.isAfter(to)) return Optional.empty();
        return Optional.of(new Date(day, LocalTime.MAX, value.held(), false, value.held() ? CLOSED + HELD : SHORT, TodayLine.of("ends-" + value.instrument().id(), TodayText.name(value.instrument().name()))
                .lead(lead(day, "", moment)).note("Letzter Tag, danach verfällt der Schein").own(true)
                .detail("Laufzeitende " + TodayText.day(day) + ". Der letzte Handelstag kann einen Tag früher sein.").to(TodayTarget.chart(value.instrument(), value.listing()))));
    }
}
