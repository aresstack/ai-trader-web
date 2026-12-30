package com.aresstack.aitrader.application.daily;

import java.math.BigDecimal;
import java.util.List;

/**
 * Whether the numbers in a text a language model wrote stand in the material it was given. A sentence with a number of its own
 * is left out and never corrected. Small counts such as "zwei Szenarien" or "drei Punkte" say nothing about the market and pass.
 */
public final class FigureCheck {
    /** @param dropped how many sentences were left out */
    public record Result(String text, int dropped) {
    }

    private static final BigDecimal COUNT = BigDecimal.valueOf(12);

    private final List<Figures.Figure> stated;

    /** @param material everything the model was told */
    public FigureCheck(String material) {
        stated = Figures.of(material);
    }

    public Result of(String paragraph) {
        List<String> sentences = ReportSentences.of(paragraph);
        List<String> kept = sentences.stream().filter(sentence -> Figures.of(sentence).stream().allMatch(this::carried)).toList();
        return new Result(String.join(" ", kept), sentences.size() - kept.size());
    }

    private boolean carried(Figures.Figure figure) {
        boolean count = (figure.unit() == Figures.Unit.NONE || figure.unit() == Figures.Unit.POINTS) && figure.sign() == 0 && figure.value().scale() <= 0 && figure.value().compareTo(COUNT) <= 0;
        return count || stated.stream().anyMatch(figure::same);
    }
}
