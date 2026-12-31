package com.aresstack.aitrader.application.tools.data;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarReader;
import com.aresstack.aitrader.application.events.CalendarScope;
import com.aresstack.aitrader.application.events.CalendarSelection;
import com.aresstack.aitrader.application.events.CalendarText;
import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolArguments;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketScope;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * What lies ahead, for an advisor without the calendar window: reports, central banks, economic data, dividends and
 * expiry days in German time, and what one security has to expect. It says what the window says.
 */
public final class CalendarTools {
    private static final int MOST = 40;
    /** So few dates come with what they mean. */
    private static final int EXPLAINED = 4;
    /** Days of the whole calendar; of one security there are few dates in a year. */
    private static final int LONGEST = 100;
    private static final int LONGEST_FOR_ONE = 400;
    private static final int WEEK = 7;
    private static final int QUARTER = 92;

    private final NamedSecurities securities;
    private final Supplier<Optional<CalendarReader>> calendar;
    private final Supplier<UpcomingEvents> ahead;
    private final Clock clock;
    private final ZoneId zone;

    public CalendarTools(NamedSecurities securities, Supplier<Optional<CalendarReader>> calendar, Supplier<UpcomingEvents> ahead, Clock clock, ZoneId zone) {
        this.securities = securities;
        this.calendar = calendar;
        this.ahead = ahead;
        this.clock = clock;
        this.zone = zone;
    }

    public void register(DeskToolbox toolbox) {
        toolbox.topic(ToolTopic.of("calendar", "what is due: quarterly reports, central banks, economic data, dividends, last days of warrants", ""));
        toolbox.register(new DeskTool("calendar_events",
                "Dates: quarterly reports, central banks, economic data with expectation and result, dividends, splits, expiry days, closed exchanges, and what concerns "
                        + "the user's own securities. German time. With place or industry: only the dates from there, e.g. which chip makers report in January. "
                        + "With a security: what lies ahead for it, for a warrant its last day and the reports of the company behind it. Works without any window.",
                List.of(new DeskTool.Parameter("from", "First day. " + ToolArguments.DAY + " Today when left out.", DeskTool.Kind.TEXT, false),
                        new DeskTool.Parameter("to", "Last day. Left out: the first day alone, or a week when that is left out too.", DeskTool.Kind.TEXT, false),
                        new DeskTool.Parameter("show", "important (default), mine (the user's own securities), reports (default with an industry), economy (central banks and "
                                + "economic data), dividends, company (general meetings, splits, new shares, listings), expiry or all.", DeskTool.Kind.TEXT, false),
                        new DeskTool.Parameter("place", "Only the dates of this country or part of the world: German name or ISO code, e.g. Deutschland, JP, Europa.",
                                DeskTool.Kind.TEXT, false),
                        new DeskTool.Parameter("industry", "Only companies of this industry or sector, in German, e.g. Halbleiter, Autos, Banken, Technologie.",
                                DeskTool.Kind.TEXT, false),
                        new DeskTool.Parameter("security", "Only the dates of this one: name, WKN, ISIN or US symbol. Three months ahead when no days are given.",
                                DeskTool.Kind.TEXT, false)),
                arguments -> DeskToolResult.text(events(ToolArguments.of(arguments)))));
    }

    String events(ToolArguments given) {
        LocalDate today = LocalDate.now(clock.withZone(zone));
        Optional<LocalDate> first = given.day("from", today);
        LocalDate from = first.orElse(today);
        LocalDate to = given.dayFrom("to", today, from).orElseGet(() -> given.has("security") ? from.plusDays(QUARTER) : first.isPresent() ? from : from.plusDays(WEEK));
        if (to.isBefore(from)) return "Der letzte Tag liegt vor dem ersten.";
        int longest = given.has("security") ? LONGEST_FOR_ONE : LONGEST;
        if (ChronoUnit.DAYS.between(from, to) > longest) return "Mehr als " + longest + " Tage auf einmal gehen nicht. Frag in Abschnitten.";
        if (given.has("security")) return ahead(given.text("security"), from, to, today);
        Optional<CalendarReader> reader = calendar.get();
        if (reader.isEmpty()) return "Den Kalender gibt es hier nicht.";
        MarketScope asked = CalendarScope.named(given.text("place"), given.text("industry"));
        CalendarSelection selection = given.has("show") || asked.branch() == null ? selection(given.text("show")) : CalendarSelection.REPORTS;
        // A rate decision belongs to no industry: then all of them are told, and why.
        CalendarScope places = reader.get().scope();
        Map<MarketScope.Part, String> gaps = places.gaps(asked, selection);
        MarketScope scope = CalendarScope.without(asked, gaps);
        List<CalendarItem> known = places.narrow(reader.get().between(from, to), scope);
        List<CalendarItem> items = known.stream().filter(selection::shows).toList();
        String days = days(from, to, today), what = (selection.label() + " " + CalendarScope.from(scope)).strip();
        List<String> lines = new ArrayList<>(gaps.values());
        if (selection == CalendarSelection.MINE && !places.owns(scope, reader.get().own())) return "Keiner der eigenen Werte kommt " + CalendarScope.from(scope) + ".";
        if (items.isEmpty()) {
            lines.add(what + " " + days + ": dazu kennt der Kalender nichts." + (known.isEmpty() || selection == CalendarSelection.ALL ? ""
                    : " Mit show=all sind es " + (known.size() == 1 ? "ein Termin." : known.size() + " Termine.")));
            return String.join("\n", lines);
        }
        lines.add(what + " " + days + ":");
        for (CalendarItem item : items.subList(0, Math.min(MOST, items.size()))) {
            lines.add("- " + CalendarText.line(item, today));
            if (items.size() <= EXPLAINED) lines.addAll(explained(item));
        }
        if (items.size() > MOST) lines.add("Dazu " + (items.size() - MOST) + " weitere. Frag nach weniger Tagen oder nach einer Art.");
        Set<String> sources = new LinkedHashSet<>();
        items.forEach(item -> sources.addAll(List.of(CalendarText.sources(item).split(", "))));
        sources.remove("");
        if (!sources.isEmpty()) lines.add("Quellen: " + String.join(", ", sources));
        return String.join("\n", lines);
    }

    /** The figures of a release and what they mean, for somebody who asks about this one date. */
    private static List<String> explained(CalendarItem item) {
        List<String> lines = new ArrayList<>();
        List<CalendarText.Row> rows = CalendarText.rows(item);
        if (rows.size() > 1) {
            for (CalendarText.Row row : rows) {
                List<String> figures = new ArrayList<>();
                if (!row.previous().isEmpty()) figures.add("zuletzt " + row.previous());
                if (!row.consensus().isEmpty()) figures.add("erwartet " + row.consensus());
                if (!row.actual().isEmpty()) figures.add("jetzt " + row.actual());
                if (!figures.isEmpty()) lines.add("  " + row.name() + ": " + String.join(", ", figures));
            }
        }
        String story = CalendarText.story(item);
        if (!story.isEmpty()) lines.add("  " + story);
        if (item.topic() != null && (story.isEmpty() || item.group() != CalendarItem.Group.POLITICS)) lines.add("  " + (item.topic().what() + " " + item.topic().why()).strip());
        String meaning = CalendarText.meaning(item);
        if (!meaning.isEmpty()) lines.add("  Ergebnis: " + meaning);
        return lines;
    }

    private String ahead(String words, LocalDate from, LocalDate to, LocalDate today) {
        NamedSecurities.Found found = securities.find(words);
        if (!found.known()) return found.problem();
        Instrument instrument = found.instrument();
        UpcomingEvents events = ahead.get();
        // The former reports of a company tell when the next one is due, as long as no source names its day.
        if (events.reports(instrument) && events.nextReport(instrument).isEmpty()) events.readHistory(instrument);
        List<String> lines = new ArrayList<>();
        lines.add(securities.title(instrument) + " " + days(from, to, today) + ":");
        List<UpcomingEvent> dates = events.between(instrument, from, to);
        dates.forEach(event -> lines.add("- " + event.sentence()));
        if (dates.isEmpty()) lines.add("Kein Termin bekannt.");
        if (dates.stream().noneMatch(event -> event.type() == UpcomingEvent.Type.REPORT)) {
            Optional<UpcomingEvent> next = events.nextReport(instrument).filter(report -> report.day().isAfter(to));
            if (next.isPresent()) lines.add("Danach: " + next.get().sentence());
            // Nothing found is no all-clear when nobody has looked.
            else if (!events.reportsKnown(instrument, to)) lines.add("Ob in dieser Zeit Quartalszahlen kommen, weiß der Kalender nicht. Das ist keine Entwarnung.");
        }
        return String.join("\n", lines);
    }

    private static CalendarSelection selection(String word) {
        return switch (word.toLowerCase(Locale.ROOT)) {
            case "", "important", "wichtiges" -> CalendarSelection.IMPORTANT;
            case "mine", "own" -> CalendarSelection.MINE;
            case "all", "alles" -> CalendarSelection.ALL;
            default -> {
                for (CalendarSelection selection : CalendarSelection.values()) {
                    if (selection.name().equalsIgnoreCase(word) || selection.label().equalsIgnoreCase(word)) yield selection;
                }
                throw new IllegalArgumentException("„" + word + "“ gibt es bei show nicht. Möglich sind important, mine, reports, economy, dividends, company, expiry und all.");
            }
        };
    }

    private static String days(LocalDate from, LocalDate to, LocalDate today) {
        if (from.equals(to)) return from.equals(today) ? "heute" : "am " + BriefingText.day(from, today);
        return "vom " + BriefingText.day(from, today) + " bis " + BriefingText.day(to, today);
    }
}
