package com.aresstack.aitrader.domain.trading.marketdata;

import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * One source's price of an underlying, in the currency the source quotes it in.
 *
 * @param sourceId     stable key of the source within one consolidation, e.g. {@code venue:XETRA}
 * @param sourceLabel  what the user sees, e.g. "Xetra" or "Demo Emittent (Indikation)"
 * @param price        the underlying's price; for a venue quote the middle of bid and ask, or the last trade when a side is missing
 * @param bid          bid of a venue quote; {@code null} otherwise
 * @param ask          ask of a venue quote; {@code null} otherwise
 * @param asOf         price time at the source; {@code null} when the source states none
 * @param inputQuality freshness of what the price was read or calculated from: LIVE, DELAYED, STALE, FIXTURE …
 * @param knownDelay   delay the source states; {@code null} when it states none
 * @param tradable     whether the user can trade at this price; only a venue quote can be
 * @param via          the product the price was read from or calculated with; {@code null} for a direct quote
 * @param derivation   how the price came about, e.g. "250,00 EUR ÷ 0,01"; empty for a direct quote
 * @param verified     whether the reading rule (page label, product terms) is confirmed against the real source
 * @param note         remark of the source, e.g. why something is missing
 */
public record PriceCandidate(String sourceId, String sourceLabel, PriceKind kind, BigDecimal price, BigDecimal bid, BigDecimal ask,
                             String currency, Instant asOf, DataQuality inputQuality, Duration knownDelay, boolean tradable,
                             InstrumentRef via, String derivation, boolean verified, String note) {
    public PriceCandidate {
        Objects.requireNonNull(sourceId, "sourceId");
        sourceLabel = sourceLabel == null || sourceLabel.isBlank() ? sourceId : sourceLabel;
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(inputQuality, "inputQuality");
        currency = currency == null ? "" : currency.strip().toUpperCase(java.util.Locale.ROOT);
        derivation = derivation == null ? "" : derivation;
        note = note == null ? "" : note;
        if (tradable && !kind.canBeTradable()) {
            throw new IllegalArgumentException("Only a venue quote can be tradable, not: " + kind.label());
        }
        if (tradable && (bid == null || ask == null)) {
            throw new IllegalArgumentException("A tradable price needs both bid and ask.");
        }
        if (inputQuality == DataQuality.UNAVAILABLE && price != null) {
            throw new IllegalArgumentException("An unavailable candidate must not carry a price.");
        }
        if (inputQuality != DataQuality.UNAVAILABLE && price == null) {
            throw new IllegalArgumentException("A price is required unless the candidate is unavailable.");
        }
    }

    /** A source that was asked and delivered nothing, with the reason. */
    public static PriceCandidate unavailable(String sourceId, String sourceLabel, PriceKind kind, InstrumentRef via, String reason) {
        return new PriceCandidate(sourceId, sourceLabel, kind, null, null, null, "", null, DataQuality.UNAVAILABLE, null, false,
                via, "", true, reason);
    }

    public boolean available() {
        return price != null;
    }

    /** Age of the price at a moment; empty when the source states no time. */
    public Optional<Duration> age(Instant now) {
        if (asOf == null) return Optional.empty();
        Duration age = Duration.between(asOf, now);
        return Optional.of(age.isNegative() ? Duration.ZERO : age);
    }
}
