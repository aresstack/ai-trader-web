package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.application.finder.UnderlyingReader.Reading;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.currency.HomeCurrency;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Sourced;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.concurrent.ConcurrentHashMap;

/** Price and fluctuation of the underlyings that were looked for, kept for the next search on the same one. */
final class Markets {
    /** How long a price counts as the present one. */
    private static final Duration CURRENT = Duration.ofSeconds(20);
    /** The fluctuation of a quarter of a year hardly changes within a day. */
    private static final Duration FLUCTUATION = Duration.ofHours(12);

    /**
     * @param price       price in {@code currency}
     * @param currency    currency the levels of products on the underlying are written in
     * @param bidEuro     what one share brings in euro now; {@code null} without a current quote in euro
     * @param askEuro     what one share costs in euro now; {@code null} without a current quote in euro
     * @param fluctuation annual volatility of the last months as a fraction; empty when unknown
     */
    record Market(Sourced<BigDecimal> price, String currency, BigDecimal bidEuro, BigDecimal askEuro, OptionalDouble fluctuation, Instant at) {
    }

    /** Either what the past shows or what the warrants expect. */
    private record Fluctuation(OptionalDouble value, Instant at) {
    }

    private final UnderlyingReader reader;
    private final Clock clock;
    private final Map<String, Market> markets = new ConcurrentHashMap<>();
    private final Map<String, Fluctuation> fluctuations = new ConcurrentHashMap<>();
    private final Map<String, Fluctuation> expectations = new ConcurrentHashMap<>();

    Markets(UnderlyingReader reader, Clock clock) {
        this.reader = reader;
        this.clock = clock;
    }

    /** What was read last, if it is not older than that; asks nobody. */
    Optional<Market> remembered(Instrument underlying, Duration age) {
        return Optional.ofNullable(markets.get(key(underlying))).filter(market -> !older(market.at(), age));
    }

    /** The present price; empty while no venue delivers one. */
    Optional<Market> read(Instrument underlying) {
        Optional<Market> known = remembered(underlying, CURRENT);
        return known.isPresent() ? known : read(underlying, "");
    }

    /** The present price in the currency the products turned out to be written in. */
    Optional<Market> read(Instrument underlying, String currency) {
        return reader.read(underlying, currency).map(reading -> keep(underlying, reading));
    }

    /** The price the provider of the products names, for an underlying without another one. */
    Market stated(Instrument underlying, BigDecimal price, String currency) {
        String unit = currency.isBlank() ? HomeCurrency.of(underlying.isin()).orElse("EUR") : currency;
        return keep(underlying, new Reading(Sourced.of(price, clock.instant(), "comdirect", DataQuality.DELAYED), unit, null, null));
    }

    private Market keep(Instrument underlying, Reading reading) {
        Market market = new Market(reading.price(), reading.currency(), reading.bidEuro(), reading.askEuro(), fluctuation(underlying), clock.instant());
        markets.put(key(underlying), market);
        return market;
    }

    private OptionalDouble fluctuation(Instrument underlying) {
        Fluctuation known = fluctuations.get(key(underlying));
        if (known != null && !older(known.at(), known.value().isPresent() ? FLUCTUATION : CURRENT)) return known.value();
        OptionalDouble value = reader.fluctuation(underlying);
        fluctuations.put(key(underlying), new Fluctuation(value, clock.instant()));
        return value;
    }

    /** What the last search for warrants found the market to expect of an underlying, per year as a fraction; empty before. */
    OptionalDouble expected(Instrument underlying) {
        Fluctuation known = expectations.get(key(underlying));
        return known == null || older(known.at(), FLUCTUATION) ? OptionalDouble.empty() : known.value();
    }

    /** From now on everything about this underlying is worked out with it, so that no two windows say different things. */
    void expect(Instrument underlying, double volatility) {
        expectations.put(key(underlying), new Fluctuation(OptionalDouble.of(volatility), clock.instant()));
    }

    private boolean older(Instant at, Duration age) {
        return Duration.between(at, clock.instant()).abs().compareTo(age) > 0;
    }

    private static String key(Instrument instrument) {
        return instrument.isin().isBlank() ? instrument.id() : instrument.isin();
    }
}
