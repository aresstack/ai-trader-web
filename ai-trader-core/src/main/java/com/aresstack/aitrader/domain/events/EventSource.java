package com.aresstack.aitrader.domain.events;

import java.time.Instant;
import java.util.Objects;

/**
 * Where an event was read and when AiTrader came to know it. The time of knowledge is what a later
 * review compares against: a plan made before it could not have known the event.
 *
 * @param name       provider or import name, e.g. "comdirect", "Finviz", "Tabellenimport"
 * @param url        page or file the event was read from; empty when unknown
 * @param observedAt when AiTrader read it
 */
public record EventSource(String name, String url, Instant observedAt) {
    public EventSource {
        name = name == null || name.isBlank() ? "unbekannt" : name.strip();
        url = url == null ? "" : url.strip();
        Objects.requireNonNull(observedAt, "observedAt");
    }

    public static EventSource of(String name, Instant observedAt) {
        return new EventSource(name, "", observedAt);
    }
}
