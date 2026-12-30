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

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** An analyst publishes a new rating or price target. */
public record AnalystCondition() implements AlertCondition {
    public static final String KIND = "analysts";

    @Override public String kind() {
        return KIND;
    }

    @Override public Map<String, String> settings() {
        return Map.of();
    }

    @Override public String text(Alert alert) {
        return "neue Analystenbewertung";
    }

    @Override public Set<AlertNeed> needs() {
        return Set.of(AlertNeed.happenings(Happening.ANALYSTS));
    }

    @Override public Finding check(Situation now) {
        NewOnes ratings = NewOnes.of(now, rating -> rating.source().equals(Happening.ANALYSTS) && rating.about(now.alert().instrument()));
        if (ratings.none()) return Finding.nothing(ratings.memory());
        return Finding.hit(new Finding.Hit(now.price().map(spot -> spot.price()).orElse(null), "neue Analystenbewertung",
                "hat eine neue Analystenbewertung: " + ratings.newest().title(), ratings.newest().title() + ratings.more(), ratings.newest().time()), ratings.memory());
    }

    /** "Analystenbewertung" in the list of kinds. */
    public static final class Kind implements AlertKind {
        @Override public String id() {
            return KIND;
        }

        @Override public String label() {
            return "Analystenbewertung";
        }

        @Override public String group() {
            return NEWS;
        }

        @Override public List<AlertField> fields() {
            return List.of();
        }

        @Override public boolean repeats() {
            return true;
        }

        @Override public Optional<String> unavailable(Instrument instrument) {
            return instrument.isIndex() ? Optional.of("Für einen Index gibt es keine Analystenbewertungen.")
                    : instrument.isin().isBlank() ? Optional.of("Ohne ISIN lassen sich keine Bewertungen finden.") : Optional.empty();
        }

        @Override public AlertCondition read(Map<String, String> settings) {
            return new AnalystCondition();
        }
    }
}
