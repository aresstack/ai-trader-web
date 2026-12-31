package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * The lines in the list of all reports: every day with its reports, the newest on top. Today's part also names what is
 * still to come, so nobody has to wonder where a report is.
 */
public final class ArchiveRows {
    public sealed interface Row {
    }

    /** The heading of a day, e.g. "Gestern". */
    public record Day(LocalDate day, String title) implements Row {
    }

    /**
     * A report that has been written; where a day has several versions of it, the latest.
     *
     * @param found the sentence a search has found in it; null where only days or reports were looked for
     */
    public record Filed(DailyReport report, DailyReport.Passage found) implements Row {
    }

    /**
     * One of today's reports that nobody has written yet.
     *
     * @param possible whether it can be written now
     * @param when     from when there is one, e.g. "15:00"
     * @param reason   the same as a sentence, for whoever wants to know more
     */
    public record Ahead(DailyKind kind, boolean possible, String when, String reason) implements Row {
    }

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMAN);

    private ArchiveRows() {
    }

    /**
     * The whole list.
     *
     * @param reports what the archive gave for the search, the newest first
     */
    public static List<Row> of(List<DailyReport> reports, ArchiveSearch search, Instant now, DailySettings settings, DailySchedule schedule) {
        LocalDateTime here = LocalDateTime.ofInstant(now, schedule.zone());
        LocalDate today = here.toLocalDate();
        Map<LocalDate, List<Row>> days = new TreeMap<>(Comparator.reverseOrder());
        if (search.everything()) days.put(today, new ArrayList<>(ahead(reports, here, settings, schedule)));
        Set<List<Object>> seen = new HashSet<>();
        for (DailyReport report : reports) {
            if (!seen.add(List.of(report.day(), report.kind()))) continue;
            DailyReport.Passage found = search.words().isEmpty() ? null : report.passages(search.words()).stream().findFirst().orElse(null);
            days.computeIfAbsent(report.day(), day -> new ArrayList<>()).add(new Filed(report, found));
        }
        List<Row> rows = new ArrayList<>();
        days.forEach((day, its) -> {
            if (its.isEmpty()) return;
            rows.add(new Day(day, title(day, today)));
            rows.addAll(its);
        });
        return rows;
    }

    /** What today still lacks: the report that fits the moment, and above it the one that comes next. */
    private static List<Row> ahead(List<DailyReport> reports, LocalDateTime now, DailySettings settings, DailySchedule schedule) {
        LocalDate today = now.toLocalDate();
        DailyKind fitting = schedule.fitting(now.atZone(schedule.zone()).toInstant());
        List<Row> rows = new ArrayList<>();
        Stream.of(DailyKind.values()).filter(kind -> kind != DailyKind.WEEK && kind.from().isAfter(now.toLocalTime()) && schedule.belongsTo(kind, today))
                .min(Comparator.comparing(DailyKind::from)).ifPresent(kind -> rows.add(next(kind, today, settings, schedule)));
        boolean there = reports.stream().anyMatch(report -> report.kind() == fitting && report.day().equals(today));
        // On Sunday the report of Saturday still fits.
        if (!there && (fitting != DailyKind.WEEK || schedule.belongsTo(fitting, today))) rows.add(new Ahead(fitting, true, "jetzt", "Noch nicht geschrieben. Ein Klick schreibt ihn aus den Daten, kostenlos."));
        return rows;
    }

    private static Ahead next(DailyKind kind, LocalDate today, DailySettings settings, DailySchedule schedule) {
        DailySettings.Slot slot = settings.slot(kind);
        if (settings.automatic() == DailySettings.Automatic.OFF || !slot.on()) {
            String from = TIME.format(kind.from());
            return new Ahead(kind, false, "ab " + from, "Ab " + from + " Uhr gibt es ihn, vorher stünde nichts Neues darin.");
        }
        String at = TIME.format(schedule.at(kind, today, slot.time()).atZone(schedule.zone()));
        return new Ahead(kind, false, at, "Kommt heute um " + at + " Uhr von selbst.");
    }

    private static String title(LocalDate day, LocalDate today) {
        if (day.equals(today)) return "Heute";
        if (day.equals(today.minusDays(1))) return "Gestern";
        return DateTimeFormatter.ofPattern(day.getYear() == today.getYear() ? "EEEE, d. MMMM" : "EEEE, d. MMMM yyyy", Locale.GERMAN).format(day);
    }
}
