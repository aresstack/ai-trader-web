package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.InstrumentMasterData;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.today.Kept;
import com.aresstack.aitrader.application.trading.data.FxPairLookup;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;

/** The broker's securities the cards need, each looked up once in the background and kept for the session. */
public final class TodayInstruments {
    /** How long a security stays as it was found; its venues hardly ever change. */
    private static final Duration KEEP = Duration.ofHours(12);
    private static final Duration RETRY = Duration.ofSeconds(40);
    /** So many venues are asked for a price before the first one is taken. */
    private static final int VENUES_ASKED = 6;

    /** @param listing the venue its price is taken from */
    public record Found(Instrument instrument, Listing listing) {
    }

    private final MarketOverview market;
    private final ListingPreference preference;
    private final Executor worker;
    private final LongSupplier nanos;
    private final Map<String, Kept<Found>> known = new ConcurrentHashMap<>();

    public TodayInstruments(MarketOverview market, ListingPreference preference, Executor worker, LongSupplier nanos) {
        this.market = Objects.requireNonNull(market, "market");
        this.preference = preference == null ? ListingPreference.first() : preference;
        this.worker = Objects.requireNonNull(worker, "worker");
        this.nanos = Objects.requireNonNull(nanos, "nanos");
    }

    /**
     * The first of these identifiers the broker knows. An identifier is an ISIN, a securities number or an id of the
     * broker, and only the very security it names counts: a search for "DAX" also answers with certificates.
     */
    public Kept<Found> byIds(List<String> identifiers) {
        return kept(String.join("|", identifiers), () -> {
            RuntimeException failure = null;
            for (String identifier : identifiers) {
                try {
                    Optional<Instrument> instrument = named(identifier);
                    if (instrument.isPresent()) return found(instrument.get(), market.listings(instrument.get()));
                } catch (RuntimeException unavailable) {
                    failure = unavailable;
                }
            }
            throw failure == null ? new IllegalStateException("Nicht im Angebot des Brokers") : failure;
        });
    }

    /** A pair of currencies, e.g. EUR and USD. */
    public Kept<Found> pair(String base, String quote) {
        return kept(base + "/" + quote, () -> {
            List<Listing> listings = FxPairLookup.look(market::search, market::listings, base, quote).listings();
            if (listings.isEmpty()) throw new IllegalStateException("Nicht im Angebot des Brokers");
            Listing quoted = quoted(listings);
            Instrument instrument = market.instrument(quoted.instrumentId()).orElseGet(() -> named(quoted, base + "/" + quote, "", ""));
            return new Found(instrument, quoted);
        });
    }

    /** Asks again for what was not found before: without a login the broker knows no security at all. */
    public void lookAgain() {
        known.values().stream().filter(found -> !found.known()).forEach(Kept::expire);
    }

    private Kept<Found> kept(String key, Callable<Found> look) {
        return known.computeIfAbsent(key, ignored -> new Kept<>(worker, nanos, KEEP, RETRY, look));
    }

    private Optional<Instrument> named(String identifier) {
        try {
            Optional<Instrument> direct = market.instrument(identifier).filter(candidate -> is(candidate, identifier));
            if (direct.isPresent()) return direct.map(InstrumentMasterData::withIsinFromId);
        } catch (RuntimeException unknownId) {
            // The id is no id of this broker: the search decides.
        }
        return market.findInstruments(identifier).instruments().stream().filter(candidate -> is(candidate, identifier))
                .findFirst().map(InstrumentMasterData::withIsinFromId);
    }

    private static boolean is(Instrument candidate, String identifier) {
        return identifier.equalsIgnoreCase(candidate.isin()) || identifier.equalsIgnoreCase(candidate.wkn()) || identifier.equalsIgnoreCase(candidate.id());
    }

    private Found found(Instrument instrument, List<Listing> listings) {
        if (listings.isEmpty()) throw new IllegalStateException("Kein Handelsplatz");
        return new Found(instrument, preference.choose(instrument, listings).orElseGet(() -> quoted(listings)));
    }

    /** The first venue that has a price; the first one at all when none has. */
    private Listing quoted(List<Listing> listings) {
        if (listings.size() == 1) return listings.get(0);
        for (Listing listing : listings.subList(0, Math.min(listings.size(), VENUES_ASKED))) {
            try {
                if (TodayQuotes.price(market.marketData(listing)).isPresent()) return listing;
            } catch (RuntimeException unavailable) {
                // The next venue may answer.
            }
        }
        return listings.get(0);
    }

    /** A security of which only its venue and its name are known; the window that opens it completes the rest. */
    public static Instrument named(Listing listing, String name, String isin, String wkn) {
        return new Instrument(listing.instrumentId(), name == null || name.isBlank() ? listing.instrumentId() : name, listing.venue(),
                listing.currency(), isin == null ? "" : isin, wkn == null ? "" : wkn, listing.priceFactor(), List.of(listing.exchangeId()));
    }
}
