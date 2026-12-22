package com.aresstack.aitrader.domain.trading.marketdata;

import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.UnderlyingId;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * All sources of one underlying at one moment, rated and with the best one chosen per use.
 *
 * @param currency  the currency all normalized prices are in
 * @param ratings   every source that was asked, best first; unavailable ones last
 * @param selection the chosen source per use; a use without an acceptable source is missing
 * @param findings  remarks on the whole picture, e.g. a delayed source lagging behind current ones
 */
public record ConsolidatedPrice(UnderlyingId underlying, String name, String currency, Instant at, MarketPhase phase,
                                List<SourceRating> ratings, Map<PriceUse, SourceRating> selection, List<Finding> findings) {
    public static final String SOURCE_LAGGING = "QUOTE_SOURCE_LAGGING";
    public static final String NO_SOURCE = "QUOTE_NO_SOURCE";

    public ConsolidatedPrice {
        Objects.requireNonNull(underlying, "underlying");
        name = name == null ? "" : name;
        currency = currency == null ? "" : currency;
        Objects.requireNonNull(at, "at");
        phase = phase == null ? MarketPhase.UNKNOWN : phase;
        ratings = ratings == null ? List.of() : List.copyOf(ratings);
        EnumMap<PriceUse, SourceRating> chosen = new EnumMap<>(PriceUse.class);
        if (selection != null) chosen.putAll(selection);
        selection = Collections.unmodifiableMap(chosen);
        findings = findings == null ? List.of() : List.copyOf(findings);
    }

    public Optional<SourceRating> best(PriceUse use) {
        return Optional.ofNullable(selection.get(use));
    }

    /**
     * The chosen price for a use with its provenance. Only a tradable venue quote keeps its own
     * quality; an indication, a derived or a third-party value is handed on as
     * {@link DataQuality#MODEL}, so it can never confirm a signal as a broker price or carry a draft.
     */
    public Sourced<BigDecimal> price(PriceUse use) {
        SourceRating rating = selection.get(use);
        if (rating == null || rating.normalized().isEmpty()) {
            return Sourced.unavailable("", "Keine Quelle erfüllt die Anforderungen für " + use.label() + ".");
        }
        PriceCandidate candidate = rating.candidate();
        boolean broker = candidate.kind() == PriceKind.VENUE_QUOTE;
        DataQuality quality = broker ? rating.effectiveQuality() : DataQuality.MODEL;
        String note = broker ? candidate.note() : candidate.kind().label() + ", nicht handelbar"
                + (candidate.derivation().isEmpty() ? "" : ": " + candidate.derivation());
        return new Sourced<>(rating.normalized().get(), candidate.asOf(), candidate.sourceLabel(), quality, candidate.knownDelay(), note);
    }

    /** Whether an order decision may rest on this picture: a current tradable venue quote exists. */
    public boolean orderReady() {
        SourceRating rating = selection.get(PriceUse.ORDER);
        return rating != null && rating.candidate().tradable();
    }
}
