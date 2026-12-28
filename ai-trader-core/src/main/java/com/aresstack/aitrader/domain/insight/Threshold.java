package com.aresstack.aitrader.domain.insight;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A refutation criterion that can be measured against prices. A hypothesis keeps its criteria as text; a line
 * written in one of two fixed forms is read as a threshold and checked, every other line stays the user's own
 * judgement:
 * <pre>
 * Kurs von Demo Chip AG unter 40
 * Demo Chip AG seit der Fassung über +10 %
 * </pre>
 * The security is named by its name or its ISIN and has to be one of the hypothesis' securities.
 *
 * @param above true when the criterion is met above the value, false when below it
 * @param value a price for {@link Measure#PRICE}, percent for {@link Measure#CHANGE}
 */
public record Threshold(Hypothesis.Security security, Measure measure, boolean above, BigDecimal value) {
    public enum Measure {
        /** The closing price itself. */
        PRICE,
        /** The change of the closing price since the hypothesis was worded, in percent. */
        CHANGE
    }

    private static final String NUMBER = "([+-]?[0-9][0-9.]*(?:,[0-9]+)?)";
    private static final Pattern PRICE = Pattern.compile("(?i)Kurs von (.+) (über|unter) " + NUMBER);
    private static final Pattern CHANGE = Pattern.compile("(?i)(.+) seit der Fassung (über|unter) " + NUMBER + " ?%");

    /** The criterion as a threshold; empty when it is free text or names no security of the hypothesis. */
    public static Optional<Threshold> parse(String criterion, List<Hypothesis.Security> securities) {
        if (criterion == null) return Optional.empty();
        String text = criterion.strip();
        Matcher price = PRICE.matcher(text);
        Matcher change = CHANGE.matcher(text);
        Matcher found = price.matches() ? price : change.matches() ? change : null;
        if (found == null) return Optional.empty();
        String named = found.group(1).strip();
        Optional<Hypothesis.Security> security = securities.stream().filter(candidate -> candidate.name().equalsIgnoreCase(named)
                || (!candidate.isin().isEmpty() && candidate.isin().equalsIgnoreCase(named))).findFirst();
        if (security.isEmpty()) return Optional.empty();
        try {
            BigDecimal value = new BigDecimal(found.group(3).replace(".", "").replace(',', '.'));
            return Optional.of(new Threshold(security.get(), found == price ? Measure.PRICE : Measure.CHANGE,
                    found.group(2).toLowerCase(Locale.ROOT).equals("über"), value));
        } catch (NumberFormatException notANumber) {
            return Optional.empty();
        }
    }

    /** The line {@link #parse} reads back as this threshold. */
    public String wording() {
        String number = value.stripTrailingZeros().toPlainString().replace('.', ',');
        String side = above ? "über" : "unter";
        return measure == Measure.PRICE ? "Kurs von " + security.name() + " " + side + " " + number
                : security.name() + " seit der Fassung " + side + " " + (value.signum() > 0 ? "+" : "") + number + " %";
    }

    public boolean metBy(double measured) {
        return above ? measured > value.doubleValue() : measured < value.doubleValue();
    }
}
