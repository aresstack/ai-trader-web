package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.cost.DirectTrading;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.currency.HomeCurrency;
import com.aresstack.aitrader.domain.trading.FifoLots;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.cost.SaleLeg;
import com.aresstack.aitrader.domain.trading.cost.SalePlan;
import com.aresstack.aitrader.domain.trading.cost.SalePlanRequest;
import com.aresstack.aitrader.domain.trading.data.Bar;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.history.VirtualFill;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * What a replay asks the data supply and the cost planning, and the rules by which a virtual
 * order fills. A buy fills at the first price after the signal was confirmed, a sale likewise;
 * a limit fills only where the data proves an executable bid. Everything else is indeterminate.
 */
final class ReplayMarket {
    static final String PRICE_FROM_BAR = "PRICE_FROM_BAR";
    static final String NO_FOLLOWING_PRICE = "NO_FOLLOWING_PRICE";
    static final String COVERAGE_MISSING = "MAE_MFE_NOT_COVERED";

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final TradingData data;
    private final CostPlanning costs;
    private final DerivativeAnalysis derivatives;
    private final CurrencyRates rates;
    private final Clock clock;

    ReplayMarket(TradingData data, CostPlanning costs, DerivativeAnalysis derivatives, CurrencyRates rates, Clock clock) {
        this.data = data;
        this.costs = costs;
        this.derivatives = derivatives;
        this.rates = rates;
        this.clock = clock;
    }

    TradingData data() {
        return data;
    }

    /** Exchange rates of every day, for whatever is not in the currency of the account. */
    CurrencyRates rates() {
        return rates;
    }

    /** The unit a listing is quoted in as amounts carry it: "USD", and "GBX" for pence. Index points and prices without a currency count like euros. */
    static String currency(Listing listing) {
        return CurrencyUnit.of(listing.currency()).map(CurrencyUnit::code).orElse("EUR");
    }

    /** The other currency an investment in a listing depends on; empty when there is none or it is not known. */
    String foreign(Listing listing, String account) {
        InstrumentRef reference = new InstrumentRef(listing.instrumentId(), "", "", "");
        Optional<DerivativeTerms> terms = Optional.empty();
        try {
            terms = data.productSheet(reference).map(derivatives::terms).filter(found -> found.type() != ProductType.UNKNOWN);
        } catch (RuntimeException unavailable) {
            // Without readable terms the listing decides.
        }
        String isin = "";
        try {
            if (terms.isEmpty()) isin = data.instrument(reference).map(Instrument::isin).orElse("");
        } catch (RuntimeException unavailable) {
            // Without master data the currency it is traded in decides.
        }
        return foreign(terms, isin, listing.currency(), account);
    }

    /** For a product the currency of its underlying unless the exchange rate is hedged, else that of the company's home. */
    static String foreign(Optional<DerivativeTerms> terms, String isin, String traded, String account) {
        if (terms.isPresent()) {
            return terms.filter(found -> !found.quanto()).flatMap(found -> CurrencyUnit.of(found.underlyingCurrency())).map(CurrencyUnit::currency)
                    .filter(currency -> !currency.equals(account)).orElse("");
        }
        return HomeCurrency.foreign(isin, traded, account).orElse("");
    }

    /**
     * Bars with every price in another currency, each at the rate of its day, on a listing that says so; for real
     * trades whose amounts are in another currency than the product's prices.
     *
     * @return empty when a day has no rate
     */
    Optional<BarSeries> converted(BarSeries series, String currency) {
        Listing listing = series.listing();
        if (CurrencyUnit.of(listing.currency()).isEmpty() || CurrencyUnit.same(listing.currency(), currency)) return Optional.of(series);
        List<Bar> bars = new ArrayList<>();
        for (Bar bar : series.bars()) {
            Candle candle = bar.candle();
            Optional<ExchangeRate> rate = rates.rateOn(listing.currency(), currency, Books.day(candle.time()));
            if (rate.isEmpty()) return Optional.empty();
            // Enough decimals for a warrant that costs a cent; the same number for the whole bar, so its low stays its low.
            int decimals = rate.get().convert(candle.close()).compareTo(BigDecimal.ONE) < 0 ? 6 : 4;
            UnaryOperator<BigDecimal> price = value -> rate.get().convert(value).setScale(decimals, RoundingMode.HALF_UP);
            Candle converted = new Candle(candle.time(), price.apply(candle.open()), price.apply(candle.high()), price.apply(candle.low()),
                    price.apply(candle.close()), candle.volume());
            bars.add(new Bar(converted, bar.closed(), bar.revision()));
        }
        Listing counted = new Listing(listing.id(), listing.instrumentId(), listing.exchangeId(), listing.venue(), currency, listing.priceFactor());
        return Optional.of(new BarSeries(counted, series.period(), series.zone(), bars, series.source(), series.quality(), series.loadedAt(), series.gaps()));
    }

    /** A listing by its id; ids follow "instrument.venue", otherwise the listings of {@code hints} are searched. */
    Optional<Listing> listing(String listingId, List<InstrumentRef> hints) {
        if (listingId == null || listingId.isBlank()) return Optional.empty();
        List<InstrumentRef> candidates = new java.util.ArrayList<>();
        int dot = listingId.lastIndexOf('.');
        if (dot > 0) candidates.add(new InstrumentRef(listingId.substring(0, dot), "", "", ""));
        candidates.add(new InstrumentRef(listingId, "", "", ""));
        candidates.addAll(hints);
        for (InstrumentRef candidate : candidates) {
            for (Listing listing : listings(candidate)) {
                if (listing.id().value().equals(listingId)) return Optional.of(listing);
            }
        }
        return Optional.empty();
    }

    List<Listing> listings(InstrumentRef instrument) {
        try {
            return data.listings(instrument);
        } catch (RuntimeException unavailable) {
            return List.of();
        }
    }

    /** Bars from a day on; an empty series when the supply has none or fails. */
    BarSeries bars(Listing listing, LocalDate from, AggregationPeriod period) {
        try {
            return data.bars(listing, new HistoryRequest(from, period));
        } catch (RuntimeException unavailable) {
            return new BarSeries(listing, period, java.time.ZoneId.of("Europe/Berlin"), List.of(), "",
                    com.aresstack.aitrader.domain.trading.DataQuality.UNAVAILABLE, null, false);
        }
    }

    TradingCalendar calendar(Listing listing) {
        return data.calendar(listing.exchangeId());
    }

    /** When bar {@code index} was finished: at its successor's start or one interval after its own, whichever is first. */
    static Instant closeTime(BarSeries series, int index) {
        List<Bar> bars = series.bars();
        Instant closed = bars.get(index).candle().time().plus(BarSeries.nominal(series.period()));
        if (index + 1 < bars.size() && bars.get(index + 1).candle().time().isBefore(closed)) closed = bars.get(index + 1).candle().time();
        return closed;
    }

    /** Issuer and product group of a listing as the tariff asks for them; empty where nothing says. */
    record Product(String issuer, String group) {
    }

    Product product(Listing listing) {
        InstrumentRef reference = new InstrumentRef(listing.instrumentId(), "", "", "");
        String issuer = "";
        String group = "";
        try {
            Optional<Instrument> instrument = data.instrument(reference);
            issuer = instrument.map(Instrument::issuer).orElse("");
            group = masterGroup(instrument.map(Instrument::type).orElse(""));
        } catch (RuntimeException unavailable) {
            // Without master data the tariff decides on venue and volume alone.
        }
        try {
            // A product's terms name issuer and kind the way the tariff and the derivative scenarios do.
            Optional<DerivativeTerms> terms = data.productSheet(reference).map(derivatives::terms);
            if (terms.isPresent() && terms.get().type() != ProductType.UNKNOWN) {
                if (!terms.get().issuer().isEmpty()) issuer = terms.get().issuer();
                group = terms.get().type().tariffGroup();
            }
        } catch (RuntimeException unavailable) {
            // No readable terms: the master data above stays.
        }
        return new Product(issuer, group);
    }

    /**
     * How many pieces a partial profit sale takes.
     *
     * @param quantity pieces to sell; {@code null} when no valid split exists and the position is kept
     * @param note     what the cost planning said about it; {@code null} for nothing
     */
    record Partial(BigDecimal quantity, Finding note) {
    }

    static final String SPLIT_ADJUSTED = "SPLIT_ADJUSTED";

    /**
     * Size a partial sale the way the exit preview checks it: the rule's share of the position, unless the cost
     * planning says that this sale or the remainder at the stress price misses the volume the
     * tariff rewards. Then the smallest first sale that reaches it is taken, and where no split
     * keeps both sales above it, nothing is sold. Without a tariff threshold or without a cost
     * planning the rule's share stands.
     */
    Partial partial(Listing listing, List<FifoLots.Lot> lots, BigDecimal open, BigDecimal fractionPercent, BigDecimal price, BigDecimal stress,
                    Instant at) {
        BigDecimal half = open.multiply(fractionPercent).divide(HUNDRED, 0, RoundingMode.DOWN);
        if (half.compareTo(open) >= 0) return new Partial(open, null);
        if (half.signum() <= 0) return new Partial(open, null);
        if (price == null || price.signum() <= 0 || stress == null || stress.signum() <= 0) return new Partial(half, null);
        Product product = product(listing);
        try {
            boolean listed = quote(listing, product, OrderDraft.Side.SELL, OrderDraft.Type.LIMIT, half, price, at).total().isPresent();
            Instant day = listed || !at.isBefore(clock.instant()) ? at : clock.instant();
            SalePlan plan = costs.planExit(exit(listing, product, lots, half, price, stress, day));
            Optional<Finding> impossible = plan.findings().stream().filter(finding -> finding.code().equals(Finding.Codes.SPLIT_IMPOSSIBLE)).findFirst();
            if (!plan.splitFeasible()) {
                return new Partial(null, impossible.orElse(Finding.warning(Finding.Codes.SPLIT_IMPOSSIBLE, "Keine zulässige Staffelung.")));
            }
            SaleLeg first = plan.legs().isEmpty() ? null : plan.legs().get(0);
            if (first == null || first.meetsTariff().orElse(true) || first.distanceToThreshold().isEmpty()) return new Partial(half, null);
            BigDecimal threshold = first.grossVolume().amount().subtract(first.distanceToThreshold().get().amount());
            BigDecimal needed = threshold.divide(price, 0, RoundingMode.CEILING);
            for (int extra = 0; extra <= 1; extra++) {
                BigDecimal candidate = needed.add(BigDecimal.valueOf(extra));
                if (candidate.compareTo(open) >= 0) break;
                SalePlan checked = costs.planExit(exit(listing, product, lots, candidate, price, stress, day));
                if (checked.splitFeasible() && !checked.legs().isEmpty() && checked.legs().get(0).meetsTariff().orElse(false)) {
                    return new Partial(candidate, Finding.info(SPLIT_ADJUSTED, "Der Anteil der Regel (" + half.toPlainString()
                            + " Stück) verfehlt den Mindestbetrag der Preisliste; verkauft werden " + candidate.toPlainString() + " Stück."));
                }
            }
            return new Partial(null, Finding.warning(Finding.Codes.SPLIT_IMPOSSIBLE, "Keine Stückzahl bringt beide Verkäufe auf den Mindestbetrag der Preisliste."));
        } catch (RuntimeException unavailable) {
            return new Partial(half, null);
        }
    }

    private static SalePlanRequest exit(Listing listing, Product product, List<FifoLots.Lot> lots, BigDecimal quantity, BigDecimal price,
                                        BigDecimal stress, Instant at) {
        return new SalePlanRequest(listing, product.issuer(), product.group(), lots, List.of(),
                List.of(new SalePlanRequest.Leg(quantity, price, OrderIntent.PARTIAL_PROFIT)), stress, null, null, null, null, null,
                DirectTrading.names(listing, product.issuer()), null, at);
    }

    /**
     * Fee of one virtual execution. A price list hardly ever reaches back to the days of a replay: where it names no
     * fee for the day, the question is what the trade would cost today. What is unknown then too stays unknown.
     */
    FeeQuote fee(Listing listing, OrderDraft.Side side, boolean limit, BigDecimal quantity, BigDecimal price, Instant at) {
        Product product = product(listing);
        OrderDraft.Type type = limit ? OrderDraft.Type.LIMIT : OrderDraft.Type.MARKET;
        FeeQuote quote = quote(listing, product, side, type, quantity, price, at);
        if (quote.total().isEmpty() && at.isBefore(clock.instant())) {
            quote = quote(listing, product, side, type, quantity, price, clock.instant());
        }
        return counted(quote, currency(listing), at);
    }

    private FeeQuote quote(Listing listing, Product product, OrderDraft.Side side, OrderDraft.Type type, BigDecimal quantity, BigDecimal price,
                           Instant at) {
        Set<String> brokers = costs.tariff().rules().stream().map(FeeRule::broker).filter(broker -> !broker.isEmpty())
                .collect(Collectors.toSet());
        return costs.fee(new FeeRequest(brokers.size() == 1 ? brokers.iterator().next() : "", "", DirectTrading.names(listing, product.issuer()),
                product.issuer(), product.group(), side, type, quantity, new Money(quantity.multiply(price), currency(listing)), at, 1));
    }

    /** A fee in the currency of the prices it is combined with; one that cannot be converted counts as unknown. */
    private FeeQuote counted(FeeQuote fee, String currency, Instant at) {
        Optional<Money> total = fee.total();
        if (total.isEmpty() || total.get().currency().equals(currency)) return fee;
        Optional<ExchangeRate> rate = rates.rateOn(total.get().currency(), currency, Books.day(at));
        if (rate.isEmpty()) return FeeQuote.unknown(fee.tariffVersion(), rates.missing(total.get().currency(), currency));
        return new FeeQuote(fee.status(), fee.brokerFee().map(rate.get()::convert), fee.thirdParty().map(rate.get()::convert), fee.tariffVersion(),
                fee.ruleId(), fee.notes());
    }

    /**
     * The tariff's product group for the kind the master data names ("Aktie" is SHARE), so that a run
     * directly in the underlying finds its fee rule; a kind the tariff does not know stays as it is.
     */
    static String masterGroup(String type) {
        String group = ProductType.tariffGroupOf(type);
        return group.isEmpty() ? (type == null ? "" : type) : group;
    }

    /**
     * An order without limit on the first bar after it was placed: it fills at that bar's open,
     * worsened by the slippage. The bar's price stands in for ask or bid unless the series is of
     * that kind; the fill says so.
     */
    static VirtualFill atOpen(String id, OrderDraft.Side side, OrderIntent intent, BigDecimal quantity, Candle bar,
                              StrategySpec.PriceKind kind, BigDecimal slippagePercent, FeeQuote fee) {
        BigDecimal slip = slippagePercent == null ? BigDecimal.ZERO : slippagePercent;
        BigDecimal factor = BigDecimal.ONE.add((side == OrderDraft.Side.BUY ? slip : slip.negate()).divide(HUNDRED));
        BigDecimal price = bar.open().multiply(factor).setScale(Math.max(4, bar.open().scale()), side == OrderDraft.Side.BUY ? RoundingMode.UP : RoundingMode.DOWN)
                .stripTrailingZeros();
        if (price.scale() < 0) price = price.setScale(0);
        boolean exact = kind == (side == OrderDraft.Side.BUY ? StrategySpec.PriceKind.ASK : StrategySpec.PriceKind.BID);
        List<Finding> findings = exact ? List.of() : List.of(Finding.info(PRICE_FROM_BAR, "Eröffnungskurs der Folgekerze statt "
                + (side == OrderDraft.Side.BUY ? "Brief" : "Geld") + "kurs; die Spanne ist nur über die Slippage abgebildet."));
        return new VirtualFill(id, side, intent, VirtualFill.Certainty.FILLED, quantity, price, bar.time(), fee, findings);
    }

    /** What a bar says about a resting sell limit. */
    enum LimitTouch { NOT_REACHED, PROVEN, UNPROVEN }

    /**
     * A sell limit fills for sure only where the series is a bid series and the bar traded volume
     * at or above the limit. A high of any other price series above the limit proves no fill.
     */
    static LimitTouch touch(Candle bar, BigDecimal limit, StrategySpec.PriceKind kind) {
        if (bar.high().compareTo(limit) < 0) return LimitTouch.NOT_REACHED;
        boolean volume = bar.volume() != null && bar.volume().signum() > 0;
        return kind == StrategySpec.PriceKind.BID && volume ? LimitTouch.PROVEN : LimitTouch.UNPROVEN;
    }

    /**
     * Largest move against and for a long position after its entry, in percent of the entry
     * price, from the bars that began at or after {@code from} and before {@code to}, and from the
     * prices of the sales themselves. Empty without any of these: extremes from before the entry
     * never fill the gap.
     */
    static Optional<BigDecimal[]> excursion(BarSeries series, Instant from, Instant to, BigDecimal entryPrice, List<BigDecimal> salePrices) {
        BigDecimal low = null;
        BigDecimal high = null;
        for (BigDecimal price : salePrices) {
            low = low == null ? price : low.min(price);
            high = high == null ? price : high.max(price);
        }
        for (Candle candle : series.closedCandles()) {
            if (candle.time().isBefore(from) || (to != null && !candle.time().isBefore(to))) continue;
            low = low == null ? candle.low() : low.min(candle.low());
            high = high == null ? candle.high() : high.max(candle.high());
        }
        if (low == null || entryPrice == null || entryPrice.signum() <= 0) return Optional.empty();
        return Optional.of(new BigDecimal[] {percent(low, entryPrice), percent(high, entryPrice)});
    }

    static BigDecimal percent(BigDecimal price, BigDecimal reference) {
        return price.subtract(reference).multiply(HUNDRED).divide(reference, 2, RoundingMode.HALF_UP);
    }
}
