package com.aresstack.aitrader.domain.insight;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;

/**
 * One connection between a company and a country: where it sits, produces, sells or buys. A link always says what
 * kind of connection it is, where the statement comes from and who made it, because a seat read off the ISIN is
 * something else than a sales share from an annual report, and both are something else than a guess.
 *
 * @param subject      the security, as {@link Hypothesis.Security#subject()} names it
 * @param country      ISO 3166 alpha-2 code
 * @param sharePercent share of the company's sales, sites or purchases in that country in percent; null when unknown
 * @param note         what exactly is there, e.g. a plant or a customer group
 * @param source       where the statement comes from, e.g. an annual report with its year, or a web address
 * @param recordedAt   when it was entered
 */
public record CountryLink(String subject, String country, Kind kind, BigDecimal sharePercent, String note, String source,
                          Origin origin, Instant recordedAt) {
    public enum Kind {
        /** Legal seat as the ISIN's country code records it; says nothing about where business is done. */
        SEAT("Sitz laut ISIN"),
        /** The country the data provider's company profile states. */
        PROFILE("Land laut Unternehmensprofil"),
        /** A country the provider's company description names, without saying in what role. */
        MENTIONED("im Unternehmensprofil genannt"),
        SITE("Standort"),
        SALES("Absatzmarkt"),
        SUPPLY("Zulieferer"),
        OTHER("sonstiger Bezug");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        /** Kinds a person or an assistant may enter; the others are read off existing data. */
        public boolean entered() {
            return this == SITE || this == SALES || this == SUPPLY || this == OTHER;
        }
    }

    public enum Origin {
        /** Read off data the application already holds. */
        DERIVED("abgeleitet"),
        /** Entered by the user. */
        MANUAL("eingetragen"),
        /** Entered by an assistant; to be checked against its source. */
        MACHINE_SUGGESTED("Vorschlag der KI");

        private final String label;

        Origin(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public CountryLink {
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(recordedAt, "recordedAt");
        country = country == null ? "" : country.strip().toUpperCase(Locale.ROOT);
        if (!country.matches("[A-Z]{2}")) throw new IllegalArgumentException("Ländercode mit zwei Buchstaben erwartet, nicht „" + country + "“.");
        if (sharePercent != null && (sharePercent.signum() < 0 || sharePercent.compareTo(BigDecimal.valueOf(100)) > 0)) {
            throw new IllegalArgumentException("Ein Anteil liegt zwischen 0 und 100 Prozent.");
        }
        note = note == null ? "" : note.strip();
        source = source == null ? "" : source.strip();
        origin = origin == null ? Origin.MANUAL : origin;
    }

    /** Two links are the same statement when they connect the same company and country in the same way. */
    public boolean sameStatement(CountryLink other) {
        return subject.equals(other.subject) && country.equals(other.country) && kind == other.kind;
    }
}
