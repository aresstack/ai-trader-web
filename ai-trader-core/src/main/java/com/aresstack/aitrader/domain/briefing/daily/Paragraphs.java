package com.aresstack.aitrader.domain.briefing.daily;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Where a part takes a new paragraph: one for every security, topic or date, so the eye finds what the ear hears one after
 * the other. What is said about the same subject stays together, and so does a warrant with its underlying.
 */
final class Paragraphs {
    /** What the depot or the list as a whole did; the sentences about it stand together before the single securities. */
    private static final String ALL_OF_THEM = "*";

    private Paragraphs() {
    }

    static List<List<DailySentence>> of(DailyReport report, DailyPart part) {
        // The markets are three sentences that are read as one.
        if (part.section() == DailySection.MARKETS) return List.of(part.sentences());
        List<List<DailySentence>> paragraphs = new ArrayList<>();
        Set<String> told = new HashSet<>();
        for (DailySentence sentence : part.sentences()) {
            Set<String> about = sentence.facts().stream().flatMap(id -> report.fact(id).stream()).flatMap(Paragraphs::about).collect(Collectors.toSet());
            if (paragraphs.isEmpty() || !about.isEmpty() && Collections.disjoint(about, told)) {
                paragraphs.add(new ArrayList<>());
                told.clear();
            }
            told.addAll(about);
            paragraphs.getLast().add(sentence);
        }
        return paragraphs.stream().map(List::copyOf).toList();
    }

    private static Stream<String> about(DailyFact fact) {
        if (fact.subject().isEmpty()) return Stream.empty();
        // Two dates may share a word for their figure, but they remain two dates.
        if (fact.section() != DailySection.MINE) return Stream.of(fact.subject());
        boolean single = fact.place() != null && fact.place().window() != DailyPlace.Window.DEPOT;
        return single ? fact.names().stream() : Stream.of(ALL_OF_THEM);
    }
}
