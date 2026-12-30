package com.aresstack.aitrader.domain.statistics;

import java.util.Objects;

/**
 * The fluctuation a warrant or certificate is priced with, next to what its underlying did over spans of about the same
 * length during the last twelve months. A buyer pays for the fluctuation to come; what there usually was tells whether
 * that is much or little.
 *
 * @param implied what the price counts on, as a fraction a year
 * @param span    what there was
 * @param recent  what there was during the last weeks
 */
public record VolatilityComparison(Level level, double implied, VolatilityProfile.Span span, double recent) {
    private static final double CHEAP_BELOW = 0.95;
    /** An issuer has to be paid for what it cannot know, so a little more than usual is no high price yet. */
    private static final double DEAR_FROM = 1.25;

    public enum Level {
        CHEAP("günstig"), USUAL("üblich"), DEAR("teuer");

        private final String label;

        Level(String label) {
            this.label = label;
        }

        /** One word, e.g. for a column. */
        public String label() {
            return label;
        }
    }

    public VolatilityComparison {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(span, "span");
    }

    /**
     * Cheap below the usual fluctuation. Dear when it is a quarter above the usual one and also beyond what nine of ten
     * spans reached, so that a share with a restless year is not called dear for being restless.
     */
    static VolatilityComparison of(double implied, VolatilityProfile.Span span, double recent) {
        Level level = implied < CHEAP_BELOW * span.usual() ? Level.CHEAP
                : implied > DEAR_FROM * span.usual() && implied > span.wild() ? Level.DEAR : Level.USUAL;
        return new VolatilityComparison(level, implied, span, recent);
    }

    /** E.g. "teuer gegenüber den letzten zwölf Monaten". */
    public String label() {
        return level == Level.USUAL ? "üblich für die letzten zwölf Monate" : level.label() + " gegenüber den letzten zwölf Monaten";
    }

    /** The figures behind it in two short sentences. */
    public String explanation() {
        return "Im Preis stecken " + percent(implied) + " Schwankung im Jahr. In den letzten zwölf Monaten waren es meist "
                + percent(span.usual()) + ", selten mehr als " + percent(span.wild()) + ", zuletzt " + percent(recent) + ".";
    }

    private static String percent(double fraction) {
        return Math.round(fraction * 100) + " %";
    }
}
