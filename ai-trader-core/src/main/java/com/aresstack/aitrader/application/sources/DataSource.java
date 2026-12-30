package com.aresstack.aitrader.application.sources;

import java.util.Objects;

/**
 * One provider of outside data as the user knows it. A provider may deliver several things, e.g. news and
 * ratings; each of them is a part of its {@link SourceStatus}.
 *
 * @param id       short and stable, e.g. {@code "finnhub"}
 * @param name     name the user reads
 * @param delivers what the program gets from it, in one line
 * @param terms    cost, limits and conditions as far as known
 */
public record DataSource(String id, String name, Group group, String delivers, String terms) {
    /** What a provider is mainly for; the order in which the list shows them. */
    public enum Group {
        PRICES("Kurse"), COMPANY("Unternehmen"), NEWS("Nachrichten"), RATES("Zinsen"), CALENDAR("Termine"), READING("Artikel");

        private final String label;

        Group(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public DataSource {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(group, "group");
        name = name == null || name.isBlank() ? id : name;
        delivers = delivers == null ? "" : delivers;
        terms = terms == null ? "" : terms;
    }
}
