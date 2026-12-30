package com.aresstack.aitrader.analysis.alerts;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertMemory;
import com.aresstack.aitrader.domain.alerts.Finding;
import com.aresstack.aitrader.domain.alerts.Happening;
import com.aresstack.aitrader.domain.alerts.Situation;
import com.aresstack.aitrader.domain.alerts.Spot;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** One alarm on candles of a day that are made up by the test, looked at again and again as the program does it. */
final class Watched {
    static final Instrument SHARE = new Instrument("DEMO1", "Demo Industrie AG", "", "EUR", "DE000DEMO001", "DEMO01", BigDecimal.ONE, List.of(), "", "Aktie");
    static final Listing VENUE = new Listing(new ListingId("DEMO1.DEMO"), "DEMO1", "DEMO", "Demo", "EUR", BigDecimal.ONE);
    static final LocalDate START = LocalDate.of(2025, 1, 1);

    final List<Candle> closed = new ArrayList<>();
    final AggregationPeriod period;
    Alert alert;
    Candle running;
    BigDecimal price;
    Finding.Hit last;

    Watched(AlertCondition condition) {
        this(condition, null);
    }

    Watched(AlertCondition condition, Double set) {
        this(condition, set, AggregationPeriod.ONE_DAY);
    }

    Watched(AlertCondition condition, Double set, AggregationPeriod period) {
        this.period = period;
        this.alert = new Alert("a", SHARE, VENUE, condition, "", "", "", true, null, true, false, Instant.EPOCH, set == null ? null : BigDecimal.valueOf(set),
                AlertMemory.EMPTY, null, null);
    }

    /** The price of this moment, in the candle that is running. */
    List<String> price(double now) {
        BigDecimal at = BigDecimal.valueOf(now);
        price = at;
        running = running == null ? new Candle(time(closed.size()), at, at, at, at, 100)
                : new Candle(running.time(), running.open(), running.high().max(at), running.low().min(at), at, 100);
        return look();
    }

    /** The candle is over; the next price begins another one. */
    List<String> close() {
        if (running != null) closed.add(running);
        running = null;
        return look();
    }

    List<String> day(double close) {
        List<String> told = new ArrayList<>(price(close));
        told.addAll(close());
        return told;
    }

    /** What had been before the alarm was set. */
    Watched before(double... closes) {
        for (double close : closes) {
            BigDecimal at = BigDecimal.valueOf(close);
            closed.add(new Candle(time(closed.size()), at, at, at, at, 100));
            price = at;
        }
        return this;
    }

    private Instant time(int index) {
        return START.atStartOfDay(ZoneOffset.UTC).toInstant().plus(period.length().multipliedBy(index));
    }

    List<String> look() {
        Finding finding = alert.condition().check(now());
        alert = alert.with(finding.memory());
        last = finding.hit().orElse(null);
        return finding.hit().map(Finding.Hit::sentence).stream().toList();
    }

    Situation now() {
        List<Candle> all = new ArrayList<>(closed);
        if (running != null) all.add(running);
        return new Situation() {
            @Override public Instant time() { return all.isEmpty() ? Instant.EPOCH : all.getLast().time(); }
            @Override public ZoneId zone() { return ZoneOffset.UTC; }
            @Override public Alert alert() { return alert; }
            @Override public Optional<Spot> price() { return price == null ? Optional.empty() : Optional.of(Spot.of(price, time())); }
            @Override public List<Candle> bars(AggregationPeriod wanted) { return wanted == period ? all : List.of(); }
            @Override public boolean running(AggregationPeriod wanted) { return running != null; }
            @Override public List<Happening> happened() { return List.of(); }
        };
    }

    String mark() {
        return alert.condition().mark(now()).map(BigDecimal::toPlainString).orElse("");
    }

    String way() {
        return alert.condition().distance(now()).map(distance -> distance.text()).orElse("");
    }
}
