package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.data.Bar;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.history.VirtualFill;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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

    ReplayMarket(TradingData data, CostPlanning costs, DerivativeAnalysis derivatives) {
        this.data = data;
        this.costs = costs;
        this.derivatives = derivatives;
    }

    TradingData data() {
        return data;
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

    /** Fee of one virtual execution from the tariff in force; unknown stays unknown. */
    FeeQuote fee(Listing listing, OrderDraft.Side side, boolean limit, BigDecimal quantity, BigDecimal price, Instant at) {
        Set<String> brokers = costs.tariff().rules().stream().map(FeeRule::broker).filter(broker -> !broker.isEmpty())
                .collect(Collectors.toSet());
        InstrumentRef reference = new InstrumentRef(listing.instrumentId(), "", "", "");
        String issuer = "";
        String group = "";
        try {
            Optional<Instrument> instrument = data.instrument(reference);
            issuer = instrument.map(Instrument::issuer).orElse("");
            group = instrument.map(Instrument::type).orElse("");
        } catch (RuntimeException unavailable) {
            // Without master data the tariff decides on venue and volume alone.
        }
        try {
            // A product's terms name issuer and kind the way the tariff and the derivative scenarios do.
            Optional<DerivativeTerms> terms = data.productSheet(reference).map(derivatives::terms);
            if (terms.isPresent() && terms.get().type() != ProductType.UNKNOWN) {
                if (!terms.get().issuer().isEmpty()) issuer = terms.get().issuer();
                group = productGroup(terms.get().type());
            }
        } catch (RuntimeException unavailable) {
            // No readable terms: the master data above stays.
        }
        String currency = listing.currency().isBlank() ? "EUR" : listing.currency();
        return costs.fee(new FeeRequest(brokers.size() == 1 ? brokers.iterator().next() : "", "", listing.exchangeId(), issuer, group,
                side, limit ? OrderDraft.Type.LIMIT : OrderDraft.Type.MARKET, quantity, new Money(quantity.multiply(price), currency), at, 1));
    }

    /** The product group names the derivative scenarios use for the same tariff. */
    static String productGroup(ProductType type) {
        return switch (type) {
            case CLASSIC_CALL, CLASSIC_PUT, DISCOUNT_CALL, DISCOUNT_PUT -> "WARRANT";
            case UNDERLYING -> "SHARE";
            default -> "CERTIFICATE";
        };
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
                + (side == OrderDraft.Side.BUY ? "Brief" : "Geld") + "kurs; der Spread ist nur über die Slippage abgebildet."));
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
