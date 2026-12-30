package com.aresstack.aitrader.domain.briefing.daily;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * One finished report. It never changes: whoever writes the report of a day again adds another one, so the
 * archive keeps what was really said.
 *
 * @param id       stable name in the archive
 * @param day      the day it is about, German time
 * @param parts    what is read, in the order it is read
 * @param facts    every statement the parts could rest on, shown as the evidence
 * @param watch    what it said to keep an eye on
 * @param outcomes what became of the points earlier reports named
 * @param gaps     what is missing in it and why, one line each
 */
public record DailyReport(String id, DailyKind kind, LocalDate day, Instant createdAt, List<DailyPart> parts,
                          List<DailyFact> facts, List<WatchPoint> watch, List<WatchOutcome> outcomes, DailyAuthor author,
                          List<String> gaps) {
    public DailyReport {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(day, "day");
        Objects.requireNonNull(createdAt, "createdAt");
        parts = List.copyOf(parts);
        facts = List.copyOf(facts);
        watch = watch == null ? List.of() : List.copyOf(watch);
        outcomes = outcomes == null ? List.of() : List.copyOf(outcomes);
        author = author == null ? DailyAuthor.program() : author;
        gaps = gaps == null ? List.of() : List.copyOf(gaps);
    }

    public Optional<DailyPart> part(DailySection section) {
        return parts.stream().filter(part -> part.section() == section).findFirst();
    }

    public Optional<DailyFact> fact(String factId) {
        return facts.stream().filter(fact -> fact.id().equals(factId)).findFirst();
    }

    /** The statements of one part, the heaviest first. */
    public List<DailyFact> facts(DailySection section) {
        return facts.stream().filter(fact -> fact.section() == section).toList();
    }

    /** True when an advisor worded at least one part. */
    public boolean worded() {
        return parts.stream().anyMatch(DailyPart::worded);
    }

    /** The whole report with its headings, e.g. for copying. */
    public String text() {
        return parts.stream().map(part -> part.section().title(kind) + "\n" + part.text()).collect(Collectors.joining("\n\n"));
    }

    /** The sentences in which any of the names or words stands, each with its part; for looking something up. */
    public List<Passage> passages(String words) {
        String wanted = lower(words == null ? "" : words.strip());
        List<Passage> found = new ArrayList<>();
        for (DailyPart part : parts) {
            for (DailySentence sentence : part.sentences()) {
                if (wanted.isEmpty() || lower(sentence.text()).contains(wanted)) {
                    found.add(new Passage(this, part.section(), sentence.text()));
                }
            }
        }
        return found;
    }

    /** For comparing: small letters, and ordinary spaces where a number is tied to its unit. */
    private static String lower(String text) {
        return text.replace('\u00A0', ' ').toLowerCase(Locale.GERMAN);
    }

    /** One sentence of a report, found again. */
    public record Passage(DailyReport report, DailySection section, String sentence) {
    }
}
