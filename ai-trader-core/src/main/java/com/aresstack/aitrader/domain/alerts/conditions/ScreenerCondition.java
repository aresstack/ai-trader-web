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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * A saved screener finds a security it had not found before.
 *
 * @param profile id of the saved screener
 * @param name    its name when the alarm was set
 */
public record ScreenerCondition(String profile, String name) implements AlertCondition {
    public static final String KIND = "screener";
    /** Name of the detail that holds the id of the saved screener. */
    public static final String PROFILE = "profile";

    public ScreenerCondition {
        if (profile == null || profile.isBlank()) throw new IllegalArgumentException("Es ist kein gespeicherter Screener ausgewählt.");
        name = name == null || name.isBlank() ? profile : name;
    }

    @Override public String kind() {
        return KIND;
    }

    @Override public Map<String, String> settings() {
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put(PROFILE, profile);
        settings.put("name", name);
        return settings;
    }

    @Override public String text(Alert alert) {
        return "neuer Treffer im Screener „" + name + "“";
    }

    @Override public Set<AlertNeed> needs() {
        return Set.of(AlertNeed.happenings(Happening.SCREENER));
    }

    @Override public Finding check(Situation now) {
        NewOnes hits = NewOnes.of(now, hit -> hit.source().equals(Happening.SCREENER) && profile.equals(hit.detail(PROFILE)));
        if (hits.none()) return Finding.nothing(hits.memory());
        List<String> names = hits.found().stream().map(Happening::title).limit(4).toList();
        String list = String.join(", ", names) + (hits.found().size() > names.size() ? " und " + (hits.found().size() - names.size()) + " weitere" : "");
        return Finding.hit(new Finding.Hit(null, "Screener „" + name + "“ hat neue Treffer",
                "Der Screener " + name + " hat neue Treffer: " + list, list), hits.memory());
    }

    /** "Neuer Treffer im Screener" in the list of kinds. */
    public static final class Kind implements AlertKind {
        private final Supplier<List<AlertField.Choice>> profiles;

        /** @param profiles the saved screeners, asked for every time */
        public Kind(Supplier<List<AlertField.Choice>> profiles) {
            this.profiles = profiles;
        }

        @Override public String id() {
            return KIND;
        }

        @Override public String label() {
            return "Treffer im Screener";
        }

        @Override public String group() {
            return NEWS;
        }

        @Override public List<AlertField> fields() {
            List<AlertField.Choice> saved = profiles.get();
            return List.of(AlertField.choice(PROFILE, "", saved.isEmpty() ? "" : saved.getFirst().value(), saved.toArray(AlertField.Choice[]::new)));
        }

        @Override public boolean needsInstrument() {
            return false;
        }

        @Override public boolean takesInstrument() {
            return false;
        }

        @Override public Optional<String> unavailable(Instrument instrument) {
            return profiles.get().isEmpty() ? Optional.of("keine gespeicherte Suche") : Optional.empty();
        }

        @Override public boolean repeats() {
            return true;
        }

        @Override public AlertCondition read(Map<String, String> settings) {
            String profile = settings.getOrDefault(PROFILE, "");
            String name = settings.getOrDefault("name", "");
            if (name.isBlank()) name = profiles.get().stream().filter(saved -> saved.value().equals(profile)).map(AlertField.Choice::label).findFirst().orElse("");
            return new ScreenerCondition(profile, name);
        }
    }
}
