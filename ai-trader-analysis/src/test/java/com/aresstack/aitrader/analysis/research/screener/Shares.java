package com.aresstack.aitrader.analysis.research.screener;

import com.aresstack.aitrader.adapter.demo.app.DemoBroker;
import com.aresstack.aitrader.adapter.demo.app.DemoCompanies;
import com.aresstack.aitrader.adapter.demo.app.DemoStockFigures;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.sectors.StockSectors.Classified;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.research.screener.StockFigures;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import com.aresstack.aitrader.domain.trading.TradingMode;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.IntToDoubleFunction;
import java.util.stream.Collectors;

/** Invented shares for the tests of the search: drawn by a formula, or the ones of the demo's American market. */
public final class Shares {
    public static final LocalDate TODAY = LocalDate.of(2031, 3, 11);

    private Shares() {
    }

    /** A share whose close on day {@code i} (0 is the oldest) follows the formula; high and low lie 1 % around it. */
    public static StockFacts share(String isin, int days, LocalDate last, Sector sector, StockFigures figures, IntToDoubleFunction close,
                            IntToDoubleFunction volume, double dayShare) {
        return share(isin, "USD", days, last, sector, figures, close, volume, dayShare);
    }

    public static StockFacts euro(String isin, int days, LocalDate last, Sector sector, IntToDoubleFunction close) {
        return share(isin, "EUR", days, last, sector, null, close, i -> 1000, 1);
    }

    private static StockFacts share(String isin, String currency, int days, LocalDate last, Sector sector, StockFigures figures,
                                    IntToDoubleFunction close, IntToDoubleFunction volume, double dayShare) {
        List<LocalDate> sessions = new ArrayList<>();
        for (LocalDate day = last; sessions.size() < days; day = day.minusDays(1)) {
            if (day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY) sessions.addFirst(day);
        }
        List<DailyBar> bars = new ArrayList<>();
        for (int i = 0; i < days; i++) {
            double price = close.applyAsDouble(i);
            bars.add(new DailyBar(sessions.get(i), decimal(price), decimal(price * 1.01), decimal(price * 0.99), decimal(price),
                    decimal(volume.applyAsDouble(i))));
        }
        Listing listing = new Listing(new ListingId(isin + "@NYSE"), "DEMO-" + isin, "NYSE", "NYSE", currency, BigDecimal.ONE);
        DailySeries series = new DailySeries(isin, "DEMO-" + isin, "", "Demo " + isin, "", listing, true, sessions.getFirst(), bars, Instant.EPOCH);
        return new StockFacts(isin, "Demo " + isin, series, sector == null ? null : new Classified(isin, isin, sector, ""), figures, dayShare);
    }

    public static StockFacts share(String isin, Sector sector, IntToDoubleFunction close) {
        return share(isin, 300, LocalDate.of(2031, 3, 10), sector, null, close, i -> 1000, 1);
    }

    public static StockFigures figures(String isin, double shares, double income, double dividend) {
        return new StockFigures(isin, "USD", null, shares, Double.NaN, income, income * 5, 10, 5, dividend, income * 4, "Test");
    }

    public static MarketFacts market(StockFacts... stocks) {
        return new MarketFacts("test", "Testmarkt", stocks.length, List.of(stocks), List.of(), TODAY, stock -> null);
    }

    /** The same share in this part of its sector, called by this name. */
    public static StockFacts in(StockFacts share, String industry) {
        return share.with(new Classified(share.isin(), share.symbol(), share.sector().orElseThrow(), industry), share.figures().orElse(null));
    }

    static double[] closes(StockFacts stock) {
        return stock.closes(Integer.MAX_VALUE);
    }

    private static BigDecimal decimal(double value) {
        return BigDecimal.valueOf(value);
    }

    /** The sixty companies of the demo's American market on an evening after the close. */
    public static MarketFacts demo(String instant) {
        Clock clock = Clock.fixed(Instant.parse(instant), ZoneId.of("UTC"));
        DemoBroker broker = DemoBroker.create(TradingEnvironment.forTest(TradingMode.DEMO, clock));
        broker.connect();
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneId.of("America/New_York"));
        Map<String, StockFigures> figures = new DemoStockFigures(today).shipped();
        Map<String, Classified> sectors = DemoStockFigures.sectors().stream().collect(Collectors.toMap(Classified::isin, one -> one));
        List<StockFacts> stocks = new ArrayList<>();
        for (DemoCompanies.Company company : com.aresstack.aitrader.adapter.demo.app.DemoUsCompanies.all()) {
            Instrument instrument = company.instrument();
            Listing listing = DemoMarket.listing(instrument, instrument.exchangeIds().getFirst());
            List<DailyBar> bars = new ArrayList<>();
            for (Candle candle : broker.market().load(listing, new HistoryRequest(today.minusDays(450), AggregationPeriod.ONE_DAY)).candles()) {
                bars.add(new DailyBar(LocalDate.ofInstant(candle.time(), ZoneId.of("America/New_York")), candle.open(), candle.high(), candle.low(),
                        candle.close(), candle.volume()));
            }
            DailySeries series = new DailySeries(company.isin(), instrument.id(), instrument.symbol(), instrument.name(), instrument.wkn(), listing,
                    true, today.minusDays(450), bars, clock.instant());
            stocks.add(new StockFacts(company.isin(), instrument.name(), series, sectors.get(company.isin()), figures.get(company.isin())));
        }
        broker.shutdown();
        return new MarketFacts("demo-us", "Demo-US-Index", stocks.size(), stocks, List.of(), today,
                stock -> today.plusDays(Math.floorMod(stock.isin().hashCode(), 60)));
    }
}
