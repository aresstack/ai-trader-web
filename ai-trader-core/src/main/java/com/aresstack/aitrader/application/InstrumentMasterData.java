package com.aresstack.aitrader.application;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Isin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Completes instrument master data (ISIN, WKN, security type, available venues) from the
 * broker's instrument details, keyed by the broker instrument id.
 *
 * <p>Instruments reach the workspace from many places that only know part of the master data:
 * older watchlist entries saved without ISIN, a chart opened from a bare listing, depot
 * positions or a restored perspective. Panels such as company data and analyst ratings need
 * the ISIN, so every selection passes through {@link #complete(Instrument)} once, independent of
 * the UI. Values already known are kept; only missing ones are filled. A failed or empty
 * lookup leaves the instrument as it is, so a chart still works without the details.
 */
public final class InstrumentMasterData {
    private static final int MAX_CACHED = 500;

    private final Function<String, Optional<Instrument>> details;
    private final Map<String, Instrument> resolved = new ConcurrentHashMap<>();

    public InstrumentMasterData(MarketOverview overview) {
        this(Objects.requireNonNull(overview, "overview")::instrument);
    }

    /** @param details broker instrument details by provider id; empty when unknown */
    public InstrumentMasterData(Function<String, Optional<Instrument>> details) {
        this.details = Objects.requireNonNull(details, "details");
    }

    /** Whether any field the information panels rely on is missing. */
    public static boolean incomplete(Instrument instrument) {
        return instrument != null && (instrument.isin().isBlank() || instrument.wkn().isBlank()
                || instrument.type().isBlank() || instrument.exchangeIds().size() < 2);
    }

    /** The instrument with missing master data filled in; the instrument itself when nothing can be added. */
    public Instrument complete(Instrument instrument) {
        if (instrument == null || instrument.id() == null || instrument.id().isBlank() || !incomplete(instrument)) {
            return instrument;
        }
        Instrument known = lookup(instrument.id()).orElse(null);
        Instrument merged = known == null ? instrument : merge(instrument, known);
        return merged.isin().isBlank() ? withIsinFromId(merged) : merged;
    }

    /**
     * The broker's instrument details carry no ISIN field (live PoC 2026-12-15); its instrument
     * id, however, is the ISIN for securities (legacy Pro-Trader: {@code Instrument.getISIN()}
     * returns the instrument id; observed ids such as {@code DE0005557508}). The id is taken as
     * ISIN only when it is a well-formed ISIN with a matching check digit; anything else stays
     * without ISIN rather than being guessed. The Informer reports an unknown security itself.
     */
    public static Instrument withIsinFromId(Instrument instrument) {
        if (!instrument.isin().isBlank() || !Isin.valid(instrument.id())) return instrument;
        return new Instrument(instrument.id(), instrument.name(), instrument.venue(), instrument.currency(),
                instrument.id().strip().toUpperCase(java.util.Locale.ROOT), instrument.wkn(), instrument.priceFactor(),
                instrument.exchangeIds(), instrument.symbol(), instrument.type(), instrument.issuer());
    }

    /** Broker details of one instrument id, remembered once found. */
    public Optional<Instrument> lookup(String instrumentId) {
        if (instrumentId == null || instrumentId.isBlank()) return Optional.empty();
        Instrument cached = resolved.get(instrumentId);
        if (cached != null) return Optional.of(cached);
        Optional<Instrument> found;
        try {
            found = details.apply(instrumentId);
        } catch (RuntimeException unavailable) {
            // Not connected or the provider failed: keep what the caller already knows.
            return Optional.empty();
        }
        if (found == null || found.isEmpty() || !instrumentId.equals(found.get().id())) return Optional.empty();
        if (resolved.size() >= MAX_CACHED) resolved.clear();
        resolved.put(instrumentId, found.get());
        return found;
    }

    /**
     * Fill the missing fields of {@code partial} from {@code known}. Values the caller already
     * knows win, except a name that only repeats the id; venues are the union in caller order.
     */
    public static Instrument merge(Instrument partial, Instrument known) {
        Objects.requireNonNull(partial, "partial");
        if (known == null || !partial.id().equals(known.id())) return partial;
        String name = partial.name() == null || partial.name().isBlank() || partial.name().equals(partial.id())
                ? or(known.name(), partial.name()) : partial.name();
        List<String> exchanges = new ArrayList<>(partial.exchangeIds());
        for (String exchange : known.exchangeIds()) if (!exchanges.contains(exchange)) exchanges.add(exchange);
        return new Instrument(partial.id(), name, or(partial.venue(), known.venue()),
                or(partial.currency(), known.currency()), or(partial.isin(), known.isin()).toUpperCase(),
                or(partial.wkn(), known.wkn()), partial.priceFactor() != null ? partial.priceFactor() : known.priceFactor(),
                exchanges, or(partial.symbol(), known.symbol()), or(partial.type(), known.type()),
                or(partial.issuer(), known.issuer()));
    }

    private static String or(String preferred, String fallback) {
        return preferred == null || preferred.isBlank() ? (fallback == null ? "" : fallback.strip()) : preferred.strip();
    }
}
