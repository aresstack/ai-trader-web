package com.aresstack.aitrader.application.trading.position;

import com.aresstack.aitrader.application.ValueAccountPositions;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.aresstack.aitrader.domain.PositionValuation;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** What lies in the chosen depot of the bank, valued as the depot window values it. The depot is kept in euros. */
public final class BankPositions implements PositionSource {
    private static final String CURRENCY = "EUR";
    private static final Set<OrderLifecycleStatus> WAITING = EnumSet.of(OrderLifecycleStatus.ACTIVE, OrderLifecycleStatus.ACCEPTED, OrderLifecycleStatus.UNTRIGGERED);
    /** Name and venues of a security hardly ever change, but every question for them may go to the bank. */
    private static final Duration KNOWN = Duration.ofHours(6), MISSING = Duration.ofMinutes(1);

    private record Paper(Instrument instrument, List<Listing> listings, Instant until) {
    }

    private final TradingData data;
    private final CostPlanning costs;
    private final Supplier<? extends Collection<BrokerOrder>> orders;
    private final ListingPreference venues;
    private final Supplier<CurrencyRates> rates;
    private final Clock clock;
    private final Map<String, Paper> papers = new ConcurrentHashMap<>();

    /** @param orders the user's own orders at the bank, as far as they are known */
    public BankPositions(TradingData data, CostPlanning costs, Supplier<? extends Collection<BrokerOrder>> orders, ListingPreference venues,
                         Supplier<CurrencyRates> rates, Clock clock) {
        this.data = Objects.requireNonNull(data, "data");
        this.costs = Objects.requireNonNull(costs, "costs");
        this.orders = Objects.requireNonNull(orders, "orders");
        this.venues = Objects.requireNonNull(venues, "venues");
        this.rates = Objects.requireNonNull(rates, "rates");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override public List<OwnPosition> read() {
        return read(any -> true);
    }

    @Override public List<OwnPosition> read(Predicate<InstrumentRef> wanted) {
        AccountState account = data.account();
        if (!known(account)) return List.of();
        List<OwnPosition> all = new ArrayList<>();
        for (AccountPosition position : account.positions()) {
            boolean held = position.instrumentId() != null && !position.instrumentId().isBlank() && position.quantity() != null && position.quantity().signum() > 0;
            if (held && wanted.test(reference(position.instrumentId()))) all.add(position(account, position));
        }
        return all;
    }

    /** All that a depot says about what lies in it. */
    private static InstrumentRef reference(String id) {
        return new InstrumentRef(id, "", Isin.valid(id) ? id : "", "");
    }

    @Override public boolean known() {
        return known(data.account());
    }

    private static boolean known(AccountState account) {
        return account != null && account.account() != null && account.positionsKnown();
    }

    @Override public Subscription onChange(Runnable listener) {
        return data.followAccount(state -> listener.run());
    }

    private OwnPosition position(AccountState account, AccountPosition position) {
        String id = position.instrumentId();
        Paper paper = paper(id);
        Instrument instrument = paper.instrument();
        List<Listing> listings = paper.listings();
        // A sale that waits at the bank says where the user wants to get out, and at which venue.
        BrokerOrder stop = sale(id, order -> order.stop() != null), target = sale(id, order -> order.stop() == null && order.limit() != null);
        String exchange = stop != null ? stop.exchangeId() : target != null ? target.exchangeId() : null;
        Listing listing = listings.stream().filter(one -> one.exchangeId().equals(exchange)).findFirst().or(() -> venues.choose(instrument, listings)).orElse(null);
        QuoteSnapshot quote = listing == null ? null : data.quote(listing);
        Sourced<BigDecimal> now = quote == null ? null : price(quote.bid()).isPresent() ? quote.bid() : quote.last();
        BigDecimal price = now == null ? null : price(now).orElse(null);
        PositionValuation value = new ValueAccountPositions(rates.get()).value(position, CURRENCY, instrument, listing, price == null ? null : snapshot(listing, now), clock.instant());
        BigDecimal cost = position.averageCost() == null || position.averageCost().signum() <= 0 ? null : position.averageCost();
        boolean sameCurrency = listing != null && listing.currency().equalsIgnoreCase(CURRENCY);
        // Without a quote the bank still says what the pieces are worth.
        if (price == null && value.marketValue() != null && (listing == null || sameCurrency)) price = value.marketValue().divide(position.quantity(), MathContext.DECIMAL32);
        return new OwnPosition(null, "", instrument, listing, position.quantity(), costs.holdings(account, id).free().orElse(null), cost, CURRENCY,
                sameCurrency ? cost : null, price, value.marketValue(), value.unrealisedProfit(), value.unrealisedProfitPercent() == null ? null : value.unrealisedProfitPercent().doubleValue(),
                placed(stop, listing, BrokerOrder::stop), placed(target, listing, BrokerOrder::limit), null);
    }

    private Paper paper(String id) {
        Instant now = clock.instant();
        Paper known = papers.get(id);
        if (known != null && known.until().isAfter(now)) return known;
        InstrumentRef reference = reference(id);
        Optional<Instrument> found = data.instrument(reference);
        List<Listing> listings = found.map(InstrumentRef::of).map(data::listings).orElse(List.of());
        // What was known before is better than nothing while the bank does not answer.
        Paper paper = found.isEmpty() && known != null ? new Paper(known.instrument(), known.listings(), now.plus(MISSING))
                : new Paper(found.orElseGet(() -> ProductLinks.instrument(reference)), listings, now.plus(listings.isEmpty() ? MISSING : KNOWN));
        papers.put(id, paper);
        return paper;
    }

    /** The price of an order counts only in the currency of the venue it waits at. */
    private static BigDecimal placed(BrokerOrder order, Listing listing, Function<BrokerOrder, BigDecimal> price) {
        return order == null || listing == null || !listing.exchangeId().equals(order.exchangeId()) ? null : price.apply(order);
    }

    /** The newest sale of a kind that waits; {@code null} for none. */
    private BrokerOrder sale(String id, Predicate<BrokerOrder> kind) {
        return orders.get().stream().filter(order -> id.equals(order.instrumentId()) && order.side() == OrderDraft.Side.SELL && WAITING.contains(order.status()) && kind.test(order))
                .max(Comparator.comparing(order -> order.created() == null ? Instant.EPOCH : order.created())).orElse(null);
    }

    private static Optional<BigDecimal> price(Sourced<BigDecimal> quoted) {
        return quoted.known().filter(price -> price.signum() > 0);
    }

    private MarketDataSnapshot snapshot(Listing listing, Sourced<BigDecimal> price) {
        return new MarketDataSnapshot(listing, "", Optional.of(new MarketDataSnapshot.Quote(price.value(), null, price.asOf())), null, null, null, null, null, null, null, clock.instant());
    }
}
