package com.aresstack.aitrader.adapter.demo.trading;

import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.FifoLots;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.cost.BrokerOrderState;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeSchedule;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.plan.Direction;
import com.aresstack.aitrader.domain.trading.plan.Thesis;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The shared synthetic data of the trading system: one fixed clock, one underlying, one product
 * with a reference position, one tariff, and builders for bars and quotes. Every package tests
 * against these, so the same case means the same numbers everywhere. Nothing here describes a
 * real security, a real tariff or a real trade.
 *
 * <p>Reference position: {@value #REFERENCE_QUANTITY} pieces bought at 2.02 EUR (cost 2,020 EUR,
 * no purchase costs). Tariff: a sale of at least 1,000 EUR volume is free, a smaller one costs
 * 3.90 EUR. Halves of the position at 2.12 give 1,060 EUR and 50 EUR gross profit; the remainder
 * at 2.00 gives exactly 1,000 EUR, at 1.92 it gives 960 EUR and a total of zero before costs.
 */
public final class TradingFixtures {
    public static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    /** A Monday morning inside the session. */
    public static final Instant NOW = Instant.parse("2026-03-02T09:30:00Z");
    public static final String SOURCE = "Demo";
    public static final String BROKER = "demo-broker";
    public static final String VENUE = "DEMO-STU";
    public static final String ISSUER = "Demo Emittent";
    public static final String PRODUCT_GROUP = "WARRANT";
    /** What the fee rules of the demo cover: warrants and certificates alike. */
    public static final String PRODUCT_GROUPS = "WARRANT|CERTIFICATE";
    public static final String OTHER_ISSUERS = "Musterbank|Beispiel Securities";
    public static final String OTHER_ISSUER_FEE = "9.90";
    public static final AccountId ACCOUNT = new AccountId("DEMO-DEPOT-1");
    public static final AccountId OTHER_ACCOUNT = new AccountId("DEMO-DEPOT-2");

    public static final UnderlyingId UNDERLYING_ID = new UnderlyingId("DEMO-UL-A");
    public static final InstrumentRef UNDERLYING = new InstrumentRef("DEMO-A", "DEMOA1", "", "Demo Industrie AG");
    public static final InstrumentRef PRODUCT = new InstrumentRef("DEMO-DC1", "DEMO01", "", "Demo Discount-Call 1");
    /** A second product on the same underlying, for concentration checks. */
    public static final InstrumentRef SECOND_PRODUCT = new InstrumentRef("DEMO-DC2", "DEMO02", "", "Demo Discount-Call 2");
    public static final Listing UNDERLYING_LISTING = new Listing(new ListingId("DEMO-A.XETRA"), "DEMO-A", "XETRA", "Demo Xetra", "EUR", BigDecimal.ONE);
    public static final Listing PRODUCT_LISTING = new Listing(new ListingId("DEMO-DC1." + VENUE), "DEMO-DC1", VENUE, "Demo Stuttgart", "EUR", BigDecimal.ONE);

    public static final String REFERENCE_QUANTITY = "1000";
    public static final String REFERENCE_PRICE = "2.02";
    public static final String FEE_THRESHOLD = "1000";
    public static final String SMALL_ORDER_FEE = "3.90";
    /** Invented flat fees of the demo tariff for shares and funds; no real price list. */
    public static final String SHARE_GROUP = "SHARE";
    public static final String ETF_GROUP = "ETF";
    public static final String SHARE_ORDER_FEE = "4.90";
    public static final String ETF_ORDER_FEE = "1.90";
    /** The trade with a bank instead of at an exchange: shares cost a little less there, products bought for enough money nothing. */
    public static final String DIRECT_VENUE = "DEMO-LT";
    public static final String DIRECT_ORDER_FEE = "3.90";
    /** Exchanges in America, and what an order there costs more. */
    public static final String AMERICAN_VENUES = "NYSE|NASDAQ|DEMO-NYS";
    public static final String AMERICAN_ORDER_FEE = "12.90";
    public static final String TARIFF_VERSION = "demo-2026-01";
    public static final LocalDate TARIFF_FROM = LocalDate.of(2026, 1, 1);
    public static final LocalDate TARIFF_TO = LocalDate.of(2026, 3, 31);

    private TradingFixtures() {
    }

    public static Clock clock() {
        return Clock.fixed(NOW, ZONE);
    }

    public static BigDecimal n(String value) {
        return new BigDecimal(value);
    }

    public static TradingCalendar calendar() {
        return TradingCalendar.weekdays(ZONE, LocalTime.of(9, 0), LocalTime.of(17, 30), Set.of(LocalDate.of(2026, 4, 3)));
    }

    // ── Position and tariff ─────────────────────────────────────

    /** The one open lot of the reference position. */
    public static List<FifoLots.Lot> referenceLots() {
        FifoLots lots = new FifoLots();
        lots.buy("DEMO-BUY-1", NOW.minus(Duration.ofDays(3)), n(REFERENCE_QUANTITY), n(REFERENCE_QUANTITY).multiply(n(REFERENCE_PRICE)));
        return lots.openLots();
    }

    /**
     * Demo tariff valid from {@link #TARIFF_FROM} to {@link #TARIFF_TO} inclusive: selling the
     * demo issuer's products at the demo venue is free from 1,000 EUR volume and costs 3.90 EUR
     * below; buying costs 3.90 EUR flat. Partial fills are charged once per order.
     * Shares cost an invented 4.90 EUR and funds 1.90 EUR per order, buying or selling, at any
     * venue, so costs can be shown for the demo shares and demo funds too. At an American exchange a
     * share costs 12.90 EUR, in the trade with a bank 3.90 EUR; warrants and certificates bought there
     * are free from 1,000 EUR volume and cost 3.90 EUR otherwise.
     */
    public static FeeTariff tariff() {
        return tariff(VolumeOperator.GTE, true);
    }

    public static FeeTariff tariff(VolumeOperator operator, boolean verified) {
        FeeRule free = new FeeRule("sell-free", BROKER, "", VENUE, ISSUER, PRODUCT_GROUPS, OrderDraft.Side.SELL, null,
                TARIFF_FROM, TARIFF_TO, "EUR", n(FEE_THRESHOLD), operator, FeeRule.Basis.ORDER_VOLUME, FeeSchedule.free(),
                BigDecimal.ZERO, FeeRule.PartialFillPolicy.ONCE_PER_ORDER, "Demo-Preisverzeichnis", NOW.minus(Duration.ofDays(1)));
        FeeRule small = new FeeRule("sell-small", BROKER, "", VENUE, ISSUER, PRODUCT_GROUPS, OrderDraft.Side.SELL, null,
                TARIFF_FROM, TARIFF_TO, "EUR", null, null, FeeRule.Basis.ORDER_VOLUME, FeeSchedule.fixed(SMALL_ORDER_FEE),
                BigDecimal.ZERO, FeeRule.PartialFillPolicy.ONCE_PER_ORDER, "Demo-Preisverzeichnis", NOW.minus(Duration.ofDays(1)));
        FeeRule buy = new FeeRule("buy-flat", BROKER, "", VENUE, ISSUER, PRODUCT_GROUPS, OrderDraft.Side.BUY, null,
                TARIFF_FROM, TARIFF_TO, "EUR", null, null, FeeRule.Basis.ORDER_VOLUME, FeeSchedule.fixed(SMALL_ORDER_FEE),
                BigDecimal.ZERO, FeeRule.PartialFillPolicy.ONCE_PER_ORDER, "Demo-Preisverzeichnis", NOW.minus(Duration.ofDays(1)));
        return new FeeTariff(TARIFF_VERSION, ZONE, List.of(free, small, buy,
                elsewhere("other-buy", OrderDraft.Side.BUY), elsewhere("other-sell", OrderDraft.Side.SELL),
                anywhere("share-buy", SHARE_GROUP, OrderDraft.Side.BUY, SHARE_ORDER_FEE),
                anywhere("share-sell", SHARE_GROUP, OrderDraft.Side.SELL, SHARE_ORDER_FEE),
                anywhere("etf-buy", ETF_GROUP, OrderDraft.Side.BUY, ETF_ORDER_FEE),
                anywhere("etf-sell", ETF_GROUP, OrderDraft.Side.SELL, ETF_ORDER_FEE),
                at("direct-buy-free", DIRECT_VENUE, PRODUCT_GROUPS, OrderDraft.Side.BUY, FeeSchedule.free(), n(FEE_THRESHOLD)),
                at("direct-buy", DIRECT_VENUE, PRODUCT_GROUPS, OrderDraft.Side.BUY, FeeSchedule.fixed(DIRECT_ORDER_FEE), null),
                at("direct-sell", DIRECT_VENUE, PRODUCT_GROUPS, OrderDraft.Side.SELL, FeeSchedule.fixed(DIRECT_ORDER_FEE), null),
                at("direct-share-buy", DIRECT_VENUE, SHARE_GROUP, OrderDraft.Side.BUY, FeeSchedule.fixed(DIRECT_ORDER_FEE), null),
                at("direct-share-sell", DIRECT_VENUE, SHARE_GROUP, OrderDraft.Side.SELL, FeeSchedule.fixed(DIRECT_ORDER_FEE), null),
                at("america-buy", AMERICAN_VENUES, SHARE_GROUP, OrderDraft.Side.BUY, FeeSchedule.fixed(AMERICAN_ORDER_FEE), null),
                at("america-sell", AMERICAN_VENUES, SHARE_GROUP, OrderDraft.Side.SELL, FeeSchedule.fixed(AMERICAN_ORDER_FEE), null)),
                "Demo-Preisverzeichnis", verified);
    }

    /** An invented fee for one product group at one venue, whatever broker or issuer a request names; {@code from} is the least volume, or null. */
    private static FeeRule at(String id, String venue, String group, OrderDraft.Side side, FeeSchedule fee, BigDecimal from) {
        return new FeeRule(id, "", "", venue, "", group, side, null, TARIFF_FROM, TARIFF_TO, "EUR", from, from == null ? null : VolumeOperator.GTE,
                FeeRule.Basis.ORDER_VOLUME, fee, BigDecimal.ZERO, FeeRule.PartialFillPolicy.ONCE_PER_ORDER, "Demo-Preisverzeichnis",
                NOW.minus(Duration.ofDays(1)));
    }

    /** The invented fee for products of the demo's other issuers, which have no special offer with the broker. */
    private static FeeRule elsewhere(String id, OrderDraft.Side side) {
        return new FeeRule(id, BROKER, "", VENUE, OTHER_ISSUERS, PRODUCT_GROUPS, side, null,
                TARIFF_FROM, TARIFF_TO, "EUR", null, null, FeeRule.Basis.ORDER_VOLUME, FeeSchedule.fixed(OTHER_ISSUER_FEE),
                BigDecimal.ZERO, FeeRule.PartialFillPolicy.ONCE_PER_ORDER, "Demo-Preisverzeichnis", NOW.minus(Duration.ofDays(1)));
    }

    /** An invented flat fee per order for one product group, whatever broker, venue or issuer a request names. */
    private static FeeRule anywhere(String id, String group, OrderDraft.Side side, String fee) {
        return new FeeRule(id, "", "", "", "", group, side, null,
                TARIFF_FROM, TARIFF_TO, "EUR", null, null, FeeRule.Basis.ORDER_VOLUME, FeeSchedule.fixed(fee),
                BigDecimal.ZERO, FeeRule.PartialFillPolicy.ONCE_PER_ORDER, "Demo-Preisverzeichnis", NOW.minus(Duration.ofDays(1)));
    }

    /** Cent grid from zero. */
    public static PriceGrid centGrid() {
        return PriceGrid.uniform("0.01");
    }

    /** Tenth-of-a-cent grid below 1 EUR, cent grid from 1 EUR. */
    public static PriceGrid fineGrid() {
        return new PriceGrid(List.of(new PriceGrid.Step(BigDecimal.ZERO, n("0.001")), new PriceGrid.Step(BigDecimal.ONE, n("0.01"))));
    }

    /** A working sell order of the product as the broker would report it. */
    public static BrokerOrderState sellOrder(String id, String quantity, String executed, OrderLifecycleStatus status, boolean cancelRequested) {
        return new BrokerOrderState(id, PRODUCT.instrumentId(), OrderDraft.Side.SELL, n(quantity), n(executed), status, cancelRequested);
    }

    /** A working limit buy order of the given product, e.g. 150 pieces at 2.00 reserve 300 EUR. */
    public static BrokerOrderState buyOrder(String id, InstrumentRef product, String quantity, String limit) {
        return new BrokerOrderState(id, product.instrumentId(), OrderDraft.Side.BUY, n(quantity), BigDecimal.ZERO,
                OrderLifecycleStatus.ACTIVE, false, n(limit));
    }

    public static UnderlyingLink link(InstrumentRef product) {
        return UnderlyingLink.unique(product, UNDERLYING_ID, UNDERLYING, SOURCE);
    }

    // ── Quotes and bars ─────────────────────────────────────────

    public static Sourced<BigDecimal> price(String value) {
        return Sourced.of(n(value), NOW, SOURCE, DataQuality.FIXTURE);
    }

    public static QuoteSnapshot quote(Listing listing, String bid, String ask) {
        return new QuoteSnapshot(listing, price(bid), price(ask), price(bid), price("5000"), price("5000"));
    }

    /** A quote whose prices are known but no longer fresh. */
    public static QuoteSnapshot staleQuote(Listing listing, String bid, String ask) {
        return new QuoteSnapshot(listing, price(bid).withQuality(DataQuality.STALE), price(ask).withQuality(DataQuality.STALE),
                price(bid).withQuality(DataQuality.STALE), null, null);
    }

    /**
     * Finished candles from rows of open, high, low, close; volume 1,000 each.
     *
     * @param first start of the first candle; each next one starts one interval later
     */
    public static List<Candle> candles(Instant first, AggregationPeriod period, String[]... ohlc) {
        List<Candle> candles = new ArrayList<>();
        Duration step = BarSeries.nominal(period);
        for (int i = 0; i < ohlc.length; i++) {
            String[] row = ohlc[i];
            candles.add(new Candle(first.plus(step.multipliedBy(i)), n(row[0]), n(row[1]), n(row[2]), n(row[3]), 1000L));
        }
        return candles;
    }

    public static BarSeries series(Listing listing, AggregationPeriod period, List<Candle> candles) {
        return BarSeries.ofClosed(listing, period, ZONE, candles, SOURCE, DataQuality.FIXTURE, NOW);
    }

    /** Flat candles at one price, e.g. as warm-up before a pattern. */
    public static String[][] flat(int count, String price) {
        String[][] rows = new String[count][];
        for (int i = 0; i < count; i++) rows[i] = new String[] {price, price, price, price};
        return rows;
    }

    public static String[][] concat(String[][]... parts) {
        List<String[]> rows = new ArrayList<>();
        for (String[][] part : parts) rows.addAll(List.of(part));
        return rows.toArray(new String[0][]);
    }

    // ── Thesis and product terms ────────────────────────────────

    /** A long thesis on the demo underlying, noticed one hour before {@link #NOW}, deadline in 21 days. */
    public static Thesis thesis() {
        return new Thesis("Demo-Meldung: Auftragseingang unter Erwartung", NOW.minus(Duration.ofHours(2)), NOW.minus(Duration.ofHours(1)),
                "DEMO-N1", "Kursrückgang größer als die gemeldete Abweichung", "Auftragsbestand und Marge unverändert",
                "Prognose für das Gesamtjahr wird gesenkt", List.of("Branche insgesamt schwach"), Direction.LONG, n("5"), null,
                LocalDate.of(2026, 3, 23), "Seitwärts", 15, Thesis.Origin.MANUAL);
    }

    /**
     * A synthetic discount call on a USD underlying paying in EUR: strike 140, cap 165, ratio 0.1,
     * minimum payout 0.001 EUR. With 1.25 USD per EUR it pays 0.001 EUR at 140 USD, 0.80 EUR at
     * 150 USD and 2 EUR from 165 USD.
     */
    public static DerivativeTerms usdDiscountCall() {
        return new DerivativeTerms(new InstrumentRef("DEMO-DCUSD", "DEMO03", "", "Demo Discount-Call USD"), ProductType.DISCOUNT_CALL,
                Optional.of(new UnderlyingId("DEMO-UL-US")), "USD", "EUR", n("140"), n("165"), null, n("0.1"),
                LocalDate.of(2026, 6, 19), LocalDate.of(2026, 6, 26), Money.eur("0.001"), false, false, ISSUER, Set.of(), SOURCE, NOW);
    }

    /** USD per EUR used with {@link #usdDiscountCall()}. */
    public static final String USD_PER_EUR = "1.25";

    /** A synthetic turbo long with barrier and strike at 90 on the demo underlying. */
    public static DerivativeTerms turboLong() {
        return new DerivativeTerms(new InstrumentRef("DEMO-TL1", "DEMO04", "", "Demo Turbo Long"), ProductType.TURBO_LONG,
                Optional.of(UNDERLYING_ID), "EUR", "EUR", n("90"), null, n("90"), n("0.1"), null, null, Money.eur("0.001"),
                false, false, ISSUER, Set.of(), SOURCE, NOW);
    }

    /**
     * The terms of the reference product as the demo product sheet states them: discount call on the
     * demo underlying, strike 78, cap 110, ratio 0.1. With the underlying at 100 and the product near
     * 2.10 it can be valued, unlike {@link #discountCall()}, whose highest payout of 2 EUR lies below
     * that quote and which serves the payout calculations only.
     */
    public static DerivativeTerms referenceTerms() {
        return new DerivativeTerms(PRODUCT, ProductType.DISCOUNT_CALL, Optional.of(UNDERLYING_ID), "EUR", "EUR", n("78"), n("110"),
                null, n("0.1"), LocalDate.of(2026, 6, 19), LocalDate.of(2026, 6, 26), Money.eur("0.001"), false, false, ISSUER,
                Set.of(), SOURCE, NOW);
    }

    /** A synthetic discount call without barrier on the demo underlying: strike 90, cap 110, ratio 0.1. */
    public static DerivativeTerms discountCall() {
        return new DerivativeTerms(PRODUCT, ProductType.DISCOUNT_CALL, Optional.of(UNDERLYING_ID), "EUR", "EUR", n("90"), n("110"),
                null, n("0.1"), LocalDate.of(2026, 6, 19), LocalDate.of(2026, 6, 26), Money.eur("0.001"), false, false, ISSUER,
                Set.of(), SOURCE, NOW);
    }
}
