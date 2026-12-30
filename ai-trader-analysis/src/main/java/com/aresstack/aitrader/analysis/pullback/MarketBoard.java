package com.aresstack.aitrader.analysis.pullback;

import com.aresstack.aitrader.application.pullback.PullbackCompanies;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.history.SessionTimes;
import com.aresstack.aitrader.domain.pullback.FallDay;
import com.aresstack.aitrader.domain.pullback.PriceAdjustment;
import com.aresstack.aitrader.domain.pullback.PullbackDay;
import com.aresstack.aitrader.domain.pullback.PullbackDrop;
import com.aresstack.aitrader.domain.pullback.PullbackParts;
import com.aresstack.aitrader.domain.pullback.PullbackPlan;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackStock;
import com.aresstack.aitrader.domain.pullback.PullbackTrend;
import com.aresstack.aitrader.domain.pullback.SimilarCases;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The stocks of one home market with their prices, and what follows from them. A fall is always seen
 * against the whole market, also when only a few stocks are listed: the others are what it is compared
 * with. Used on one thread only.
 */
final class MarketBoard {
    /** One stock with its prices. */
    static final class Stock {
        final PullbackStock stock;
        /** The finished days and, during trading, the day as it was when it was read last. */
        PriceBars stored;
        /** When the source was last asked for them. */
        private Instant checkedAt = Instant.EPOCH;
        /** The same with the running price. */
        PriceBars bars;
        /** Time of the newest price while its day is still traded; null for a close. */
        Instant priceAt;
        /** The newest running price, which may be newer than what is read from disk next. */
        private PriceBars.Running live;
        private Instant liveAt;

        Stock(PullbackStock stock) {
            this.stock = stock;
        }
    }

    /** Everything about a fall that follows from prices alone. */
    record Reading(Stock stock, PriceBars bars, PullbackSpan span, Fall fall, PullbackDrop drop, PullbackParts parts, PriceAdjustment adjustment,
                   PullbackTrend trend, PullbackPlan plan, SimilarCases cases, List<FallDay> days) { }

    /** Share of the stocks that must have a new day before it is the day of the list. */
    private static final double DAY_TURNS = 0.4;
    /** A stock without a price for that many days is no longer traded. */
    private static final int STALE_DAYS = 7;
    /** With fewer stocks an average says nothing about a market. */
    private static final int FEWEST = 5;
    /** The past does not change; new days are added to it from time to time. */
    private static final Duration CASES_KEPT = Duration.ofMinutes(20);
    /** While prices are still being read, it takes so many times as many of them before all is compared again. */
    private static final double GROWN = 1.1;
    private static final Duration AUCTION = Duration.ofMinutes(20);
    private static final int LINE = 60;
    private static final int CHART = 260;

    final HomeMarket home;
    private final TradingCalendar calendar;
    private final Clock clock;
    private final Map<String, Stock> stocks = new LinkedHashMap<>();
    private PriceBars indexStored;
    private PriceBars index;
    private Instant indexCheckedAt = Instant.EPOCH;
    private String indexName = "";
    /** Falls measured by the index, and by the average of all stocks. */
    private Decomposer byIndex, byStocks;
    private List<Decomposer.Peer> peers;
    private CaseHistory cases;
    private Instant casesAt;
    /** Prices they were looked up in. */
    private long casesOf;
    private final Map<CaseHistory.Query, SimilarCases> answered = new HashMap<>();

    MarketBoard(HomeMarket home, Clock clock) {
        this.home = home;
        this.calendar = SessionTimes.calendar(home);
        this.clock = clock;
    }

    TradingCalendar calendar() {
        return calendar;
    }

    // ---- prices

    Stock stock(String isin) {
        return stocks.get(isin);
    }

    Collection<Stock> stocks() {
        return stocks.values();
    }

    /** @param checkedAt when the bars were read */
    void put(PullbackStock stock, PriceBars bars, Instant checkedAt) {
        Stock known = stocks.get(stock.isin());
        if (known == null) stocks.put(stock.isin(), known = new Stock(stock));
        known.stored = bars;
        known.checkedAt = checkedAt;
        known.bars = bars;
        known.priceAt = running(bars, checkedAt) ? checkedAt : null;
        if (known.live != null && known.liveAt.isAfter(checkedAt)) quote(known, known.live, known.liveAt);
        moved();
    }

    private void moved() {
        peers = null;
        byStocks = null;
    }

    /** The newest bar belongs to a day that was still traded when the bars were read. */
    private boolean running(PriceBars bars, Instant checkedAt) {
        if (bars.size() == 0) return false;
        LocalDate day = bars.day(bars.last());
        return calendar.tradingDay(day) && checkedAt.isBefore(calendar.sessionEnd(day));
    }

    /** @param checkedAt when the bars were read */
    void index(String name, PriceBars bars, Instant checkedAt) {
        if (bars.size() == 0) return;
        // The earlier falls were compared without an index, or with one that did not reach as far back or as far on.
        if (index == null || bars.size() > indexStored.size() * GROWN || index.day(index.last()).plusDays(STALE_DAYS).isBefore(bars.day(bars.last()))) cases = null;
        indexName = name;
        indexStored = bars;
        indexCheckedAt = checkedAt;
        index = bars;
        byIndex = null;
    }

    /** Whether the index lacks a day that is over, because the program was off for some days or has been running over night. */
    boolean indexBehind() {
        Instant now = clock.instant();
        LocalDate finished = calendar.dayOf(now);
        if (calendar.tradingDay(finished) && now.isBefore(calendar.sessionEnd(finished))) finished = finished.minusDays(1);
        return indexStored == null || indexStored.day(indexStored.last()).isBefore(tradingDay(finished));
    }

    /** This day, or the last trading day before it. */
    private LocalDate tradingDay(LocalDate day) {
        while (!calendar.tradingDay(day)) day = day.minusDays(1);
        return day;
    }

    /** A running price; one of an earlier day, or from outside the trading hours, changes nothing. */
    boolean quote(Stock stock, PriceBars.Running price, Instant at) {
        if (!fits(price, at) || !follows(stock.stored, stock.checkedAt, price.day())) return false;
        PriceBars moved = stock.stored.with(price);
        if (moved == stock.stored) return false;
        stock.live = price;
        stock.liveAt = at;
        stock.bars = moved;
        stock.priceAt = at.isBefore(calendar.sessionEnd(price.day())) ? at : null;
        moved();
        return true;
    }

    boolean quoteIndex(PriceBars.Running price, Instant at) {
        if (indexStored == null || !fits(price, at) || !follows(indexStored, indexCheckedAt, price.day())) return false;
        PriceBars moved = indexStored.with(price);
        if (moved == indexStored) return false;
        index = moved;
        byIndex = null;
        return true;
    }

    /** Whether no trading day is missing between the stored bars and this one. Several days would otherwise pass for the change of one. */
    private boolean follows(PriceBars stored, Instant checkedAt, LocalDate day) {
        if (stored.size() == 0) return false;
        LocalDate before = tradingDay(day.minusDays(1));
        // Of a day without any trade there is no bar, however often one asks.
        return !stored.day(stored.last()).isBefore(before) || !checkedAt.isBefore(calendar.sessionEnd(before));
    }

    /** Prices from before the opening or late in the evening belong to no trading day; the closing auction still does. */
    private boolean fits(PriceBars.Running price, Instant at) {
        if (price.close() <= 0 || !calendar.tradingDay(price.day())) return false;
        Instant end = calendar.sessionEnd(price.day());
        return calendar.inSession(at) || !at.isBefore(end) && !at.isAfter(end.plus(AUCTION));
    }

    /** The trading day most stocks have reached; null without any. */
    LocalDate day(Collection<Stock> among) {
        Map<Integer, Integer> newest = new HashMap<>();
        for (Stock stock : among) if (stock.bars.size() > 0) newest.merge(stock.bars.epoch(stock.bars.last()), 1, Integer::sum);
        int all = newest.values().stream().mapToInt(Integer::intValue).sum();
        int reached = 0;
        for (int day : newest.keySet().stream().sorted((a, b) -> b - a).toList()) {
            reached += newest.get(day);
            if (reached >= all * DAY_TURNS) return LocalDate.ofEpochDay(day);
        }
        return null;
    }

    // ---- what follows from them

    /** The change over the span up to the day of the list; null for a stock whose prices are too old to be compared with the others. */
    Fall fall(Stock stock, PullbackSpan span, LocalDate day) {
        if (stock.bars.size() == 0) return null;
        LocalDate newest = stock.bars.day(stock.bars.last());
        // Yesterday's change of a stock that has no price of today yet would stand among today's.
        if (span == PullbackSpan.TODAY ? newest.isBefore(day) : newest.isBefore(day.minusDays(STALE_DAYS))) return null;
        return Fall.of(stock.bars.until(day), span).orElse(null);
    }

    /**
     * @param day     the day of the list
     * @param compare whether to look for earlier cases; only useful once all stocks are there
     */
    Reading read(Stock stock, PullbackSpan span, Fall fall, LocalDate day, PullbackCompanies companies, boolean compare) {
        PriceBars bars = stock.bars.until(day);
        PullbackDrop drop = drop(bars, fall, bars == stock.bars ? stock.priceAt : null);
        PriceAdjustment adjustment = Adjustments.of(bars, fall, companies.dividends(stock.stock, drop.since().plusDays(1), drop.until()), stock.stock.currency());
        double withheld = adjustment != null && adjustment.kind() == PriceAdjustment.Kind.DIVIDEND ? adjustment.percent() : 0;
        Decomposer market = market(day);
        PullbackParts parts = market == null ? null : market.split(bars, fall, stock.stock.sector(), peers(), withheld);
        PullbackTrend trend = TrendReader.read(bars, fall, drop.running());
        SimilarCases similar = !compare || market == null || adjustment != null && adjustment.explains(drop.percent()) ? null : similar(bars, fall, span, parts);
        return new Reading(stock, bars, span, fall, drop, parts, adjustment, trend, TrendReader.plan(bars, trend, stock.stock.currency()), similar, days(bars, fall));
    }

    private static PullbackDrop drop(PriceBars bars, Fall fall, Instant priceAt) {
        return new PullbackDrop(fall.raw(), bars.close(fall.to()), priceAt, bars.rawClose(fall.from()), bars.day(fall.from()), bars.day(fall.to()),
                bars.day(fall.worst()), fall.worstPercent(bars));
    }

    /** What the market did over the span up to the day of the list, in percent; null while it is unknown. */
    Double marketChange(PullbackSpan span, LocalDate day) {
        Decomposer market = day == null ? null : market(day);
        return market == null ? null : Fall.of(market.market().until(day), span).map(Fall::percent).orElse(null);
    }

    /** Change of the market between two days in percent; null while it is unknown. */
    Double marketChange(LocalDate from, LocalDate to) {
        Decomposer market = market(to);
        return market == null ? null : change(market.market(), from, to);
    }

    /** What these bars did between two days in percent; null where they do not reach that far. */
    static Double change(PriceBars bars, LocalDate from, LocalDate to) {
        if (!reaches(bars, to)) return null;
        int first = bars.at(from), last = bars.at(to);
        return first < 0 || last < first ? null : bars.change(first, last) * 100;
    }

    /** What the falls up to this day are measured by; empty while it is unknown. */
    String marketName(LocalDate day) {
        Decomposer market = day == null ? null : market(day);
        return market == null ? "" : market.marketName();
    }

    /** The index when it has come as far as the stocks, else their average: an index that lacks the day of a fall would seem not to have moved. */
    private Decomposer market(LocalDate day) {
        return index != null && reaches(index, day) ? byIndex() : byStocks();
    }

    private static boolean reaches(PriceBars bars, LocalDate day) {
        return bars.size() > 0 && !bars.day(bars.last()).isBefore(day);
    }

    private Decomposer byIndex() {
        return byIndex != null ? byIndex : (byIndex = new Decomposer(index, indexName));
    }

    private Decomposer byStocks() {
        if (stocks.size() < FEWEST) return null;
        return byStocks != null ? byStocks : (byStocks = new Decomposer(PriceBars.mean(stocks.values().stream().map(stock -> stock.bars).toList()), "Schnitt aller Werte"));
    }

    private List<Decomposer.Peer> peers() {
        if (peers == null) {
            peers = new ArrayList<>(stocks.size());
            for (Stock stock : stocks.values()) peers.add(new Decomposer.Peer(stock.stock.name(), stock.stock.sector(), stock.bars));
        }
        return peers;
    }

    /** Everything has been read: what was compared with fewer or shorter prices before is compared again. */
    void settled() {
        if (prices() != casesOf) cases = null;
    }

    /** How much there is to compare with: the stored days of all stocks together. */
    private long prices() {
        return stocks.values().stream().mapToLong(stock -> stock.stored.size()).sum();
    }

    private SimilarCases similar(PriceBars bars, Fall fall, PullbackSpan span, PullbackParts parts) {
        Instant now = clock.instant();
        if (cases == null || prices() > casesOf * GROWN || Duration.between(casesAt, now).compareTo(CASES_KEPT) > 0) {
            cases = new CaseHistory(stocks.values().stream().map(stock -> stock.stored).toList(), index != null ? byIndex() : byStocks());
            casesAt = now;
            casesOf = prices();
            answered.clear();
        }
        double average = bars.average(fall.to(), PriceBars.SLOW);
        Boolean above = Double.isNaN(average) ? null : bars.close(fall.to()) >= average;
        // Half a percentage point more or less asks the same question; so a moving price does not search anew each time.
        double size = -Math.round(-parts.total() * 2) / 2.0;
        CaseHistory.Query query = new CaseHistory.Query(span, size, CaseHistory.withMarket(parts.total(), parts.market()), above);
        // A small fall has no answer, and that is one too.
        if (!answered.containsKey(query)) answered.put(query, cases.find(query));
        return answered.get(query);
    }

    private List<FallDay> days(PriceBars bars, Fall fall) {
        return fall.keyDays(bars).stream().map(index -> {
            LocalDate before = bars.day(index - 1), day = bars.day(index);
            return new FallDay(day, bars.change(index - 1, index) * 100, calendar.sessionEnd(before), calendar.sessionEnd(day));
        }).toList();
    }

    // ---- what is drawn

    /** The closes of the last weeks for the picture in a row, long enough to show where the fall came from. */
    static List<Double> line(PriceBars bars, PullbackSpan span) {
        int sessions = switch (span) {
            case TODAY, THREE_DAYS, WEEK -> LINE;
            case MONTH -> LINE * 3 / 2;
            case HIGH -> PullbackSpan.YEAR;
        };
        int step = Math.max(1, sessions / LINE);
        List<Double> line = new ArrayList<>();
        // Counted from the end, so the newest close is always in it.
        for (int i = bars.last(); i >= Math.max(0, bars.last() - sessions); i -= step) line.addFirst(bars.close(i));
        return line;
    }

    /** The daily bars of a good year, or of the whole fall when that is longer. */
    static List<PullbackDay> days(PriceBars bars, int from) {
        List<PullbackDay> days = new ArrayList<>();
        for (int i = Math.max(0, Math.min(bars.size() - CHART, from - 20)); i < bars.size(); i++) {
            days.add(new PullbackDay(bars.day(i), bars.open(i), bars.high(i), bars.low(i), bars.close(i), bars.volume(i), bars.average(i, PriceBars.SLOW)));
        }
        return days;
    }
}
