package com.aresstack.aitrader.domain.finder;

import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalDouble;

/**
 * The rules of thumb for choosing a warrant, a knock-out product or a certificate. The search fills its
 * criteria with them, every suggestion is measured by them and the trading school teaches them: one
 * place, the same numbers everywhere.
 */
public final class ProductRules {
    /** A warrant runs at least this many times as long as it is to be held. */
    public static final int TERM_PER_HOLDING_TIME = 3;
    /** A warrant follows at least this part of a move of the underlying … */
    public static final double LOWEST_DELTA = 0.5;
    /** … and at most this part; beyond it there is little leverage left. */
    public static final double HIGHEST_DELTA = 0.7;
    /** What buying and selling at once may cost of the price of a leveraged product. */
    public static final double WIDEST_SPREAD = 0.03;
    /** The same for a certificate without leverage. */
    public static final double WIDEST_SPREAD_CERTIFICATE = 0.01;
    /** Below this price a single cent is several percent. */
    public static final BigDecimal LOWEST_PRICE = new BigDecimal("0.50");
    /** How many times as high as that of comparable products the volatility in the price may be. */
    public static final double DEAREST_VOLATILITY = 1.10;
    /** A knock-out barrier is never closer than this part of the price, however calm the underlying. */
    public static final double CLOSEST_BARRIER = 0.05;
    /** What the ups and downs until the day of the target may cost a factor certificate at most, as a part of its price. */
    public static final double DEAREST_SWINGS = 0.05;

    public enum Rule {
        TERM("Restlaufzeit", "Mindestens dreimal so lang wie die geplante Haltedauer. Kurz vor dem Ende schmilzt der Zeitwert am schnellsten."),
        DELTA("Nähe zum Kurs", "Ein Delta zwischen 0,5 und 0,7: Der Schein folgt dem Kurs spürbar und kostet nicht zu viel Zeitwert."),
        SPREAD("Spanne", "Nur wenige Prozent zwischen Kauf- und Verkaufskurs. So viel verliert man in dem Moment, in dem man kauft."),
        PRICE("Preis je Stück", "Nicht unter etwa 50 Cent. Bei sehr billigen Scheinen ist schon ein Cent Spanne viel Geld."),
        VOLATILITY("Erwartete Schwankung", "Nicht deutlich höher als bei vergleichbaren Scheinen anderer Herausgeber, sonst ist der Schein zu teuer."),
        BARRIER("Abstand zur Schwelle", "Weiter weg, als der Kurs bis zum Zieltag üblicherweise schwankt."),
        SWINGS("Auf und Ab", "Ein Faktor-Zertifikat verliert mit jedem Hin und Her des Kurses. Bis zum Zieltag soll das höchstens etwa 5 Prozent kosten, sonst ist der Faktor zu hoch.");

        private final String label;
        private final String reason;

        Rule(String label, String reason) {
            this.label = label;
            this.reason = reason;
        }

        public String label() {
            return label;
        }

        /** The rule and why it holds, for somebody who hears of it for the first time. */
        public String reason() {
            return reason;
        }
    }

    /**
     * How a product stands to one rule.
     *
     * @param text the figure that was measured, e.g. "läuft 5 Monate, gehalten wird 4 Wochen"
     */
    public record Check(Rule rule, boolean kept, String text) {
    }

    /**
     * What the rules need to know besides the product.
     *
     * @param holdingDays     calendar days the product is to be held
     * @param volatility      annual volatility of the underlying as a fraction; empty when unknown
     * @param peersVolatility annual volatility in the price of comparable products; empty without any
     */
    public record Setting(LocalDate today, int holdingDays, OptionalDouble volatility, OptionalDouble peersVolatility) {
    }

    private ProductRules() {
    }

    /** The day a warrant runs to at least when it is to be held for some days. */
    public static LocalDate earliestEnd(LocalDate today, int holdingDays) {
        return today.plusDays((long) holdingDays * TERM_PER_HOLDING_TIME);
    }

    /** What a price of the underlying usually moves in some days, as a part of the price. */
    public static double usualMove(double annualVolatility, int days) {
        return annualVolatility * Math.sqrt(Math.max(1, days) / 365.0);
    }

    /** How far a knock-out barrier should be away, as a part of the price. */
    public static double barrierDistance(double annualVolatility, int days) {
        return Math.max(CLOSEST_BARRIER, usualMove(annualVolatility, days));
    }

    /** What a constant daily leverage loses by the usual ups and downs in some days, as a part of the price. */
    public static double swingCost(double factor, boolean rising, double annualVolatility, int days) {
        double signed = rising ? factor : -factor;
        return 1 - Math.exp(-signed * (signed - 1) / 2 * annualVolatility * annualVolatility * Math.max(1, days) / 365.0);
    }

    public static double widestSpread(ProductType type) {
        return type.leveraged() ? WIDEST_SPREAD : WIDEST_SPREAD_CERTIFICATE;
    }

    /** Every rule that applies to the kind of product, kept or not, in the order somebody goes through them. */
    public static List<Check> check(ProductAnswer answer, Setting setting) {
        ProductType type = answer.terms().type();
        boolean warrant = type == ProductType.CLASSIC_CALL || type == ProductType.CLASSIC_PUT;
        List<Check> checks = new ArrayList<>();
        if (type == ProductType.UNDERLYING) return checks;
        LocalDate end = answer.terms().valuationDate();
        // A warrant with a cap reaches its highest value only on its last day, so for it a long rest is no advantage.
        if (warrant && end != null) {
            checks.add(new Check(Rule.TERM, !end.isBefore(earliestEnd(setting.today(), setting.holdingDays())),
                    "läuft " + span(ChronoUnit.DAYS.between(setting.today(), end)) + ", gehalten wird " + span(setting.holdingDays())));
        }
        if (warrant && answer.delta().isPresent()) {
            double delta = Math.abs(answer.delta().get().doubleValue());
            checks.add(new Check(Rule.DELTA, delta >= LOWEST_DELTA - 0.005 && delta <= HIGHEST_DELTA + 0.005, "Delta " + number(delta, 2)));
        }
        if (type.hasBarrier() && answer.barrierDistance().isPresent()) {
            double distance = answer.barrierDistance().get().doubleValue();
            double needed = barrierDistance(setting.volatility().orElse(0.30), setting.holdingDays());
            checks.add(new Check(Rule.BARRIER, distance >= needed, number(distance * 100, 1) + " % entfernt, üblich sind bis dahin Bewegungen um " + number(needed * 100, 1) + " %"));
        }
        BigDecimal factor = answer.terms().certificate().factor();
        if ((type == ProductType.FACTOR_LONG || type == ProductType.FACTOR_SHORT) && factor != null) {
            double cost = swingCost(factor.doubleValue(), type == ProductType.FACTOR_LONG, setting.volatility().orElse(0.30), setting.holdingDays());
            checks.add(new Check(Rule.SWINGS, cost <= DEAREST_SWINGS, "kostet in " + span(setting.holdingDays()).replaceFirst("Tage$", "Tagen").replaceFirst("Monate$", "Monaten").replaceFirst("Jahre$", "Jahren") + " etwa " + number(cost * 100, 1) + " %"));
        }
        if (answer.ask() != null && answer.ask().signum() > 0 && answer.bid() != null) {
            double spread = answer.ask().subtract(answer.bid()).doubleValue() / answer.ask().doubleValue();
            checks.add(new Check(Rule.SPREAD, spread <= widestSpread(type) + 1e-9, "Spanne " + number(spread * 100, spread < 0.01 ? 2 : 1) + " %"));
            if (type.leveraged()) {
                checks.add(new Check(Rule.PRICE, answer.ask().compareTo(LOWEST_PRICE) >= 0,
                        "kostet " + number(answer.ask().doubleValue(), answer.ask().doubleValue() < 1 ? 3 : 2) + " EUR"));
            }
        }
        if (warrant && answer.impliedVolatility().isPresent() && setting.peersVolatility().isPresent()) {
            double own = answer.impliedVolatility().get().doubleValue();
            double peers = setting.peersVolatility().getAsDouble();
            checks.add(new Check(Rule.VOLATILITY, own <= peers * DEAREST_VOLATILITY, number(own * 100, 1) + " %, bei vergleichbaren Scheinen " + number(peers * 100, 1) + " %"));
        }
        return checks;
    }

    /** A span of days the way one says it: days, weeks, months or years. */
    public static String span(long days) {
        if (days < 0) return "nicht mehr";
        if (days == 1) return "einen Tag";
        if (days < 14) return days + " Tage";
        if (days < 60) return Math.round(days / 7.0) + " Wochen";
        if (days < 700) return Math.round(days / 30.4) + " Monate";
        return number(days / 365.0, 1) + " Jahre";
    }

    private static String number(double value, int digits) {
        BigDecimal rounded = BigDecimal.valueOf(value).setScale(digits, RoundingMode.HALF_UP);
        return String.format(Locale.GERMANY, "%,." + digits + "f", rounded);
    }
}
