package com.aresstack.aitrader.domain.alerts.conditions;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertField;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import com.aresstack.aitrader.domain.alerts.AlertNeed;
import com.aresstack.aitrader.domain.alerts.Finding;
import com.aresstack.aitrader.domain.alerts.Happening;
import com.aresstack.aitrader.domain.alerts.Situation;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** A purchase or sale by the company's own people is reported. */
public record InsiderCondition(Trade trade) implements AlertCondition {
    public static final String KIND = "insider";
    /** Name of the detail a source sets to {@link #BUY} or {@link #SELL}. */
    public static final String SIDE = "side", BUY = "buy", SELL = "sell";

    public enum Trade {
        BUY("buy", "Kauf"), SELL("sell", "Verkauf"), ANY("any", "Kauf oder Verkauf");

        final String value;
        final String label;

        Trade(String value, String label) {
            this.value = value;
            this.label = label;
        }
    }

    public InsiderCondition {
        Objects.requireNonNull(trade, "trade");
    }

    @Override public String kind() {
        return KIND;
    }

    @Override public Map<String, String> settings() {
        return Map.of("side", trade.value);
    }

    @Override public String text(Alert alert) {
        return switch (trade) {
            case BUY -> "Insiderkauf";
            case SELL -> "Insiderverkauf";
            case ANY -> "Insidergeschäft";
        };
    }

    @Override public Set<AlertNeed> needs() {
        return Set.of(AlertNeed.happenings(Happening.INSIDER));
    }

    @Override public Finding check(Situation now) {
        NewOnes reports = NewOnes.of(now, report -> report.source().equals(Happening.INSIDER) && report.about(now.alert().instrument())
                && (trade == Trade.ANY ? List.of(BUY, SELL).contains(report.detail(SIDE)) : trade.value.equals(report.detail(SIDE))));
        if (reports.none()) return Finding.nothing(reports.memory());
        Happening newest = reports.newest();
        boolean bought = newest.detail(SIDE).equals(BUY);
        return Finding.hit(new Finding.Hit(now.price().map(spot -> spot.price()).orElse(null), bought ? "Insiderkauf" : "Insiderverkauf",
                bought ? "meldet einen Kauf durch die eigene Führung" : "meldet einen Verkauf durch die eigene Führung",
                newest.title() + reports.more(), reports.time()), reports.memory());
    }

    /** Which companies there are reports about. Answers at once. */
    @FunctionalInterface
    public interface Companies {
        /** Whether the source of the program can have anything about this security or the company behind it. */
        boolean reporting(Instrument instrument);
    }

    /** "Insidergeschäft" in the list of kinds. */
    public static final class Kind implements AlertKind {
        private final Companies companies;

        public Kind(Companies companies) {
            this.companies = Objects.requireNonNull(companies, "companies");
        }

        @Override public String id() {
            return KIND;
        }

        @Override public String label() {
            return "Insidergeschäft";
        }

        @Override public String group() {
            return NEWS;
        }

        @Override public List<AlertField> fields() {
            return List.of(AlertField.choice("side", "", Trade.BUY.value, Arrays.stream(Trade.values())
                    .map(trade -> AlertField.option(trade.value, trade.label)).toArray(AlertField.Choice[]::new)));
        }

        @Override public boolean repeats() {
            return true;
        }

        @Override public Optional<String> unavailable(Instrument instrument) {
            return instrument.isIndex() ? Optional.of("nicht bei einem Index")
                    : companies.reporting(instrument) ? Optional.empty() : Optional.of("nur bei US-Aktien");
        }

        @Override public AlertCondition read(Map<String, String> settings) {
            String side = settings.getOrDefault("side", "");
            return new InsiderCondition(side.equals("sell") ? Trade.SELL : side.equals("any") ? Trade.ANY : Trade.BUY);
        }
    }
}
