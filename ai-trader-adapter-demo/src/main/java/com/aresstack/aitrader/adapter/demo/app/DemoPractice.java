package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.practice.PracticeExit;
import com.aresstack.aitrader.application.practice.PracticeMarket;
import com.aresstack.aitrader.application.practice.PracticeStore;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.practice.PracticeAccount;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * The practice account the demo begins with: some weeks of trading, so the windows for positions,
 * orders, bookings and the course of the account have something to show at the first start.
 *
 * <p>The account is traded, not made up: a practice broker is led through the last weeks and buys and
 * sells at the prices the demo's charts show for those days, fees included. Everything adds up the
 * way it does for an account the user has traded himself.
 */
public final class DemoPractice {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    /** The hour of the day all of it happens at, shortly before the exchange closes. */
    private static final LocalTime HOUR = LocalTime.of(17, 0);

    /** @param tradingDaysAgo 1 is the last trading day before today */
    private record Deal(int tradingDaysAgo, OrderDraft.Side side, String instrument, int pieces) {
    }

    private static final List<Deal> DEALS = List.of(
            new Deal(28, OrderDraft.Side.BUY, "DEMO-G", 20), new Deal(26, OrderDraft.Side.BUY, "DEMO-I", 3),
            new Deal(24, OrderDraft.Side.BUY, "DEMO-DC1", 400), new Deal(21, OrderDraft.Side.BUY, "DEMO-J", 10),
            new Deal(15, OrderDraft.Side.SELL, "DEMO-G", 20), new Deal(13, OrderDraft.Side.SELL, "DEMO-I", 3),
            new Deal(11, OrderDraft.Side.BUY, "DEMO-US", 8), new Deal(6, OrderDraft.Side.SELL, "DEMO-DC1", 200));

    private DemoPractice() {
    }

    /** @param clock the demo's clock; the account ends on the last trading day before it */
    public static PracticeAccount account(Clock clock) {
        Past past = new Past(clock);
        PracticeStore store = PracticeStore.inMemory();
        past.go(29);
        try (PracticeBroker broker = new PracticeBroker(store, past, Runnable::run)) {
            AccountId account = broker.ownAccounts().getFirst();
            for (Deal deal : DEALS) {
                past.go(deal.tradingDaysAgo());
                Listing listing = past.listing(deal.instrument());
                broker.attach(past);
                broker.place(account, "demo-" + deal.tradingDaysAgo(), new OrderDraft(listing, deal.side(), OrderDraft.Type.MARKET,
                        BigDecimal.valueOf(deal.pieces()), null, null, null));
            }
            // A share that has fallen for days, bought with a stop and a target that both still wait.
            past.go(4);
            broker.attach(past);
            Listing fallen = past.listing(DemoPullback.INSTRUMENT_ID);
            BigDecimal entry = past.close(fallen);
            broker.place(account, "demo-4", new OrderDraft(fallen, OrderDraft.Side.BUY, OrderDraft.Type.MARKET, BigDecimal.valueOf(25), null, null, null),
                    new PracticeExit(share(entry, "0.88"), share(entry, "1.12")), "Idee: Rücksetzer");
            past.go(1);
            broker.attach(past);
            Listing wanted = past.listing("DEMO-B");
            broker.place(account, "demo-1", OrderDraft.builder(wanted, OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, BigDecimal.valueOf(15))
                    .limit(share(past.close(wanted), "0.95")).validity(OrderDraft.Validity.GOOD_TILL_CANCELLED).build());
        }
        return store.load().getFirst();
    }

    private static BigDecimal share(BigDecimal price, String factor) {
        return price.multiply(new BigDecimal(factor)).setScale(2, RoundingMode.HALF_UP);
    }

    /** The demo market of a day that is over: a clock that is set by hand, and the closing prices of that day. */
    private static final class Past extends Clock implements PracticeMarket {
        private static final TradingCalendar HOURS = TradingCalendar.weekdays(ZONE, LocalTime.of(8, 0), LocalTime.of(22, 0), null);

        private final DemoAppMarket market;
        private final DemoPast past;
        private Instant now;
        private int daysAgo;

        Past(Clock clock) {
            // A market of its own: the one of the demo broker answers only while it is connected.
            market = new DemoAppMarket(new DemoMarket(clock), clock);
            past = new DemoPast(market, clock);
        }

        void go(int tradingDaysAgo) {
            List<Candle> days = past.days(DemoMarket.UNDERLYING);
            now = day(days.get(Math.max(0, days.size() - tradingDaysAgo))).atTime(HOUR).atZone(ZONE).toInstant();
            daysAgo = tradingDaysAgo;
        }

        Listing listing(String instrumentId) {
            return past.listing(instrument(instrumentId).orElseThrow());
        }

        BigDecimal close(Listing listing) {
            LocalDate today = LocalDate.ofInstant(now, ZONE);
            return candles(listing).filter(candle -> !day(candle).isAfter(today)).reduce((first, second) -> second).orElseThrow().close();
        }

        private java.util.stream.Stream<Candle> candles(Listing listing) {
            return past.days(instrument(listing.instrumentId()).orElseThrow()).stream();
        }

        private static LocalDate day(Candle candle) {
            return LocalDate.ofInstant(candle.time(), ZONE);
        }

        // ── Clock ───────────────────────────────────────────────

        @Override public ZoneId getZone() { return ZONE; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }

        // ── Market ──────────────────────────────────────────────

        @Override public Optional<Instrument> instrument(String instrumentId) {
            return market.resolve(instrumentId);
        }

        @Override public QuoteSnapshot quote(Listing listing) {
            BigDecimal bid = close(listing), half = halfSpread(listing);
            return new QuoteSnapshot(listing, price(bid.subtract(half)), price(bid.add(half)), price(bid), null, null);
        }

        private BigDecimal halfSpread(Listing listing) {
            var today = market.load(listing);
            return today.bid().isEmpty() || today.ask().isEmpty() ? BigDecimal.ZERO
                    : today.ask().get().price().subtract(today.bid().get().price()).divide(BigDecimal.TWO, 4, RoundingMode.HALF_UP).stripTrailingZeros();
        }

        private Sourced<BigDecimal> price(BigDecimal value) {
            return Sourced.of(value, now, "Demo", DataQuality.LIVE);
        }

        @Override public Subscription follow(Listing listing, Consumer<QuoteSnapshot> onQuote) {
            onQuote.accept(quote(listing));
            return () -> { };
        }

        @Override public Optional<Candles> candles(Listing listing, Instant since, Instant until) {
            LocalDate last = LocalDate.ofInstant(until, ZONE);
            return Optional.of(new Candles(Duration.ofDays(1), candles(listing)
                    .filter(candle -> !candle.time().isBefore(since) && day(candle).isBefore(last)).toList()));
        }

        @Override public Optional<List<Candle>> days(Listing listing, LocalDate from) {
            LocalDate today = LocalDate.ofInstant(now, ZONE);
            return Optional.of(candles(listing).filter(candle -> !day(candle).isBefore(from) && day(candle).isBefore(today)).toList());
        }

        @Override public TradingCalendar calendar(String exchangeId) {
            return HOURS;
        }

        /** The dollar gained a little every day until yesterday, so the depot shows what an exchange rate does to a US share. */
        @Override public Optional<BigDecimal> perEuro(String currency) {
            if (!currency.equals("USD")) return Optional.empty();
            BigDecimal cheaper = BigDecimal.ONE.add(new BigDecimal("0.003").multiply(BigDecimal.valueOf(daysAgo - 1)));
            return Optional.of(new BigDecimal(TradingFixtures.USD_PER_EUR).multiply(cheaper).setScale(4, RoundingMode.HALF_UP));
        }

        /** The same figures as the demo's tariff, see {@link TradingFixtures}. */
        @Override public FeeQuote fee(FeeRequest request) {
            boolean product = request.productGroup().equals("WARRANT") || request.productGroup().equals("CERTIFICATE");
            boolean free = product && request.side() == OrderDraft.Side.SELL
                    && request.volume().amount().compareTo(new BigDecimal(TradingFixtures.FEE_THRESHOLD)) >= 0;
            String fee = free ? "0.00" : product ? TradingFixtures.SMALL_ORDER_FEE : TradingFixtures.SHARE_ORDER_FEE;
            return FeeQuote.estimated(new Money(new BigDecimal(fee), "EUR"), TradingFixtures.TARIFF_VERSION, "demo");
        }

        @Override public String feeGroup(Instrument instrument) {
            return ProductType.tariffGroupOf(instrument.type());
        }

        // The products of these weeks neither end nor pay; the running account looks their terms up itself.
        @Override public Optional<DerivativeTerms> terms(Instrument instrument) { return Optional.empty(); }
        @Override public Optional<Listing> underlying(DerivativeTerms terms) { return Optional.empty(); }
        @Override public Optional<BigDecimal> payout(DerivativeTerms terms, BigDecimal underlyingPrice) { return Optional.empty(); }
        @Override public List<Dividend> dividends(Instrument instrument, String currency, LocalDate after, LocalDate until) { return List.of(); }
    }
}
