package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.application.briefing.BriefingText;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * What stands under the name of an item in a narrow place: before the date what to reckon with, afterwards what came
 * out and what the price made of it.
 *
 * @param text     a few words, e.g. "üblich ±6 %", "Tag geschätzt", "besser als erwartet"; may be empty
 * @param reaction move of the price after a report in percent; empty before it and while no price is known
 */
public record ItemBrief(String text, OptionalDouble reaction) {
    /** Most report days further ahead are derived from earlier years. */
    private static final String GUESSED = "Tag geschätzt";

    public ItemBrief {
        text = text == null ? "" : text;
        reaction = reaction == null ? OptionalDouble.empty() : reaction;
    }

    /** @param record the company's last reports; null when nothing has been read about them */
    public static ItemBrief of(CalendarItem item, EarningsRecord record) {
        if (item.group() != CalendarItem.Group.REPORT) return new ItemBrief(CalendarText.note(item), OptionalDouble.empty());
        Optional<PastReport> report = report(item, record);
        OptionalDouble reaction = report.map(PastReport::reaction).orElse(OptionalDouble.empty());
        if (CalendarText.published(item)) return new ItemBrief(CalendarText.note(item), reaction);
        if (report.isPresent()) return new ItemBrief(report.get().verdict(), reaction);
        // How far the price may jump counts more than the profit in cents, and so does whether the day is certain.
        OptionalDouble usual = record == null ? OptionalDouble.empty() : record.usual();
        String jump = usual.isPresent() ? "üblich ±" + BriefingText.percent(usual.getAsDouble()) : "";
        if (item.estimated()) return new ItemBrief(jump.isEmpty() ? GUESSED : GUESSED + " · " + jump, reaction);
        return new ItemBrief(jump.isEmpty() ? CalendarText.note(item) : jump, reaction);
    }

    /** The usual move after a report, e.g. "üblich ±6 %"; empty when it is not known or no longer of interest. */
    public String usual() {
        int at = text.indexOf("üblich");
        return at < 0 ? "" : text.substring(at);
    }

    /** The very report the item is about, once it is one of the past: from the company's reports, until they are read from the calendar itself. */
    public static Optional<PastReport> report(CalendarItem item, EarningsRecord record) {
        if (item.group() != CalendarItem.Group.REPORT) return Optional.empty();
        if (record == null) return PastReport.of(item);
        // Two sources may name different days for it; the report was on one of them.
        List<LocalDate> days = item.entries().stream().map(entry -> entry.timing().date()).toList();
        return record.reports().stream().filter(report -> days.stream().anyMatch(day -> Math.abs(ChronoUnit.DAYS.between(report.day(), day)) <= 1)).findFirst()
                .or(() -> PastReport.of(item));
    }
}
