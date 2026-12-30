package com.aresstack.aitrader.domain.pullback;

import com.aresstack.aitrader.domain.events.MarketPhase;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * One piece of evidence for a reason: who reported what and when.
 *
 * @param id       stable key of the report, so that an answer can point to it
 * @param headline what was reported, in the words of the source
 * @param source   who reported it, e.g. "Reuters" or "SEC"
 * @param day      the day it belongs to
 * @param at       when it was published; null when the source only states the day
 * @param phase    part of the trading day, when the source states that instead of a time
 * @param url      where to read it; empty when there is no address
 * @param language language of the headline as a two-letter code; empty when unknown
 * @param certain  false when the report was only found through the company's name
 */
public record CauseReport(String id, String headline, String source, LocalDate day, Instant at, MarketPhase phase, String url, String language, boolean certain) {
    public CauseReport {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(day, "day");
        headline = headline == null ? "" : headline.strip();
        source = source == null || source.isBlank() ? "Quelle unbekannt" : source.strip();
        phase = phase == null ? MarketPhase.UNKNOWN : phase;
        url = url == null ? "" : url.strip();
        language = language == null ? "" : language.strip().toLowerCase(java.util.Locale.ROOT);
    }

    /** A report with its time of publication. */
    public static CauseReport at(String id, String headline, String source, Instant at, java.time.ZoneId zone, String url, String language, boolean certain) {
        return new CauseReport(id, headline, source, at.atZone(zone).toLocalDate(), at, MarketPhase.UNKNOWN, url, language, certain);
    }
}
