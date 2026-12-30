package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * Immutable state of all venues of one instrument at one moment, in the provider's listing order.
 * Sorting and best-price marks never mix currencies.
 */
public record ExchangeBoard(Instrument instrument, List<VenueQuote> rows, Instant asOf) {
    public ExchangeBoard {
        Objects.requireNonNull(instrument, "instrument");
        rows = List.copyOf(rows);
        Objects.requireNonNull(asOf, "asOf");
    }

    public Optional<VenueQuote> row(ListingId id) {
        return rows.stream().filter(row -> row.listing().id().equals(id)).findFirst();
    }

    /** After asking again: a venue that has not answered yet keeps what it said before, as outdated. */
    public ExchangeBoard over(ExchangeBoard before) {
        return new ExchangeBoard(instrument, rows.stream().map(row -> row.freshness() != Freshness.WAITING ? row : before.row(row.listing().id())
                .filter(old -> old.snapshot().isPresent()).map(old -> new VenueQuote(old.listing(), old.snapshot(), Freshness.STALE, Optional.empty())).orElse(row)).toList(), asOf);
    }

    /** Whether every venue has answered, be it with an error. */
    public boolean complete() {
        return rows.stream().noneMatch(row -> row.freshness() == Freshness.WAITING);
    }

    /** Currencies of all listings, alphabetically; more than one means prices are not directly comparable. */
    public Set<String> currencies() {
        Set<String> result = new TreeSet<>();
        for (VenueQuote row : rows) if (!row.currency().isBlank()) result.add(row.currency());
        return result;
    }

    /** Filtered and sorted rows; venues without a value for the key always come last. */
    public List<VenueQuote> view(ExchangeFilter filter, ExchangeSort sort, boolean descending) {
        ExchangeFilter effective = filter == null ? ExchangeFilter.ALL : filter;
        return rows.stream().filter(effective::test).sorted(comparator(sort, descending)).toList();
    }

    /** Highest usable bid among the venues of this currency; empty with fewer than two quoted venues. */
    public Optional<VenueQuote> bestBid(String currency) {
        return best(currency, VenueQuote::bid, Comparator.naturalOrder());
    }

    /** Lowest usable ask among the venues of this currency; empty with fewer than two quoted venues. */
    public Optional<VenueQuote> bestAsk(String currency) {
        return best(currency, VenueQuote::ask, Comparator.reverseOrder());
    }

    public boolean isBestBid(VenueQuote row) {
        return bestBid(row.currency()).map(best -> best.listing().id().equals(row.listing().id())).orElse(false);
    }

    public boolean isBestAsk(VenueQuote row) {
        return bestAsk(row.currency()).map(best -> best.listing().id().equals(row.listing().id())).orElse(false);
    }

    private Optional<VenueQuote> best(String currency, Function<VenueQuote, Optional<Quote>> side,
                                      Comparator<BigDecimal> better) {
        List<VenueQuote> quoted = rows.stream()
                .filter(row -> row.currency().equalsIgnoreCase(currency == null ? "" : currency))
                .filter(row -> row.freshness().usable())
                .filter(row -> side.apply(row).isPresent()).toList();
        if (quoted.size() < 2) return Optional.empty();
        return quoted.stream().max(Comparator.comparing(row -> side.apply(row).orElseThrow().price(), better));
    }

    static Comparator<VenueQuote> comparator(ExchangeSort sort, boolean descending) {
        ExchangeSort key = sort == null ? ExchangeSort.VENUE : sort;
        Comparator<VenueQuote> byVenue = Comparator.comparing(row -> row.venue().toLowerCase(Locale.ROOT));
        Comparator<VenueQuote> byCurrency = Comparator.comparing(row -> row.currency().toUpperCase(Locale.ROOT));
        Comparator<VenueQuote> primary = switch (key) {
            case VENUE -> direction(byVenue, descending);
            case CURRENCY -> direction(byCurrency, descending).thenComparing(byVenue);
            case FRESHNESS -> direction(Comparator.<VenueQuote, Freshness>comparing(VenueQuote::freshness)
                    .thenComparing(VenueQuote::quoteTime, emptyLast(Comparator.<Instant>reverseOrder())), descending);
            case BID -> byPrice(row -> row.bid().map(Quote::price), descending);
            case ASK -> byPrice(row -> row.ask().map(Quote::price), descending);
            case LAST -> byPrice(row -> row.last().map(Quote::price), descending);
            case SPREAD -> byPrice(VenueQuote::spread, descending);
            case SPREAD_PERCENT -> Comparator.comparing(VenueQuote::spreadPercent,
                    emptyLast(direction(Comparator.<BigDecimal>naturalOrder(), descending)));
        };
        Comparator<VenueQuote> ordered = key.currencyBound() ? byCurrency.thenComparing(primary) : primary;
        return ordered.thenComparing(byVenue).thenComparing(row -> row.listing().id().value());
    }

    private static Comparator<VenueQuote> byPrice(Function<VenueQuote, Optional<BigDecimal>> value, boolean descending) {
        return Comparator.comparing(value, emptyLast(direction(Comparator.<BigDecimal>naturalOrder(), descending)));
    }

    private static <T> Comparator<T> direction(Comparator<T> comparator, boolean descending) {
        return descending ? comparator.reversed() : comparator;
    }

    /** Missing values sort last in both directions. */
    private static <T> Comparator<Optional<T>> emptyLast(Comparator<T> comparator) {
        return (left, right) -> {
            if (left.isEmpty() && right.isEmpty()) return 0;
            if (left.isEmpty()) return 1;
            if (right.isEmpty()) return -1;
            return comparator.compare(left.get(), right.get());
        };
    }
}
