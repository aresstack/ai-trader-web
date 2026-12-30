package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldEvents;
import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyPlace;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** What is due next: the few figures everybody waits for, and every date of the user's own securities. */
final class DatePart {
    private static final BigDecimal GIANT = new BigDecimal("200000000000");
    private static final BigDecimal LARGE = new BigDecimal("50000000000");
    private static final int READ = 4;
    private static final int READ_WEEK = 5;

    /**
     * A date chosen for the report.
     *
     * @param own    the user's security it is about; null for none
     * @param name   the economic figure it is about; null for another date
     * @param weight how much it matters, 10 for what everybody waits for
     */
    record Due(CalendarEntry entry, DailyInputs.Value own, EconomicNames.Name name, String country, LocalDate day, LocalTime time, int weight) {
        /** Dates without a time come after those with one on the same day, unless they lie before the opening. */
        private LocalTime order() {
            if (time != null) return time;
            return switch (entry.timing().phase()) {
                case BEFORE_OPEN -> LocalTime.of(9, 0);
                case DURING_SESSION -> LocalTime.of(16, 0);
                case AFTER_CLOSE -> LocalTime.of(22, 0);
                default -> LocalTime.of(12, 0);
            };
        }
    }

    private final DailyInputs in;
    private final HeadlinePlaces places;
    private final Map<String, List<String>> names;
    private final PartDraft draft = new PartDraft(DailySection.DATES);

    private DatePart(DailyInputs in, HeadlinePlaces places) {
        this.in = in;
        this.places = places;
        names = ValuePart.names(in);
    }

    static PartDraft of(DailyInputs in, HeadlinePlaces places) {
        return new DatePart(in, places).draft();
    }

    /** The first and the last day a report looks ahead to. */
    static LocalDate[] span(DailyKind kind, LocalDate today) {
        return switch (kind) {
            case MORNING, BEFORE_NEW_YORK -> new LocalDate[] {today, today};
            case EVENING -> new LocalDate[] {MarketHours.next(today), MarketHours.next(today)};
            case WEEK -> {
                LocalDate monday = today.with(java.time.temporal.TemporalAdjusters.next(DayOfWeek.MONDAY));
                yield new LocalDate[] {monday, monday.plusDays(6)};
            }
        };
    }

    /** The dates of the span that are worth a word, the heaviest first. Used by the outlook too. */
    static List<Due> due(DailyInputs in, HeadlinePlaces places) {
        LocalDate[] span = span(in.kind(), in.today());
        List<Due> due = new ArrayList<>();
        for (CalendarEntry entry : in.dates()) {
            if (!entry.timing().dated()) continue;
            Optional<ZonedDateTime> exact = entry.timing().exactIn(in.zone());
            LocalDate day = exact.map(ZonedDateTime::toLocalDate).orElse(entry.timing().date());
            if (day.isBefore(span[0]) || day.isAfter(span[1]) || Published.known(entry)) continue;
            LocalTime time = exact.map(ZonedDateTime::toLocalTime).orElse(null);
            if (time != null && day.equals(in.today()) && exact.get().toInstant().isBefore(in.now())) continue;
            // What was due before the opening is over once the market trades.
            if (time == null && day.equals(in.today()) && over(entry, in)) continue;
            weigh(in, entry, day, time, places).ifPresent(due::add);
        }
        due.sort(Comparator.comparingInt(Due::weight).reversed().thenComparing(Due::day).thenComparing(Due::order));
        return due;
    }

    private static boolean over(CalendarEntry entry, DailyInputs in) {
        return entry.timing().window().map(window -> !window.latest().isAfter(in.now())).orElse(false);
    }

    /** How much a date matters to this reader; empty when it is not worth a word. */
    static Optional<Due> weigh(DailyInputs in, CalendarEntry entry, LocalDate day, LocalTime time, HeadlinePlaces places) {
        EventSubject subject = entry.subject();
        DailyInputs.Value own = own(in, subject);
        if (entry.kind().titled()) {
            Set<String> codes = WorldEvents.countries(entry, places);
            String country = codes.contains("US") ? "US" : codes.contains("DE") ? "DE" : codes.stream().findFirst().orElse(subject.country().equalsIgnoreCase("EU") ? "EU" : "");
            String title = entry.details() instanceof EventDetails.Economic economic ? economic.title() : "";
            boolean near = country.equals("US") || country.equals("DE") || country.isEmpty() || country.equals("EU");
            if (entry.kind() == EventKind.ECONOMIC_RELEASE) {
                return EconomicNames.of(title, country).filter(name -> near || name.weight() >= 9)
                        .map(name -> new Due(entry, null, name, country, day, time, country.equals("US") ? name.weight() : Math.max(1, name.weight() - 2)));
            }
            if (title.isBlank()) return Optional.empty();
            int weight = switch (entry.kind()) {
                case CENTRAL_BANK -> near ? 10 : 5;
                case POLITICS -> 7;
                default -> 6;
            };
            return Optional.of(new Due(entry, null, null, country, day, time, weight));
        }
        if (own != null) {
            int weight = switch (entry.kind()) {
                case EARNINGS_RELEASE -> 11;
                case EX_DIVIDEND -> 7;
                case GENERAL_MEETING -> 4;
                default -> 0;
            };
            return weight == 0 ? Optional.empty() : Optional.of(new Due(entry, own, null, "", day, time, weight));
        }
        if (entry.kind() != EventKind.EARNINGS_RELEASE || subject.marketCap() == null) return Optional.empty();
        int weight = subject.marketCap().compareTo(GIANT) >= 0 ? 6 : subject.marketCap().compareTo(LARGE) >= 0 ? 4 : 0;
        return weight == 0 ? Optional.empty() : Optional.of(new Due(entry, null, null, "", day, time, weight));
    }

    /** What has come out since the morning; before New York opens nothing matters more. */
    private void published() {
        if (in.kind() != DailyKind.BEFORE_NEW_YORK) return;
        for (DailyFact fact : Published.facts(in, places, names, DailySection.DATES, Set.of())) {
            DailyFact added = draft.fact(fact);
            if (draft.lines().size() < 3) draft.line(added.statement(), List.of(added));
        }
    }

    /** The user's security a date is about, also when they hold only a warrant on it. */
    private static DailyInputs.Value own(DailyInputs in, EventSubject subject) {
        if (!subject.company()) return null;
        for (DailyInputs.Value value : in.values()) {
            DailyInputs.Value company = value.derivative() ? value.underlying() : value;
            if (company == null) continue;
            if (!company.isin().isEmpty() && company.isin().equalsIgnoreCase(subject.isin())) return company;
            if (!company.symbol().isEmpty() && company.symbol().equalsIgnoreCase(subject.symbol())
                    && (subject.isin().isEmpty() || company.isin().isEmpty())) return company;
        }
        return null;
    }

    private PartDraft draft() {
        List<Due> due = due(in, places);
        int weight = hours(100);
        published();
        List<Due> companies = due.stream().filter(each -> each.own() == null && each.entry().kind() == EventKind.EARNINGS_RELEASE).toList();
        List<Due> single = due.stream().filter(each -> !companies.contains(each)).toList();
        int read = (in.kind() == DailyKind.WEEK ? READ_WEEK : READ) - Math.min(2, draft.lines().size());
        List<Map.Entry<Due, DailyFact>> said = new ArrayList<>();
        Set<String> once = new LinkedHashSet<>();
        for (Due each : single) {
            String statement = statement(each);
            if (!once.add(statement)) continue;
            DailyFact fact = draft.fact(DailyFact.of(DailySection.DATES, subject(each, names), statement, weight--).named(called(each, names)).on(each.day(), each.time())
                    .from(each.entry().source().name(), each.entry().source().observedAt(), "").shownIn(DailyPlace.of(DailyPlace.Window.CALENDAR)));
            if (said.size() < read && each.weight() >= (in.kind() == DailyKind.WEEK ? 6 : 4)) said.add(Map.entry(each, fact));
        }
        said.sort(Comparator.comparing((Map.Entry<Due, DailyFact> each) -> each.getKey().day()).thenComparing(each -> each.getKey().order()));
        for (Map.Entry<Due, DailyFact> each : said) draft.line(each.getValue().statement(), List.of(each.getValue()));
        others(companies, weight);
        ends(weight - 10);
        if (draft.lines().isEmpty()) {
            String when = switch (in.kind()) {
                case MORNING, BEFORE_NEW_YORK -> "Heute";
                case EVENING -> DailyText.upper(DailyText.coming(span(in.kind(), in.today())[0], in.today()));
                case WEEK -> "Nächste Woche";
            };
            draft.say(DailyFact.of(DailySection.DATES, when + " steht kein Termin im Kalender, der die Märkte bewegen dürfte.", 1)
                    .from("Terminkalender", in.now(), "").shownIn(DailyPlace.of(DailyPlace.Window.CALENDAR)));
        }
        return draft;
    }

    /** Whether the exchanges are open at all, and when; nothing else about a day matters more. */
    private int hours(int weight) {
        LocalDate[] span = span(in.kind(), in.today());
        for (MarketHours.Note note : MarketHours.notes(span[0], span[1], in.today(), in.zone())) {
            draft.say(DailyFact.of(DailySection.DATES, note.subject(), note.statement(), weight--).named(note.names()).on(note.day(), null).from("Börsenkalender", in.now(), ""));
        }
        return weight;
    }

    static String subject(Due due, Map<String, List<String>> names) {
        if (due.own() != null) return ValuePart.spoken(names, due.own());
        if (due.name() != null) return due.name().name();
        if (due.entry().details() instanceof EventDetails.Economic economic) return economic.title();
        EventSubject company = due.entry().subject();
        return company.name().isEmpty() ? company.symbol() : DailyNames.brief(company.name());
    }

    static List<String> called(Due due, Map<String, List<String>> names) {
        if (due.own() != null) return names.getOrDefault(due.own().key(), List.of(due.own().name()));
        if (due.name() != null) return words(due.name().name());
        return due.entry().subject().company() ? DailyNames.of(due.entry().subject().name()) : List.of();
    }

    /** A figure is also meant by its last word without the country: "Verbraucherpreise" for "US-Verbraucherpreise". */
    static List<String> words(String name) {
        List<String> words = new ArrayList<>(List.of(name));
        if (name.startsWith("US-")) words.add(name.substring(3));
        return words;
    }

    private String statement(Due due) {
        CalendarEntry entry = due.entry();
        String when = when(due);
        if (due.name() != null) {
            String text = when + " " + due.name().comes() + " " + due.name().withArticle();
            if (entry.details() instanceof EventDetails.Economic economic) {
                String before = EconomicNames.value(economic.previous());
                String expected = EconomicNames.value(economic.consensus());
                if (!expected.isEmpty()) return text + ", erwartet werden " + expected + (before.isEmpty() ? "." : " nach " + before + " beim letzten Mal.");
                if (!before.isEmpty()) return text + ", zuletzt waren es " + before + ".";
            }
            return text + ".";
        }
        if (due.own() != null) {
            String name = ValuePart.spoken(names, due.own());
            return switch (entry.kind()) {
                case EARNINGS_RELEASE -> when + " legt " + name + (entry.status() == EventStatus.ESTIMATED ? " voraussichtlich" : "")
                        + " Quartalszahlen vor" + (entry.details() instanceof EventDetails.Earnings earnings && earnings.epsEstimate() != null
                        ? ", erwartet werden " + DailyText.price(earnings.epsEstimate(), earnings.currency()) + " Gewinn je Aktie." : ".");
                case EX_DIVIDEND -> name + " wird " + DailyText.coming(due.day(), in.today()) + " ohne Dividende gehandelt"
                        + (entry.details() instanceof EventDetails.Dividend dividend && dividend.amount() != null
                        ? ", der Kurs fällt dabei rechnerisch um " + DailyText.price(dividend.amount(), dividend.currency()) + "." : ".");
                default -> when + " hält " + name + " die Hauptversammlung ab.";
            };
        }
        return when + " steht an: " + subject(due, names) + ".";
    }

    /** "Um 14:30 Uhr", "Morgen vor Handelsbeginn", "Am Mittwoch nach Börsenschluss in New York". */
    private String when(Due due) {
        String day = due.day().equals(in.today()) ? "" : DailyText.coming(due.day(), in.today());
        boolean us = MarketSession.NEW_YORK.equals(due.entry().timing().marketZone());
        String hour = due.time() != null ? "um " + DailyText.time(due.time()) : switch (due.entry().timing().phase()) {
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
        List<Due> shown = companies.stream().sorted(Comparator.comparing((Due due) -> due.entry().subject().marketCap()).reversed()).limit(3).toList();
        List<String> called = new ArrayList<>();
        List<String> spoken = new ArrayList<>();
        for (Due due : shown) {
            String name = due.entry().subject().name().isEmpty() ? due.entry().subject().symbol() : DailyNames.brief(due.entry().subject().name());
            spoken.add(name);
            called.addAll(DailyNames.of(due.entry().subject().name()));
        }
        MarketPhase phase = shown.stream().map(due -> due.entry().timing().phase()).distinct().count() == 1 ? shown.getFirst().entry().timing().phase() : MarketPhase.UNKNOWN;
        LocalDate day = shown.getFirst().day();
        boolean sameDay = shown.stream().allMatch(due -> due.day().equals(day));
        String when = in.kind() == DailyKind.WEEK && !sameDay ? "in der nächsten Woche" : DailyText.coming(day, in.today())
                + (phase == MarketPhase.BEFORE_OPEN ? " vor Handelsbeginn in New York" : phase == MarketPhase.AFTER_CLOSE ? " nach Börsenschluss in New York" : "");
        String present = spoken.size() == 1 ? " legt " : " legen ";
        String statement = draft.lines().isEmpty() ? DailyText.upper(when) + present + DailyText.list(spoken) + " Quartalszahlen vor."
                : "Außerdem" + present + DailyText.list(spoken) + " " + when + " Quartalszahlen vor.";
        DailyFact fact = draft.fact(DailyFact.of(DailySection.DATES, DailyText.list(spoken), statement, weight).named(called)
                .on(sameDay ? day : null, null).from(shown.getFirst().entry().source().name(), shown.getFirst().entry().source().observedAt(), "")
                .shownIn(DailyPlace.of(DailyPlace.Window.CALENDAR)));
        if (draft.lines().size() < (in.kind() == DailyKind.WEEK ? READ_WEEK : READ)) draft.line(statement, List.of(fact));
    }

    /** Warrants that end inside the span: nothing the user holds may run out unnoticed. */
    private void ends(int weight) {
        LocalDate[] span = span(in.kind(), in.today());
        for (DailyInputs.Value value : in.values()) {
            LocalDate end = value.product() == null ? null : value.product().end();
            if (end == null || !value.held() || end.isBefore(span[0]) || end.isAfter(span[1])) continue;
            String kind = value.product().terms().type().label();
            String on = value.underlying() == null ? DailyNames.brief(value.name()) : ValuePart.spoken(names, value.underlying());
            draft.say(DailyFact.of(DailySection.DATES, kind + " auf " + on, DailyText.upper(DailyText.coming(end, in.today())) + " endet dein " + kind + " auf " + on + ".", weight)
                    .named(List.of(value.name())).on(end, null).from(value.source(), value.at(), "").shownIn(new DailyPlace(DailyPlace.Window.WARRANT, value.isin().isEmpty() ? value.name() : value.isin())));
        }
    }
}
