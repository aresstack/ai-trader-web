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
 * @param text     a few words, e.g. "üblich ±6 %", "besser als erwartet"; may be empty
 * @param reaction move of the price after a report in percent; empty before it and while no price is known
 */
public record ItemBrief(String text, OptionalDouble reaction) {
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
        // How far the price may jump counts more than the profit in cents.
        OptionalDouble usual = record == null ? OptionalDouble.empty() : record.usual();
        return new ItemBrief(usual.isPresent() ? "üblich ±" + BriefingText.percent(usual.getAsDouble()) : CalendarText.note(item), reaction);
    }

    /** The very report the item is about, once it is one of the past. */
    public static Optional<PastReport> report(CalendarItem item, EarningsRecord record) {
        if (record == null || item.group() != CalendarItem.Group.REPORT) return Optional.empty();
        // Two sources may name different days for it; the report was on one of them.
        List<LocalDate> days = item.entries().stream().map(entry -> entry.timing().date()).toList();
        return record.reports().stream().filter(report -> days.stream().anyMatch(day -> Math.abs(ChronoUnit.DAYS.between(report.day(), day)) <= 1)).findFirst();
    }
}
