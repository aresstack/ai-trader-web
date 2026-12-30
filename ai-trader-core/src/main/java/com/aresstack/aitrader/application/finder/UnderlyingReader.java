package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.currency.HomeCurrency;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Reads the price of a share or index in the currency its products are written in, and how much it
 * fluctuates. In the morning the home exchange of an American share only knows yesterday's close while
 * German venues trade; the newest price counts, converted where necessary. Blocks.
 */
final class UnderlyingReader {
    /** Venues asked for a price at most; every question to the broker takes a moment. */
    private static final int VENUES = 5;
    /** Calendar days of history, about a quarter of a year of trading. */
    private static final int HISTORY_DAYS = 100;
    private static final int FEWEST_RETURNS = 15;
    private static final double TRADING_DAYS = 252;

    /**
     * @param price    price in {@code currency}, with the venue as its source
     * @param currency currency the levels of products on this underlying are written in
     * @param bidEuro  what one share brings in euro now; {@code null} without a current quote in euro
     * @param askEuro  what one share costs in euro now; {@code null} without a current quote in euro
     */
    record Reading(Sourced<BigDecimal> price, String currency, BigDecimal bidEuro, BigDecimal askEuro) {
    }

    private record Candidate(Listing listing, String currency, BigDecimal price, BigDecimal bid, BigDecimal ask, boolean current, Instant asOf, Sourced<BigDecimal> origin) {
    }

    private final TradingData data;
    private final Supplier<CurrencyRates> rates;
    private final ListingPreference venues;
    private final Clock clock;

    UnderlyingReader(TradingData data, Supplier<CurrencyRates> rates, ListingPreference venues, Clock clock) {
        this.data = data;
        this.rates = rates;
        this.venues = venues;
        this.clock = clock;
    }

    /**
     * @param currency currency the products turned out to be written in; empty for that of the home market
     * @return empty while no venue delivers a price
     */
    Optional<Reading> read(Instrument underlying, String currency) {
        List<Listing> listings = data.listings(InstrumentRef.of(underlying));
        if (listings.isEmpty()) return Optional.empty();
        String wanted = currency.isBlank() ? homeCurrency(underlying, listings) : currency;
        Candidate best = null;
        Candidate euro = null;
        for (Listing listing : order(underlying, listings, wanted)) {
            Candidate candidate = candidate(listing, data.quote(listing));
            if (candidate == null) continue;
            if (candidate.current() && candidate.bid() != null && candidate.currency().equals("EUR") && euro == null) euro = candidate;
            if (convert(candidate.price(), candidate.currency(), wanted) != null && (best == null || better(candidate, best, wanted))) best = candidate;
            // A current price at home and one in euro say everything.
            if (best != null && best.current() && best.currency().equals(wanted) && (euro != null || wanted.equals("EUR"))) break;
        }
        if (best == null) return Optional.empty();
        BigDecimal price = convert(best.price(), best.currency(), wanted);
        Sourced<BigDecimal> sourced = new Sourced<>(price, best.asOf(), best.listing().venue(), best.origin().quality(), best.origin().delay(), best.origin().note());
        return Optional.of(new Reading(sourced, wanted, euro == null ? null : euro.bid(), euro == null ? null : euro.ask()));
    }

    /** How much the price fluctuated in the last months, per year as a fraction; empty without enough days. */
    OptionalDouble fluctuation(Instrument underlying) {
        List<Listing> listings = data.listings(InstrumentRef.of(underlying));
        if (listings.isEmpty()) return OptionalDouble.empty();
        String home = homeCurrency(underlying, listings);
        LocalDate from = LocalDate.now(clock).minusDays(HISTORY_DAYS);
        for (Listing listing : order(underlying, listings, home).stream().limit(2).toList()) {
            OptionalDouble found = fluctuation(data.bars(listing, new HistoryRequest(from, AggregationPeriod.ONE_DAY)).closedCandles());
            if (found.isPresent()) return found;
        }
        return OptionalDouble.empty();
    }

    static OptionalDouble fluctuation(List<Candle> days) {
        double sum = 0;
        int count = 0;
        for (int i = 1; i < days.size(); i++) {
            BigDecimal before = days.get(i - 1).close();
            BigDecimal after = days.get(i).close();
            if (before == null || after == null || before.signum() <= 0 || after.signum() <= 0) continue;
            double change = Math.log(after.doubleValue() / before.doubleValue());
            // A split nobody adjusted for is no fluctuation.
            if (Math.abs(change) > 0.6) continue;
            sum += change * change;
            count++;
        }
        return count < FEWEST_RETURNS ? OptionalDouble.empty() : OptionalDouble.of(Math.sqrt(sum / count * TRADING_DAYS));
    }

    /** Units of a currency for one euro; empty while no rate is known. */
    Optional<Sourced<BigDecimal>> perEuro(String currency) {
        if (currency.isBlank() || currency.equals("EUR")) return Optional.empty();
        Optional<ExchangeRate> rate = rates.get().rate("EUR", currency);
        if (rate.isPresent()) return rate.map(ExchangeRate::sourced);
        Sourced<BigDecimal> quoted = data.fxRate("EUR", currency);
        return quoted.known().filter(value -> value.signum() > 0).isPresent() ? Optional.of(quoted) : Optional.empty();
    }

    /** Waits a moment for a rate that is still being loaded; true when it can be used now. */
    boolean awaitRate(String currency, Duration patience) {
        long end = System.nanoTime() + patience.toNanos();
        while (!currency.equals("EUR") && perEuro(currency).isEmpty()) {
            if (System.nanoTime() >= end) return false;
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return true;
    }

    /** Why there is no rate, as a sentence for the user. */
    String missingRate(String currency) {
        return rates.get().missing("EUR", currency);
    }

    /** An amount in another currency; {@code null} while the rate is unknown. */
    BigDecimal convert(BigDecimal amount, String from, String to) {
        if (from.equals(to) || from.isBlank() || to.isBlank()) return amount;
        Optional<ExchangeRate> rate = rates.get().rate(from, to);
        if (rate.isPresent()) return rate.get().convert(amount).round(new MathContext(8));
        Optional<Sourced<BigDecimal>> out = perEuro(from);
        Optional<Sourced<BigDecimal>> in = perEuro(to);
        if (out.isEmpty() && !from.equals("EUR") || in.isEmpty() && !to.equals("EUR")) return null;
        BigDecimal euro = out.isEmpty() ? amount : amount.divide(out.get().value(), MathContext.DECIMAL64);
        return (in.isEmpty() ? euro : euro.multiply(in.get().value())).round(new MathContext(8));
    }

    /** The currency of the home exchange, in which strikes and barriers are written as a rule. */
    private static String homeCurrency(Instrument underlying, List<Listing> listings) {
        Set<String> traded = new LinkedHashSet<>();
        for (Listing listing : listings) unit(listing.currency()).ifPresent(traded::add);
        Optional<String> home = HomeCurrency.of(underlying.isin()).filter(traded::contains);
        if (home.isPresent()) return home.get();
        // Many American companies have their seat in Ireland, Switzerland or on an island.
        if (HomeCurrency.of(underlying.isin()).isEmpty() && traded.contains("USD")) return "USD";
        Optional<String> own = unit(underlying.currency()).filter(traded::contains);
        return own.or(() -> traded.contains("EUR") ? Optional.of("EUR") : traded.stream().findFirst())
                // Nobody trades an index: products on it pay one unit of its country's currency per point.
                .orElseGet(() -> underlying.isIndex() ? HomeCurrency.of(underlying.isin()).orElse("EUR") : "");
    }

    /** The home exchange, then the venue the user looks at, then the others; those in the wanted currency before the rest. */
    private List<Listing> order(Instrument underlying, List<Listing> listings, String wanted) {
        Map<String, Listing> order = new LinkedHashMap<>();
        HomeMarket home = wanted.equals("USD") ? HomeMarket.US : HomeMarket.GERMANY;
        home.choose(listings).ifPresent(listing -> order.put(listing.id().value(), listing));
        venues.choose(underlying, listings).ifPresent(listing -> order.putIfAbsent(listing.id().value(), listing));
        for (boolean same : new boolean[] {true, false}) {
            for (Listing listing : listings) {
                if (unit(listing.currency()).filter(wanted::equals).isPresent() == same) order.putIfAbsent(listing.id().value(), listing);
            }
        }
        return new ArrayList<>(order.values()).subList(0, Math.min(VENUES, order.size()));
    }

    private static Optional<String> unit(String written) {
        return CurrencyUnit.of(written).map(CurrencyUnit::currency);
    }

    private static Candidate candidate(Listing listing, QuoteSnapshot quote) {
        CurrencyUnit unit = CurrencyUnit.of(listing.currency()).orElse(new CurrencyUnit("", 1));
        BigDecimal bid = quote.bid().fresh().filter(value -> value.signum() > 0).map(value -> whole(value, unit)).orElse(null);
        BigDecimal ask = quote.ask().fresh().filter(value -> value.signum() > 0).map(value -> whole(value, unit)).orElse(null);
        if (bid != null && ask != null && ask.compareTo(bid) >= 0) {
            BigDecimal middle = bid.add(ask).divide(BigDecimal.valueOf(2), MathContext.DECIMAL64);
            return new Candidate(listing, unit.currency(), middle, bid, ask, true, quote.bid().asOf(), quote.bid());
        }
        return quote.last().known().filter(value -> value.signum() > 0)
                .map(value -> new Candidate(listing, unit.currency(), whole(value, unit), null, null, false, quote.last().asOf(), quote.last())).orElse(null);
    }

    private static BigDecimal whole(BigDecimal value, CurrencyUnit unit) {
        return unit.perUnit() == 1 ? value : value.divide(BigDecimal.valueOf(unit.perUnit()), MathContext.DECIMAL64);
    }

    private static boolean better(Candidate one, Candidate other, String wanted) {
        if (one.current() != other.current()) return one.current();
        boolean home = one.currency().equals(wanted);
        if (one.current()) return home && !other.currency().equals(wanted);
        if (one.asOf() == null || other.asOf() == null) return one.asOf() != null;
        return one.asOf().isAfter(other.asOf());
    }
}
