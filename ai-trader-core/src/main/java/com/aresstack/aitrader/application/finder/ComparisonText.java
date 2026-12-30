package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer.Outcome;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Which of several products is best for what, in a few short sentences: for somebody who has their figures beside each
 * other and does not know where to look first. All of them are bought for the same money and the same risk, so their
 * results can be compared as they are.
 */
public final class ComparisonText {
    /** Results that differ by less than this part of the stake are called the same. */
    private static final double SAME = 0.02;

    /** @param name what the reader sees above its figures, e.g. "Call 130 bis 18.09.26" */
    public record Side(String name, ProductAnswer answer) {
        public Side {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(answer, "answer");
        }

        private String quoted() {
            return "„" + name + "“";
        }
    }

    private ComparisonText() {
    }

    /**
     * @param share the share or index itself for the same money, called "die Aktie selbst", to say when a product is worse than that;
     *              {@code null} for none
     * @return the most important sentence first; empty when there is nothing to compare
     */
    public static List<String> of(List<Side> products, Side share) {
        List<Side> choice = choice(products);
        if (choice.size() < 2) return List.of();
        List<String> sentences = new ArrayList<>();
        Side gains = best(choice, ProductAnswer::atTarget), keeps = best(choice, ProductAnswer::badCase), waits = best(choice, ProductAnswer::unchanged);
        Outcome target = gains.answer().atTarget(), bad = keeps.answer().badCase();
        if (!target.gain()) sentences.add("Auch wenn es wie erwartet kommt, bringt keines einen Gewinn.");
        else if (gains == keeps) sentences.add(gains.quoted() + " ist in beiden Fällen vorn: " + AnswerText.signed(target.result()) + ", wenn es wie erwartet kommt, und " + AnswerText.signed(bad.result()) + ", wenn nicht.");
        else {
            sentences.add("Kommt es wie erwartet, bringt " + gains.quoted() + " am meisten: " + AnswerText.signed(target.result()) + ".");
            sentences.add("Kommt es anders, " + (bad.gain() ? "gewinnt " + keeps.quoted() + " trotzdem noch " : "verliert " + keeps.quoted() + " am wenigsten: ") + AnswerText.signed(bad.result()) + ".");
        }
        for (Side side : choice) {
            Optional<String> better = share != null && worse(side.answer(), share.answer()) ? Optional.of(share.name())
                    : choice.stream().filter(other -> other != side && worse(side.answer(), other.answer())).findFirst().map(Side::quoted);
            better.ifPresent(name -> sentences.add(side.quoted() + " ist in jedem Fall schlechter als " + name + "."));
        }
        if (waits.answer().unchanged().gain() && choice.stream().filter(side -> side.answer().unchanged().gain()).count() == 1) {
            sentences.add("Passiert nichts, gewinnt nur " + waits.quoted() + ": " + AnswerText.signed(waits.answer().unchanged().result()) + ".");
        }
        return List.copyOf(sentences);
    }

    /** What does not fit the expectation is no choice as long as others do. */
    private static List<Side> choice(List<Side> products) {
        List<Side> fitting = products.stream().filter(side -> side.answer().suitable()).toList();
        return fitting.size() > 1 ? fitting : products;
    }

    private static Side best(List<Side> products, Function<ProductAnswer, Outcome> figure) {
        return products.stream().max(Comparator.comparing(side -> result(side.answer(), figure))).orElseThrow();
    }

    /** Whether a product brings less than another one whatever happens. */
    private static boolean worse(ProductAnswer one, ProductAnswer other) {
        double most = 0;
        for (Function<ProductAnswer, Outcome> figure : List.<Function<ProductAnswer, Outcome>>of(ProductAnswer::atTarget, ProductAnswer::unchanged, ProductAnswer::badCase)) {
            double less = result(other, figure) - result(one, figure);
            if (less < 0) return false;
            most = Math.max(most, less);
        }
        return most > SAME * one.invested().amount().doubleValue();
    }

    private static double result(ProductAnswer answer, Function<ProductAnswer, Outcome> figure) {
        return figure.apply(answer).result().amount().doubleValue();
    }
}
