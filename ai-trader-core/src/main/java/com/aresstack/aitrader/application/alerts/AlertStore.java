package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertHit;
import com.aresstack.aitrader.domain.alerts.AlertMemory;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Keeps the alarms over a restart. */
public interface AlertStore {
    /** One alarm as it is written down: the condition as the name of its kind and its settings. */
    record Stored(String id, Instrument instrument, Listing listing, String kind, Map<String, String> settings, String note, String by,
                  String key, boolean repeating, Instant until, boolean on, boolean proposed, Instant created, BigDecimal createdPrice,
                  Map<String, String> memory, Instant watchedUntil, AlertHit last) {
        static Stored of(Alert alert) {
            return new Stored(alert.id(), alert.instrument(), alert.listing(), alert.condition().kind(), alert.condition().settings(),
                    alert.note(), alert.by(), alert.key(), alert.repeating(), alert.until(), alert.on(), alert.proposed(), alert.created(),
                    alert.createdPrice(), alert.memory().values(), alert.watchedUntil(), alert.last());
        }

        Alert alert(AlertKinds kinds) {
            return new Alert(id, instrument, listing, kinds.restore(kind, settings), note, by, key, repeating, until, on, proposed, created,
                    createdPrice, new AlertMemory(memory), watchedUntil, last);
        }
    }

    /** What was saved last; empty when there is nothing or it cannot be read. */
    List<Stored> load();

    void save(List<Stored> alerts);

    /** Keeps nothing, for tests. */
    static AlertStore none() {
        return new AlertStore() {
            @Override public List<Stored> load() {
                return List.of();
            }

            @Override public void save(List<Stored> alerts) {
            }
        };
    }
}
