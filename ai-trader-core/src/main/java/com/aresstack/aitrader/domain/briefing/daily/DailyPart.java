package com.aresstack.aitrader.domain.briefing.daily;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * One part of a report as it is read.
 *
 * @param worded true when an advisor put it into words, false when it stands as the program wrote it
 */
public record DailyPart(DailySection section, List<DailySentence> sentences, boolean worded) {
    public DailyPart {
        Objects.requireNonNull(section, "section");
        sentences = List.copyOf(sentences);
    }

    public String text() {
        return sentences.stream().map(DailySentence::text).collect(Collectors.joining(" "));
    }
}
