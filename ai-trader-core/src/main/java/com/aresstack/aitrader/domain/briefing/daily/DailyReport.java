package com.aresstack.aitrader.domain.briefing.daily;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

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

    /** The heading of a part in this report. */
    public String title(DailySection section) {
        return section.title(kind, day, watch);
    }

    /** The statements of one part, the heaviest first. */
    public List<DailyFact> facts(DailySection section) {
        return facts.stream().filter(fact -> fact.section() == section).toList();
    }

    /** True when an advisor worded at least one part. */
    public boolean worded() {
        return parts.stream().anyMatch(DailyPart::worded);
    }

    /** The sentences of a part, one paragraph for every security, topic or date. */
    public List<List<DailySentence>> paragraphs(DailyPart part) {
        return Paragraphs.of(this, part);
    }

    /** A part as it is written down, with a line for every paragraph. */
    public String text(DailyPart part) {
        return paragraphs(part).stream().map(paragraph -> paragraph.stream().map(DailySentence::text).collect(Collectors.joining(" "))).collect(Collectors.joining("\n"));
    }

    /** The whole report with its headings, e.g. for copying. */
    public String text() {
        return parts.stream().map(part -> title(part.section()) + "\n" + text(part)).collect(Collectors.joining("\n\n"));
    }

    /** The sentences in which all of the words stand, or else any of them, each with its part; for looking something up. */
    public List<Passage> passages(String words) {
        List<String> wanted = Stream.of(lower(words == null ? "" : words).strip().split("\\s+")).filter(word -> !word.isEmpty()).toList();
        List<Passage> all = passages(sentence -> wanted.stream().allMatch(sentence::contains));
        return all.isEmpty() ? passages(sentence -> wanted.stream().anyMatch(sentence::contains)) : all;
    }

    private List<Passage> passages(Predicate<String> wanted) {
        return parts.stream().flatMap(part -> IntStream.range(0, part.sentences().size()).filter(at -> wanted.test(lower(part.sentences().get(at).text())))
                .mapToObj(at -> new Passage(this, part.section(), at, part.sentences().get(at).text()))).toList();
    }

    /** The sentence that tells a statement, whoever worded it; the beginning of its part when it was left out. */
    public Optional<Passage> telling(String factId) {
        return fact(factId).flatMap(fact -> part(fact.section())).filter(part -> !part.sentences().isEmpty()).map(part -> {
            int at = IntStream.range(0, part.sentences().size()).filter(each -> part.sentences().get(each).facts().contains(factId)).findFirst().orElse(0);
            return new Passage(this, part.section(), at, part.sentences().get(at).text());
        });
    }

    /** For comparing: small letters, and ordinary spaces where a number is tied to its unit. */
    private static String lower(String text) {
        return text.replace('\u00A0', ' ').toLowerCase(Locale.GERMAN);
    }

    /**
     * One sentence of a report, found again.
     *
     * @param at which sentence of its part it is, counted from 0
     */
    public record Passage(DailyReport report, DailySection section, int at, String sentence) {
    }
}
