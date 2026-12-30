package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.AnswerText;
import com.aresstack.aitrader.application.finder.KeyFigures.Figure;
import com.aresstack.aitrader.application.finder.OpinionText;
import com.aresstack.aitrader.application.finder.PriceVerdict;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer.Outcome;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;

/**
 * What the comparison says: a line for every question with the answer of each product. The best of the products in a
 * line is marked; the share itself stands beside them only to measure them by.
 */
record ComparisonSheet(List<Line> lines) {
    static final ComparisonSheet EMPTY = new ComparisonSheet(List.of());
    /** Heading of the technical figures. */
    static final String FIGURES = "Kennzahlen";
    private static final String NOTHING = "–", ENDLESS = "ohne Ende", A_DAY = " am Tag";

    /**
     * @param explanation what the question means; empty when the glossary explains the name
     * @param cells       by the keys of the products; none for a heading
     */
    record Line(String name, String explanation, Map<String, Cell> cells) {
        boolean heading() {
            return cells.isEmpty();
        }
    }

    /**
     * @param text "+640 €"; a dash where there is no such thing
     * @param more says the same another way where there is room for it, e.g. "+64 %"; may be empty
     * @param tip  the whole sentence; may be empty
     * @param best no other product has a better answer to this question
     */
    record Cell(String text, String more, String tip, boolean best) {
        private static Cell of(String text) {
            return new Cell(text, "", "", false);
        }

        private Cell marked() {
            return new Cell(text, more, tip, true);
        }

        /** The answer with its addition, for where there is only one text. */
        String whole() {
            return more.isEmpty() ? text : text + ", " + more;
        }
    }

    /**
     * @param products what is compared, the share itself among them
     * @param words    the expectation the products were worked out for
     * @param usual    how much the share usually fluctuates; null while unknown
     */
    static ComparisonSheet of(List<Compared> products, AnswerText words, String unit, VolatilityProfile usual, LocalDate today) {
        if (products.isEmpty()) return EMPTY;
        List<Line> lines = new ArrayList<>();
        lines.add(outcome(Question.TARGET, products, ProductAnswer::atTarget, words::target));
        lines.add(outcome(Question.QUIET, products, ProductAnswer::unchanged, words::quiet));
        lines.add(outcome(Question.BAD, products, ProductAnswer::badCase, words::bad));
        // Without a stop that is the bad case itself.
        if (products.getFirst().purchase().answer().atStop().isPresent()) lines.add(outcome(Question.AGAINST_10, products, ProductAnswer::against10, answer -> ""));
        lines.add(line(Question.EVEN, products, answer -> answer.breakEven().map(price -> new Cell(OpinionText.price(price, unit), "", words.breakEven(answer).orElse(""), false)).orElse(Cell.of(NOTHING)),
                // The further the price may go against the buyer before he loses, the better.
                answer -> answer.breakEven().map(price -> price.subtract(answer.underlyingPrice()).doubleValue() * (answer.terms().type().gainsWhenUnderlyingRises() ? -1 : 1)).orElse(Double.NaN)));
        lines.add(line(Question.DAY, products, answer -> new Cell(AnswerText.signed(answer.lossPerDay().negate()), "", words.perDay(answer).orElse(""), false), answer -> -answer.lossPerDay().amount().doubleValue()));
        lines.add(line(Question.INVESTED, products, answer -> new Cell(AnswerText.amount(answer.invested()), AnswerText.pieces(answer), words.purchase(answer), false), null));
        lines.add(line(Question.COSTS, products, answer -> new Cell(AnswerText.amount(AnswerText.cost(answer)), "", words.costs(answer), false), answer -> -AnswerText.cost(answer).amount().doubleValue()));
        if (some(products, answer -> answer.terms().barrier() != null)) lines.add(line(Question.BARRIER, products, answer -> barrier(answer, words, unit), answer -> answer.barrierDistance().map(BigDecimal::doubleValue).orElse(Double.NaN)));
        lines.add(line(Question.DEAR, products, answer -> PriceVerdict.of(answer, usual, today).map(verdict -> new Cell(verdict.label(), "", verdict.explanation(), false)).orElse(Cell.of(NOTHING)), null));
        lines.add(line(Question.LAST, products, answer -> Cell.of(last(answer.terms())), null));
        lines.add(line(Question.ISSUER, products, answer -> Cell.of(answer.terms().issuer().isBlank() ? NOTHING : answer.terms().issuer()), null));
        lines.addAll(figures(products));
        return new ComparisonSheet(List.copyOf(lines));
    }

    private static boolean some(List<Compared> products, java.util.function.Predicate<ProductAnswer> has) {
        return products.stream().anyMatch(each -> has.test(each.purchase().answer()));
    }

    private static Line outcome(Question question, List<Compared> products, Function<ProductAnswer, Outcome> outcome, Function<ProductAnswer, String> sentence) {
        return line(question, products, answer -> {
            Outcome one = outcome.apply(answer);
            return new Cell(AnswerText.signed(one.result()), AlertText.signedPercent(one.percent().doubleValue() * 100), sentence.apply(answer), false);
        }, answer -> outcome.apply(answer).result().amount().doubleValue());
    }

    private static Cell barrier(ProductAnswer answer, AnswerText words, String unit) {
        return answer.barrierDistance().map(distance -> new Cell(AlertText.percent(distance.doubleValue() * 100), OpinionText.price(answer.terms().barrier(), unit), words.barrier(answer).orElse(""), false))
                .orElse(Cell.of(NOTHING));
    }

    private static String last(DerivativeTerms terms) {
        LocalDate day = terms.valuationDate() == null ? terms.maturity() : terms.valuationDate();
        return day == null ? ENDLESS : OpinionText.shortDay(day);
    }

    /** @param worth the higher the better, not a number where there is nothing to measure; null for a question without a best answer */
    private static Line line(Question question, List<Compared> products, Function<ProductAnswer, Cell> cell, ToDoubleFunction<ProductAnswer> worth) {
        Map<String, Cell> cells = new HashMap<>();
        for (Compared each : products) cells.put(each.key(), cell.apply(each.purchase().answer()));
        if (worth != null) mark(products, cells, worth);
        return new Line(question.label(), question.explanation(), Map.copyOf(cells));
    }

    /** Marks the best answer among the products that fit; what reads the same is equally good, and where all are equal there is no best. */
    private static void mark(List<Compared> products, Map<String, Cell> cells, ToDoubleFunction<ProductAnswer> worth) {
        List<Compared> measured = products.stream().filter(each -> each.slot() != Compared.SHARE && each.purchase().answer().suitable() && !Double.isNaN(worth.applyAsDouble(each.purchase().answer()))).toList();
        if (measured.size() < 2) return;
        double best = measured.stream().mapToDouble(each -> worth.applyAsDouble(each.purchase().answer())).max().orElseThrow();
        String text = measured.stream().filter(each -> worth.applyAsDouble(each.purchase().answer()) == best).findFirst().map(each -> cells.get(each.key()).text()).orElseThrow();
        if (measured.stream().allMatch(each -> cells.get(each.key()).text().equals(text))) return;
        for (Compared each : measured) if (cells.get(each.key()).text().equals(text)) cells.computeIfPresent(each.key(), (key, cell) -> cell.marked());
    }

    // ── The technical figures ───────────────────────────────────

    /** Every figure at least one of the products has: first what all of them can be measured by, each group in the order it is usually read in. */
    private static List<Line> figures(List<Compared> products) {
        List<String> names = new ArrayList<>();
        for (Compared product : products) {
            int at = 0;
            for (Figure figure : product.figures()) {
                int known = names.indexOf(figure.name());
                if (known < 0) names.add(known = Math.min(at, names.size()), figure.name());
                at = known + 1;
            }
        }
        if (names.isEmpty()) return List.of();
        names.sort(java.util.Comparator.comparingLong((String name) -> products.stream().filter(product -> product.figures().stream().anyMatch(figure -> figure.name().equals(name))).count()).reversed());
        List<Line> lines = new ArrayList<>(List.of(new Line(FIGURES, "", Map.of())));
        for (String name : names) {
            Map<String, Cell> cells = new HashMap<>();
            for (Compared product : products) cells.put(product.key(), product.figures().stream().filter(figure -> figure.name().equals(name)).findFirst().map(figure -> figure(figure.text())).orElse(Cell.of(NOTHING)));
            lines.add(new Line(name, "", Map.copyOf(cells)));
        }
        return lines;
    }

    /** "4,1 % (9,8 % im Jahr)", "etwa 6 Monate, bis 18.09.26", "0,02 € am Tag": what counts stands first, the rest where there is room. */
    private static Cell figure(String text) {
        if (text.endsWith(A_DAY)) return new Cell(text.substring(0, text.length() - A_DAY.length()), A_DAY.strip(), text, false);
        int end = text.endsWith(")") ? text.indexOf(" (") : text.indexOf(", ");
        return end < 0 ? Cell.of(text) : new Cell(text.substring(0, end), text.substring(end + 2, text.endsWith(")") ? text.length() - 1 : text.length()), text, false);
    }
}
