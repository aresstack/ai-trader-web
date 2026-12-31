package com.aresstack.aitrader.domain.evidence;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The circumstances a signal appeared in: where the share is at home, where the share itself was
 * heading and how the whole market was doing. Each part can be left open.
 */
public record Situation(Market market, Trend trend, Phase phase) {
    /** Every share, every day. */
    public static final Situation ANY = new Situation(Market.ANY, Trend.ANY, Phase.ANY);

    /** Home market of the share; the id is the one of the daily price store. */
    public enum Market {
        ANY("", "alle gemessenen Aktien"),
        US("us", "US-Aktien"),
        GERMANY("de", "deutsche Aktien"),
        /** The euro area without Germany: a share is counted once, at its first home. */
        EURO("eur", "Aktien aus dem übrigen Euroraum");

        private final String id;
        private final String label;

        Market(String id, String label) {
            this.id = id;
            this.label = label;
        }

        public String id() {
            return id;
        }

        public String label() {
            return label;
        }

        /** The market with this id; {@link #ANY} for an unknown one. */
        public static Market of(String id) {
            for (Market market : values()) if (market.id.equals(id)) return market;
            return ANY;
        }
    }

    /** Where the share itself was heading: its close against its rising or falling 200-day average. */
    public enum Trend {
        ANY("jeder Trend"),
        /** Close above the 200-day average, and the average rises. */
        UP("im Aufwärtstrend"),
        /** Neither. */
        SIDEWAYS("ohne klaren Trend"),
        /** Close below the 200-day average, and the average falls. */
        DOWN("im Abwärtstrend");

        private final String label;

        Trend(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** How the market as a whole was doing, by the same rule applied to the average of its shares. */
    public enum Phase {
        ANY("jede Marktphase"),
        RISING("bei steigendem Gesamtmarkt"),
        MIXED("bei unentschiedenem Gesamtmarkt"),
        FALLING("bei fallendem Gesamtmarkt");

        private final String label;

        Phase(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public Situation {
        market = Objects.requireNonNullElse(market, Market.ANY);
        trend = Objects.requireNonNullElse(trend, Trend.ANY);
        phase = Objects.requireNonNullElse(phase, Phase.ANY);
    }

    /**
     * This situation and then wider ones, down to {@link #ANY}. The market phase is given up first
     * and the trend of the share last, because the trend says most about a single share. The order
     * is fixed so that nobody picks the situation with the nicest result.
     */
    public List<Situation> widening() {
        LinkedHashSet<Situation> steps = new LinkedHashSet<>();
        steps.add(this);
        steps.add(new Situation(market, trend, Phase.ANY));
        steps.add(new Situation(Market.ANY, trend, Phase.ANY));
        steps.add(new Situation(market, Trend.ANY, Phase.ANY));
        steps.add(ANY);
        return List.copyOf(new ArrayList<>(steps));
    }

    /** Whether a share that is in the other situation is in this one too: whatever is left open here fits everything. */
    public boolean covers(Situation other) {
        return (market == Market.ANY || market == other.market) && (trend == Trend.ANY || trend == other.trend)
                && (phase == Phase.ANY || phase == other.phase);
    }

    /** E.g. "US-Aktien im Aufwärtstrend bei steigendem Gesamtmarkt". */
    public String text() {
        String days = days();
        return days.isEmpty() ? market.label() : market.label() + " " + days;
    }

    /** What it says about the days alone, whatever the shares: "im Aufwärtstrend bei steigendem Gesamtmarkt"; empty when it leaves both open. */
    public String days() {
        return Stream.of(trend == Trend.ANY ? "" : trend.label(), phase == Phase.ANY ? "" : phase.label()).filter(part -> !part.isEmpty()).collect(Collectors.joining(" "));
    }
}
