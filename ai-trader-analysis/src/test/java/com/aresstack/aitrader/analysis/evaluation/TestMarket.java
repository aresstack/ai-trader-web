package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.BreakEven;
import com.aresstack.aitrader.domain.trading.cost.EntrySizing;
import com.aresstack.aitrader.domain.trading.cost.Exposure;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.Holdings;
import com.aresstack.aitrader.domain.trading.cost.PlannedOrder;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;
import com.aresstack.aitrader.domain.trading.cost.RiskLimits;
import com.aresstack.aitrader.domain.trading.cost.SalePlan;
import com.aresstack.aitrader.domain.trading.cost.SalePlanRequest;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.DataPath;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/** A data supply for tests: bars and quotes are set per listing, everything else is unavailable. */
final class TestMarket implements TradingData {
    private final TradingData nothing = TradingData.unavailable(TradingMode.DEMO, "test");
    private final Map<String, List<Candle>> bars = new LinkedHashMap<>();
    private final Map<String, QuoteSnapshot> quotes = new LinkedHashMap<>();
    private final List<Listing> listings = new ArrayList<>(List.of(TradingFixtures.UNDERLYING_LISTING, TradingFixtures.PRODUCT_LISTING));
    private final Map<String, ProductSheet> sheets = new LinkedHashMap<>();
    private final Map<String, UnderlyingLink> links = new LinkedHashMap<>();
    boolean gaps;

    /** Master data page of a product. */
    TestMarket sheet(ProductSheet sheet) {
        sheets.put(sheet.product().instrumentId(), sheet);
        sheets.put(sheet.product().wkn(), sheet);
        return this;
    }

    TestMarket link(UnderlyingLink link) {
        links.put(link.product().instrumentId(), link);
        links.put(link.product().wkn(), link);
        return this;
    }

    /** Make another listing known, e.g. one in dollars. */
    TestMarket listing(Listing listing) {
        listings.add(listing);
        return this;
    }

    /** Replace the bars of a listing and interval. */
    TestMarket bars(Listing listing, AggregationPeriod period, List<Candle> candles) {
        bars.put(listing.id().value() + '/' + period, List.copyOf(candles));
        return this;
    }

    TestMarket quote(QuoteSnapshot quote) {
        quotes.put(quote.listing().id().value(), quote);
        return this;
    }

    @Override public TradingMode mode() { return TradingMode.DEMO; }
    @Override public Optional<Instrument> instrument(InstrumentRef reference) { return Optional.empty(); }

    @Override public List<Listing> listings(InstrumentRef reference) {
        return listings.stream().filter(listing -> listing.instrumentId().equals(reference.instrumentId())
                || (reference.wkn().equals(TradingFixtures.PRODUCT.wkn()) && listing.instrumentId().equals(TradingFixtures.PRODUCT.instrumentId()))).toList();
    }

    @Override public QuoteSnapshot quote(Listing listing) {
        return quotes.getOrDefault(listing.id().value(), QuoteSnapshot.unavailable(listing, "test"));
    }

    @Override public Subscription followQuote(Listing listing, Consumer<QuoteSnapshot> onQuote, Consumer<Throwable> onError) {
        return nothing.followQuote(listing, onQuote, onError);
    }

    @Override public BarSeries bars(Listing listing, HistoryRequest request) {
        List<Candle> candles = bars.getOrDefault(listing.id().value() + '/' + request.period(), List.of());
        return new BarSeries(listing, request.period(), TradingFixtures.ZONE, candles.stream().map(com.aresstack.aitrader.domain.trading.data.Bar::closed).toList(),
                TradingFixtures.SOURCE, DataQuality.FIXTURE, TradingFixtures.NOW, gaps);
    }

    @Override public Subscription followBars(Listing listing, HistoryRequest request, Consumer<BarSeries> onSeries, Consumer<Throwable> onError) {
        return nothing.followBars(listing, request, onSeries, onError);
    }

    @Override public TradingCalendar calendar(String exchangeId) { return TradingFixtures.calendar(); }
    @Override public PriceGrid priceGrid(Listing listing) { return PriceGrid.unknown(); }
    @Override public AccountState account() { return nothing.account(); }
    @Override public Subscription followAccount(Consumer<AccountState> onState) { return nothing.followAccount(onState); }
    @Override public UnderlyingLink underlying(InstrumentRef product) {
        UnderlyingLink link = links.get(product.instrumentId().isEmpty() ? product.wkn() : product.instrumentId());
        return link == null ? UnderlyingLink.unknown(product, "test") : link;
    }
    @Override public Optional<ProductSheet> productSheet(InstrumentRef product) {
        return Optional.ofNullable(sheets.get(product.instrumentId().isEmpty() ? product.wkn() : product.instrumentId()));
    }
    @Override public Sourced<BigDecimal> fxRate(String baseCurrency, String quoteCurrency) { return Sourced.unavailable("", "test"); }
    @Override public OrderCostPort brokerCosts() { return nothing.brokerCosts(); }
    @Override public List<DataPath> paths() { return List.of(); }
    @Override public void close() { }

    /** Costs for tests: a flat fee per order, or an unknown one. */
    static CostPlanning flatFee(String fee) {
        CostPlanning nothing = CostPlanning.unavailable("test");
        return new CostPlanning() {
            @Override public FeeTariff tariff() { return TradingFixtures.tariff(); }
            @Override public FeeQuote fee(FeeRequest request) {
                return fee == null ? FeeQuote.unknown("", "Tarif nicht geprüft.") : FeeQuote.estimated(Money.eur(fee), TradingFixtures.TARIFF_VERSION, "flat");
            }
            @Override public SalePlan planExit(SalePlanRequest request) { return nothing.planExit(request); }
            @Override public BreakEven breakEven(SalePlanRequest request, BigDecimal quantity, Money openCost) { return nothing.breakEven(request, quantity, openCost); }
            @Override public EntrySizing sizeEntry(Listing listing, FeeRequest purchase, BigDecimal ask, Money budget, BigDecimal minimumQuantity,
                                                   BigDecimal quantityStep, SalePlanRequest exits) {
                return nothing.sizeEntry(listing, purchase, ask, budget, minimumQuantity, quantityStep, exits);
            }
            @Override public Holdings holdings(AccountState account, String instrumentId) { return nothing.holdings(account, instrumentId); }
            @Override public Exposure check(PlannedOrder draft, AccountState account, List<UnderlyingLink> links, RiskLimits limits) {
                return nothing.check(draft, account, links, limits);
            }
            @Override public List<Finding> checkLimit(BigDecimal limit, PriceGrid grid) { return nothing.checkLimit(limit, grid); }
        };
    }
}
