package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The last weeks of the demo market, read from the histories the charts show. Whatever the demo says
 * was bought some days ago was bought at a price that can be looked up in the chart.
 */
final class DemoPast {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    /** Calendar days that are sure to hold thirty trading days. */
    private static final int REACH = 60;
    private static final LocalTime HOUR = LocalTime.of(17, 0);

    private final DemoAppMarket market;
    private final LocalDate today;
    private final Map<String, List<Candle>> days = new HashMap<>();

    DemoPast(DemoAppMarket market, Clock clock) {
        this.market = market;
        this.today = LocalDate.ofInstant(clock.instant(), ZONE);
    }

    /** The venue a demo purchase is made at. */
    Listing listing(Instrument instrument) {
        return DemoMarket.listing(instrument, instrument.exchangeIds().getFirst());
    }

    /** The daily candles before today, oldest first. */
    List<Candle> days(Instrument instrument) {
        return days.computeIfAbsent(instrument.id(), id -> market
                .load(listing(instrument), new HistoryRequest(today.minusDays(REACH), AggregationPeriod.ONE_DAY)).candles().stream()
                .filter(candle -> LocalDate.ofInstant(candle.time(), ZONE).isBefore(today)).toList());
    }

    /** What the instrument cost at the end of a trading day; 1 is the last one before today. */
    BigDecimal close(Instrument instrument, int tradingDaysAgo) {
        return day(instrument, tradingDaysAgo).close();
    }

    /** The moment something was bought or sold on such a day, shortly before the exchange closes. */
    Instant time(Instrument instrument, int tradingDaysAgo) {
        return LocalDate.ofInstant(day(instrument, tradingDaysAgo).time(), ZONE).atTime(HOUR).atZone(ZONE).toInstant();
    }

    private Candle day(Instrument instrument, int tradingDaysAgo) {
        List<Candle> past = days(instrument);
        return past.get(Math.max(0, past.size() - tradingDaysAgo));
    }
}
