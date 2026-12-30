package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyPart;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import com.aresstack.aitrader.domain.briefing.daily.WatchOutcome;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/** The reports for the advisors: what was said when, and writing the next one. */
public final class DailyTools {
    private static final int PASSAGES = 24;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEEE, d. MMMM yyyy", Locale.GERMAN);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMAN);

    private DailyTools() {
    }

    public static void register(DeskToolbox toolbox, DailyReports reports, ZoneId zone) {
        toolbox.topic(ToolTopic.of("report", "the advisors' own daily reports: what was said on which day, whether it came true, and writing the next one",
                "Mit report_read liest du, was in euren Tagesberichten stand. Fragt der Nutzer, was ihr früher zu einem Wert oder Thema gesagt habt, "
                        + "suche dort danach, statt dich zu erinnern, und nenne den Tag des Berichts. report_create schreibt einen neuen Bericht aus den Daten, "
                        + "kostenlos; worded setzt du nur, wenn der Nutzer es ausdrücklich will.",
                "tagesbericht", "morgenbericht", "abendbericht", "wochenbericht", "vor new york", "der bericht", "den bericht", "euer bericht", "euren bericht", "berichte",
                "letzte woche", "hast du gesagt", "habt ihr gesagt", "eingetreten"));
        String kinds = Arrays.stream(DailyKind.values()).map(DailyKind::id).collect(Collectors.joining(", "));
        toolbox.register(new DeskTool("report_read",
                "The advisors' own daily reports from the archive: the latest one, the one of a day, or every sentence in which a word "
                        + "stands. Use it for questions such as what was said about a company, a country or a date last week, whether "
                        + "it came true, or what is in today's report. Say the day of the report with what you quote from it.",
                List.of(parameter("kind", "Which report, one of " + kinds + ". Leave out for any.", DeskTool.Kind.TEXT),
                        parameter("day", "Day of the report, YYYY-MM-DD.", DeskTool.Kind.TEXT),
                        parameter("text", "A word or name to look for, e.g. a company. The answer is every sentence with it.", DeskTool.Kind.TEXT),
                        parameter("from", "First day of the search, YYYY-MM-DD.", DeskTool.Kind.TEXT),
                        parameter("to", "Last day of the search, YYYY-MM-DD.", DeskTool.Kind.TEXT)),
                arguments -> DeskToolResult.text(read(reports, zone, arguments))));
        toolbox.register(new DeskTool("report_create",
                "Write a daily report from the data of this moment and file it: morgen (night, dates of the day), new-york (before the opening "
                        + "in New York), abend (how the day went, what became of the morning), woche (the week behind and ahead). It is made of "
                        + "data and free of charge. Only when the user explicitly wants it worded by the advisors set worded, which costs credit.",
                List.of(parameter("kind", "One of " + kinds + ". Leave out for the one that fits the time of day.", DeskTool.Kind.TEXT),
                        parameter("worded", "True to have the advisors word it. Costs credit.", DeskTool.Kind.FLAG)),
                arguments -> {
                    DailyKind kind = kind(arguments);
                    boolean worded = Boolean.parseBoolean(String.valueOf(arguments.get("worded")));
                    DailyReport report = reports.create(kind == null ? reports.fitting() : kind, worded ? DailyReports.Words.ADVISORS_WITHIN_LIMIT : DailyReports.Words.PROGRAM, step -> { });
                    return DeskToolResult.text(text(report, zone));
                }));
    }

    private static String read(DailyReports reports, ZoneId zone, Map<String, Object> arguments) {
        DailyKind kind = kind(arguments);
        LocalDate day = day(arguments, "day");
        LocalDate from = day != null ? day : day(arguments, "from");
        LocalDate to = day != null ? day : day(arguments, "to");
        String text = given(arguments, "text");
        if (!text.isEmpty()) return passages(reports, zone, new DailyReportStore.Query(text, from, to, kind, 60));
        List<DailyReport> found = reports.list(new DailyReportStore.Query("", from, to, kind, 40));
        if (found.isEmpty()) {
            return reports.newest().isEmpty() ? "Es gibt noch keinen Bericht. Mit report_create entsteht einer, kostenlos aus den Daten des Programms."
                    : "Dazu gibt es keinen Bericht.\n" + contents(reports.list(DailyReportStore.Query.newest(12)), zone);
        }
        String others = found.size() == 1 ? "" : "\n\n" + contents(found.subList(1, Math.min(found.size(), 13)), zone);
        return text(found.getFirst(), zone) + others;
    }

    private static String contents(List<DailyReport> reports, ZoneId zone) {
        return "Weitere Berichte:\n" + reports.stream().map(report -> "- " + head(report, zone)).collect(Collectors.joining("\n"));
    }

    private static String passages(DailyReports reports, ZoneId zone, DailyReportStore.Query query) {
        List<String> lines = new ArrayList<>();
        int more = 0;
        for (DailyReport report : reports.list(query)) {
            for (DailyReport.Passage passage : report.passages(query.text())) {
                if (lines.size() < PASSAGES) lines.add("- " + head(report, zone) + ", " + passage.section().title(report.kind()) + " (" + advisor(passage.section()) + "): " + DailyText.plain(passage.sentence()));
                else more++;
            }
        }
        if (lines.isEmpty()) return "„" + query.text() + "“ kommt in keinem Bericht vor.";
        return String.join("\n", lines) + (more == 0 ? "" : "\n" + more + " weitere Stellen, mit from und to eingrenzen.");
    }

    private static String head(DailyReport report, ZoneId zone) {
        return DAY.format(report.day()) + ", " + report.kind().title() + " von " + TIME.format(report.createdAt().atZone(zone)) + " Uhr";
    }

    /** A report the way an advisor quotes from it, with what became of its points. */
    static String text(DailyReport report, ZoneId zone) {
        StringBuilder text = new StringBuilder(head(report, zone)).append(report.worded() ? ", von den Beratern geschrieben" : ", aus Daten geschrieben").append('\n');
        for (DailyPart part : report.parts()) {
            text.append('\n').append(part.section().title(report.kind())).append(" (").append(advisor(part.section())).append(")\n").append(DailyText.plain(report.text(part))).append('\n');
        }
        List<WatchOutcome> open = report.outcomes().stream().filter(outcome -> outcome.state() == WatchOutcome.State.OPEN).toList();
        if (!open.isEmpty()) text.append("\nNoch offen: ").append(open.stream().map(outcome -> outcome.point().subject()).distinct().collect(Collectors.joining(", "))).append('\n');
        if (!report.gaps().isEmpty()) text.append("\nNicht dabei: ").append(String.join(" ", report.gaps())).append('\n');
        if (!report.author().note().isEmpty()) text.append("\n").append(report.author().note()).append('\n');
        return text.toString().strip();
    }

    private static String advisor(DailySection section) {
        return Advisor.staff().stream().filter(advisor -> advisor.id().equals(section.advisor())).map(Advisor::title).findFirst().orElse(section.advisor());
    }

    private static DailyKind kind(Map<String, Object> arguments) {
        String word = given(arguments, "kind");
        if (word.isEmpty()) return null;
        return DailyKind.of(word).orElseThrow(() -> new IllegalArgumentException("Einen Bericht „" + word + "“ gibt es nicht. Es gibt "
                + Arrays.stream(DailyKind.values()).map(DailyKind::id).collect(Collectors.joining(", ")) + "."));
    }

    private static LocalDate day(Map<String, Object> arguments, String name) {
        String day = given(arguments, name);
        if (day.isEmpty()) return null;
        try {
            return LocalDate.parse(day);
        } catch (DateTimeParseException wrong) {
            throw new IllegalArgumentException(name + " braucht einen Tag in der Form 2026-03-02, nicht „" + day + "“.");
        }
    }

    private static String given(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        return value == null ? "" : value.toString().strip();
    }

    private static DeskTool.Parameter parameter(String name, String description, DeskTool.Kind kind) {
        return new DeskTool.Parameter(name, description, kind, false);
    }
}
