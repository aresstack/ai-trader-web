package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarText;
import com.aresstack.aitrader.application.events.CapitalStep;
import com.aresstack.aitrader.application.events.EconomicFigures;
import com.aresstack.aitrader.application.events.GermanMoment;
import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyPlace;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** What is due next: the few figures everybody waits for, and every date of the user's own securities. */
final class DatePart {
    /** The calendar's score of a company worth two hundred billion dollars. */
    private static final double GIANT = 113;
    private static final int READ = 4;
    private static final int READ_WEEK = 5;
    /** From here on a date can move the whole market or an own security. */
    private static final int HEAVY = 7;
    /** What else the great figures are called, by topic of the calendar; an advisor may use any of these words. */
    private static final Map<String, List<String>> ALSO = Map.of("inflation", List.of("Inflationsrate", "Verbraucherpreise", "Teuerung"),
            "arbeitsmarktbericht", List.of("Arbeitsmarktdaten", "Arbeitsmarktzahlen", "Arbeitsmarkt"), "zinsentscheid", List.of("Zinsentscheid", "Zinsentscheidung", "Leitzins", "Notenbank"),
            "einzelhandel", List.of("Einzelhandelsumsätze", "Einzelhandel"), "wachstum", List.of("Wachstum", "Bruttoinlandsprodukt"), "ifo", List.of("ifo", "Geschäftsklima"),
            "zew", List.of("ZEW"), "pce", List.of("PCE"), "arbeitslosenantraege", List.of("Erstanträge", "Arbeitslosenhilfe"), "verbraucherstimmung", List.of("Verbrauchervertrauen"));
    /** Names of great figures that mean nothing else: one that stands in no statement is a date somebody made up. */
    static final List<String> FIGURES = List.of("ifo", "Ifo", "Geschäftsklima", "ZEW", "PCE", "ISM", "ADP", "OPEC", "Arbeitsmarktbericht", "Arbeitsmarktdaten", "Arbeitsmarktzahlen", "Zinsentscheid", "Zinsentscheidung",
            "Einkaufsmanagerindex", "Erzeugerpreise", "Verbraucherpreise", "Einzelhandelsumsatz", "Einzelhandelsumsätze", "Bruttoinlandsprodukt", "Erstanträge", "Industrieaufträge", "Industrieproduktion",
            "Verbraucherstimmung", "Verbrauchervertrauen");

    /**
     * A date chosen for the report.
     *
     * @param own    the user's security it is about; null for none
     * @param weight how much it matters, 10 for what everybody waits for
     */
    record Due(DailyInputs.Appointment appointment, DailyInputs.Value own, int weight) {
        CalendarItem item() {
            return appointment.item();
        }

        LocalDate day() {
            return item().day();
        }

        /** Its documented time; null when only the day or a part of it is known. */
        LocalTime time() {
            return item().moment().time();
        }

        boolean report() {
            return item().group() == CalendarItem.Group.REPORT;
        }

        private LocalTime order() {
            GermanMoment moment = item().moment();
            return moment.exact() ? moment.time() : moment.from() != null ? moment.from() : moment.until() != null ? LocalTime.of(9, 0) : LocalTime.NOON;
        }
    }

    private final DailyInputs in;
    private final Map<String, List<String>> names;
    private final PartDraft draft = new PartDraft(DailySection.DATES);

    private DatePart(DailyInputs in) {
        this.in = in;
        names = ValuePart.names(in);
    }

    static PartDraft of(DailyInputs in) {
        return new DatePart(in).draft();
    }

    /** The day of trading a report looks ahead to, for a week its Monday. */
    static LocalDate ahead(DailyKind kind, LocalDate today) {
        return switch (kind) {
            case MORNING, BEFORE_NEW_YORK -> MarketHours.trades(today) ? today : MarketHours.next(today);
            case EVENING -> MarketHours.next(today);
            case WEEK -> today.with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        };
    }

    /**
     * The first and the last day whose dates a report names. What lies between two days of trading belongs to the second one:
     * an election on a Sunday moves its opening, and so do figures that come out on a holiday.
     */
    static LocalDate[] span(DailyKind kind, LocalDate today) {
        LocalDate ahead = ahead(kind, today);
        return switch (kind) {
            case MORNING, BEFORE_NEW_YORK -> new LocalDate[] {today, ahead};
            case EVENING -> new LocalDate[] {today.plusDays(1), ahead};
            case WEEK -> new LocalDate[] {today.plusDays(1), ahead.plusDays(6)};
        };
    }

    /** The dates of the span that are worth a word, the heaviest first. Used by the outlook too. */
    static List<Due> due(DailyInputs in) {
        LocalDate[] span = span(in.kind(), in.today());
        List<Due> due = new ArrayList<>();
        for (DailyInputs.Appointment appointment : in.dates()) {
            CalendarItem item = appointment.item();
            if (item.day().isBefore(span[0]) || item.day().isAfter(span[1]) || CalendarText.published(item) || over(in, item)) continue;
            Due each = weigh(in, appointment);
            if (each.weight() > 0) due.add(each);
        }
        due.sort(Comparator.comparingInt(Due::weight).reversed().thenComparing(Comparator.comparingDouble((Due each) -> each.item().score()).reversed())
                .thenComparing(Due::day).thenComparing(Due::order));
        return due;
    }

    /** What was due before the opening is over once the market trades. */
    static boolean over(DailyInputs in, CalendarItem item) {
        GermanMoment moment = item.moment();
        LocalTime latest = latest(item);
        return moment.day().isBefore(in.today()) || latest != null && !moment.day().atTime(latest).atZone(GermanMoment.ZONE).toInstant().isAfter(in.now());
    }

    /** By when a date has come: its time, or the end of the part of the day it is due in; null when that is open. */
    static LocalTime latest(CalendarItem item) {
        return item.moment().exact() ? item.moment().time() : item.moment().until();
    }

    /** How much a date matters to this reader; 0 when it is not worth a word. */
    static Due weigh(DailyInputs in, DailyInputs.Appointment appointment) {
        CalendarItem item = appointment.item();
        DailyInputs.Value own = item.group().company() ? own(in, item) : null;
        boolean small = item.size() == CalendarItem.Size.SMALL;
        boolean large = item.size() == CalendarItem.Size.LARGE;
        return new Due(appointment, own, switch (item.group()) {
            // On which day a company reports that nobody follows here is only worth a word once the company has announced it.
            case REPORT -> own != null ? 11 : !large || item.estimated() ? 0 : item.score() >= GIANT ? 6 : 4;
            case EX_DIVIDEND, SPLIT, CAPITAL -> own != null ? HEAVY : 0;
            case MEETING, LISTING -> own != null ? 4 : 0;
            case CENTRAL_BANK, ECONOMY -> large ? 10 : small ? 0 : 6;
            case POLITICS -> small ? 0 : HEAVY;
            case EXPIRY -> 6;
            // Holidays come from the exchanges' own calendar, the end of a held warrant from the depot; a payment moves no price.
            case DIVIDEND_PAYMENT, HOLIDAY, PRODUCT_END -> 0;
        });
    }

    /** What has come out since the morning; before New York opens nothing matters more. */
    private void published() {
        if (in.kind() != DailyKind.BEFORE_NEW_YORK) return;
        for (DailyFact fact : Published.facts(in, names, DailySection.DATES, Set.of())) {
            DailyFact added = draft.fact(fact);
            if (draft.lines().size() < 3) draft.line(added.statement(), List.of(added), Published.rank(added));
        }
    }

    /** The user's security a date is about, also when they hold only a warrant on it. */
    private static DailyInputs.Value own(DailyInputs in, CalendarItem item) {
        Set<String> keys = item.mine() ? item.own().keys() : Set.of();
        for (DailyInputs.Value value : in.values()) {
            DailyInputs.Value company = value.derivative() ? value.underlying() : value;
            if (company == null) continue;
            // The calendar knows more identifiers of what the user follows than the securities carry themselves.
            if (keys.contains(company.isin().toUpperCase(Locale.ROOT)) || keys.contains(company.symbol().toUpperCase(Locale.ROOT))) return company;
            for (EventSubject subject : item.entries().stream().map(entry -> entry.subject()).toList()) {
                if (!company.isin().isEmpty() && company.isin().equalsIgnoreCase(subject.isin())) return company;
                if (!company.symbol().isEmpty() && company.symbol().equalsIgnoreCase(subject.symbol()) && (subject.isin().isEmpty() || company.isin().isEmpty())) return company;
            }
        }
        return null;
    }

    private PartDraft draft() {
        List<Due> due = due(in);
        int weight = hours(100);
        published();
        List<Due> companies = due.stream().filter(each -> each.own() == null && each.report()).toList();
        List<Due> single = due.stream().filter(each -> !companies.contains(each)).toList();
        boolean week = in.kind() == DailyKind.WEEK;
        int read = (week ? READ_WEEK : READ) - Math.min(2, draft.lines().size());
        // A week has a dozen lesser figures; beside the great ones nobody wants to hear them.
        int least = week && single.stream().anyMatch(each -> each.weight() >= HEAVY) ? HEAVY : 1;
        List<Map.Entry<Due, DailyFact>> said = new ArrayList<>();
        Set<String> once = new LinkedHashSet<>();
        for (Due each : single) {
            String statement = statement(each);
            if (!once.add(statement)) continue;
            DailyFact fact = draft.fact(fact(each, DailySection.DATES, statement, weight--));
            if (said.size() < read && each.weight() >= least) said.add(Map.entry(each, fact));
        }
        said.sort(Comparator.comparing((Map.Entry<Due, DailyFact> each) -> each.getKey().day()).thenComparing(each -> each.getKey().order()));
        for (Map.Entry<Due, DailyFact> each : said) draft.line(each.getValue().statement(), List.of(each.getValue()), rank(each.getKey()));
        others(companies, weight);
        ends(weight - 10);
        if (draft.lines().isEmpty()) {
            String when = switch (in.kind()) {
                case MORNING, BEFORE_NEW_YORK, EVENING -> DailyText.upper(DailyText.coming(ahead(in.kind(), in.today()), in.today()));
                case WEEK -> "Nächste Woche";
            };
            draft.say(DailyFact.of(DailySection.DATES, when + " steht kein Termin im Kalender, der die Märkte bewegen dürfte.", 1)
                    .from("Terminkalender", in.now(), "").shownIn(DailyPlace.of(DailyPlace.Window.CALENDAR)), 5);
        }
        return draft;
    }

    private static int rank(Due due) {
        return due.weight() > HEAVY ? 9 : due.weight() == HEAVY ? 7 : 4;
    }

    /** A statement about a date with its source, the same in every part of the report. */
    private DailyFact fact(Due due, DailySection section, String statement, int weight) {
        return fact(due, names, section, statement, weight);
    }

    static DailyFact fact(Due due, Map<String, List<String>> names, DailySection section, String statement, int weight) {
        return DailyFact.of(section, subject(due, names), statement, weight).named(called(due, names)).on(due.day(), due.time())
                .from(CalendarText.sources(due.item()), due.item().entry().source().observedAt(), "").shownIn(DailyPlace.of(DailyPlace.Window.CALENDAR));
    }

    /** Whether the exchanges are open at all, and when; nothing else about a day matters more. */
    private int hours(int weight) {
        LocalDate[] span = span(in.kind(), in.today());
        for (MarketHours.Note note : MarketHours.notes(span[0], span[1], in.now().atZone(in.zone()))) {
            draft.say(DailyFact.of(DailySection.DATES, note.subject(), note.statement(), weight--).named(note.names()).on(note.day(), null).from("Börsenkalender", in.now(), ""), 9);
        }
        return weight;
    }

    static String subject(Due due, Map<String, List<String>> names) {
        return due.own() != null ? ValuePart.spoken(names, due.own()) : due.item().title();
    }

    static List<String> called(Due due, Map<String, List<String>> names) {
        if (due.own() != null) return names.getOrDefault(due.own().key(), List.of(due.own().name()));
        String title = due.item().title();
        if (due.item().group().company()) return DailyNames.of(title);
        List<String> called = new ArrayList<>(List.of(title));
        // A figure is also meant without its country: "Inflation" for "US-Inflation".
        if (title.startsWith("US-")) called.add(title.substring(3));
        if (due.item().topic() != null) called.addAll(ALSO.getOrDefault(due.item().topic().id(), List.of()));
        return called;
    }

    /** A figure of the calendar as a sentence says it. */
    static String value(EventDetails.Reading reading) {
        return DailyText.tied(EconomicFigures.value(reading));
    }

    private String statement(Due due) {
        CalendarItem item = due.item();
        String when = when(due);
        if (due.own() == null) {
            EventDetails.Economic figure = CalendarText.keyFigure(item);
            String text = when + ": " + item.title() + ".";
            // Whoever lists a meeting without its rate says what is special about it, e.g. what the last one brought.
            if (figure == null) return item.group() == CalendarItem.Group.CENTRAL_BANK ? (text + " " + CalendarText.story(item)).strip() : text;
            String before = figure.previous() == null ? "" : DailyText.ended("beim letzten Mal waren es " + value(figure.previous()));
            if (figure.consensus() == null) return before.isEmpty() ? text : text + " " + DailyText.upper(before);
            String expected = text + " Erwartet werden " + value(figure.consensus());
            return before.isEmpty() ? DailyText.ended(expected) : expected + ", " + before;
        }
        String name = ValuePart.spoken(names, due.own());
        return switch (item.group()) {
            case REPORT -> {
                EventDetails.Earnings earnings = CalendarText.earnings(item);
                yield when + " legt " + name + (item.estimated() ? " voraussichtlich" : "") + " Quartalszahlen vor" + (earnings == null || earnings.epsEstimate() == null ? "."
                        : ", erwartet werden " + DailyText.price(earnings.epsEstimate(), earnings.currency()) + " Gewinn je Aktie.");
            }
            case EX_DIVIDEND -> name + " wird " + DailyText.coming(due.day(), in.today()) + " ohne Dividende gehandelt"
                    + (item.entry().details() instanceof EventDetails.Dividend dividend && dividend.amount() != null
                    ? ", der Kurs fällt dabei rechnerisch um " + DailyText.price(dividend.amount(), dividend.currency()) + "." : ".");
            case SPLIT, CAPITAL -> when + " " + CapitalStep.of(item.entry()).announced(name) + ".";
            case LISTING -> when + " geht " + name + " an die Börse.";
            default -> when + " hält " + name + " die Hauptversammlung ab.";
        };
    }

    /** "Um 14:30 Uhr", "Morgen vor Handelsbeginn", "Am Mittwoch nach Börsenschluss in New York". */
    private String when(Due due) {
        String day = due.day().equals(in.today()) ? "" : DailyText.coming(due.day(), in.today());
        boolean us = MarketSession.NEW_YORK.equals(due.item().moment().timing().marketZone());
        String hour = due.time() != null ? "um " + DailyText.time(due.time()) : switch (due.item().moment().timing().phase()) {
            case BEFORE_OPEN -> "vor Handelsbeginn" + (us ? " in New York" : "");
            case AFTER_CLOSE -> "nach Börsenschluss" + (us ? " in New York" : "");
            case DURING_SESSION -> "während des Handels";
            default -> "";
        };
        String text = day.isEmpty() ? hour.isEmpty() ? "heute" : hour : hour.isEmpty() ? day : day + " " + hour;
        return DailyText.upper(text);
    }

    /** Large companies that report but are not on the user's lists, in one sentence. */
    private void others(List<Due> companies, int weight) {
        if (companies.isEmpty()) return;
        // Whoever hears "am Montag" takes it for all of them.
        List<Due> shown = companies.stream().filter(due -> in.kind() == DailyKind.WEEK || due.day().equals(companies.getFirst().day())).limit(3).toList();
        List<String> spoken = shown.stream().map(due -> due.item().title()).toList();
        List<MarketPhase> phases = shown.stream().map(due -> due.item().moment().timing().phase()).distinct().toList();
        MarketPhase phase = phases.size() == 1 ? phases.getFirst() : MarketPhase.UNKNOWN;
        LocalDate day = shown.getFirst().day();
        boolean sameDay = shown.stream().allMatch(due -> due.day().equals(day));
        String when = in.kind() == DailyKind.WEEK && !sameDay ? "in der nächsten Woche" : DailyText.coming(day, in.today())
                + (phase == MarketPhase.BEFORE_OPEN ? " vor Handelsbeginn in New York" : phase == MarketPhase.AFTER_CLOSE ? " nach Börsenschluss in New York" : "");
        String present = spoken.size() == 1 ? " legt " : " legen ";
        String statement = draft.lines().isEmpty() ? DailyText.upper(when) + present + DailyText.list(spoken) + " Quartalszahlen vor."
                : "Außerdem" + present + DailyText.list(spoken) + " " + when + " Quartalszahlen vor.";
        DailyFact fact = draft.fact(DailyFact.of(DailySection.DATES, DailyText.list(spoken), statement, weight).named(spoken.stream().flatMap(name -> DailyNames.of(name).stream()).toList())
                .on(sameDay ? day : null, null).from(CalendarText.sources(shown.getFirst().item()), shown.getFirst().item().entry().source().observedAt(), "")
                .shownIn(DailyPlace.of(DailyPlace.Window.CALENDAR)));
        if (draft.lines().size() < (in.kind() == DailyKind.WEEK ? READ_WEEK : READ)) draft.line(statement, List.of(fact), 3);
    }

    /** Warrants that end inside the span: nothing the user holds may run out unnoticed. */
    private void ends(int weight) {
        LocalDate[] span = span(in.kind(), in.today());
        for (DailyInputs.Value value : in.values()) {
            LocalDate end = value.end();
            if (end == null || !value.held() || end.isBefore(span[0]) || end.isAfter(span[1])) continue;
            String kind = ValuePart.kind(value.type());
            String on = value.underlying() == null ? DailyNames.brief(value.name()) : ValuePart.spoken(names, value.underlying());
            draft.say(DailyFact.of(DailySection.DATES, kind + " auf " + on, DailyText.upper(DailyText.coming(end, in.today())) + " endet dein " + kind + " auf " + on + ".", weight)
                    .named(List.of(value.name())).on(end, null).from(value.source(), value.at(), "").shownIn(new DailyPlace(DailyPlace.Window.WARRANT, value.isin().isEmpty() ? value.name() : value.isin())), 9);
        }
    }
}
