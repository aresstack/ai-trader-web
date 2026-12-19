package com.aresstack.aitrader.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable snapshot of a security's profile, fundamental figures and dividends as collected
 * from one source at one time. Snapshots are appended to a history, never merged, so older
 * estimates stay comparable with what actually happened.
 *
 * @param isin          the security
 * @param availability  whether the provider's fundamentals section could be read
 * @param authenticated true when an authorised customer session was used for the collection
 * @param forecast      availability of the provider's forecast section (customer-only at some providers)
 * @param sections      provider tables kept verbatim, e.g. forecast tables AiTrader does not interpret
 * @param error         failure text when the availability is {@link DataAvailability#ERROR}
 */
public record SecurityFundamentals(String isin, String wkn, String name, Instant collectedAt, String source, String sourceUrl,
                                   DataAvailability availability, boolean authenticated, CompanyProfile profile,
                                   List<FundamentalFigure> figures, List<DividendRecord> dividends,
                                   DataAvailability forecast, List<InfoSection> sections, String error) {
    /** Without forecast information and extra sections. */
    public SecurityFundamentals(String isin, String wkn, String name, Instant collectedAt, String source, String sourceUrl,
                                DataAvailability availability, boolean authenticated, CompanyProfile profile,
                                List<FundamentalFigure> figures, List<DividendRecord> dividends, String error) {
        this(isin, wkn, name, collectedAt, source, sourceUrl, availability, authenticated, profile, figures, dividends,
                DataAvailability.UNAVAILABLE, List.of(), error);
    }

    public SecurityFundamentals {
        Objects.requireNonNull(isin, "isin");
        wkn = wkn == null ? "" : wkn;
        name = name == null ? "" : name;
        Objects.requireNonNull(collectedAt, "collectedAt");
        source = source == null ? "" : source;
        sourceUrl = sourceUrl == null ? "" : sourceUrl;
        availability = availability == null ? DataAvailability.UNAVAILABLE : availability;
        profile = profile == null ? CompanyProfile.empty() : profile;
        figures = figures == null ? List.of() : List.copyOf(figures);
        dividends = dividends == null ? List.of() : List.copyOf(dividends);
        forecast = forecast == null ? DataAvailability.UNAVAILABLE : forecast;
        sections = sections == null ? List.of() : List.copyOf(sections);
    }

    public boolean available() {
        return availability == DataAvailability.AVAILABLE;
    }

    /** Row labels in the provider's order. */
    public List<String> labels() {
        return new ArrayList<>(figures.stream().map(FundamentalFigure::label).collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new)));
    }

    /** Column periods in the provider's order. */
    public List<String> periods() {
        return new ArrayList<>(figures.stream().map(FundamentalFigure::period).collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new)));
    }

    public Optional<FundamentalFigure> figure(String label, String period) {
        return figures.stream().filter(figure -> figure.label().equals(label) && figure.period().equals(period)).findFirst();
    }

    /** Figures of one label across periods, oldest first as the provider lists them. */
    public List<FundamentalFigure> series(String label) {
        return figures.stream().filter(figure -> figure.label().equals(label)).toList();
    }
}
