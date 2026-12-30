package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.alerts.AlertNeed;
import com.aresstack.aitrader.domain.alerts.Spot;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * Says of an alarm that is just being entered where it would go off and how far that is, also where that takes
 * candles: at the average of 200 days, on a drawn line. They are fetched in the background and kept for as long as
 * the venue stays the same. Thread-safe; no call blocks.
 */
public final class AlertOutlook {
    /** @param candles null while they are on their way, empty when there are none */
    private record Held(int count, List<Candle> candles) {
    }

    private final AlertMarket market;
    private final Clock clock;
    private final Executor worker;
    private final Runnable arrived;
    private final Map<AggregationPeriod, Held> held = new EnumMap<>(AggregationPeriod.class);
    private Listing venue;

    AlertOutlook(AlertMarket market, Clock clock, Executor worker, Runnable arrived) {
        this.market = market;
        this.clock = clock;
        this.worker = worker;
        this.arrived = arrived;
    }

    /** @param spot the price of the request's own venue now, or null while it is not known */
    public synchronized AlertPreview of(AlertRequest request, Spot spot) {
        Instant now = clock.instant();
        Listing listing = request.listing();
        if (!Objects.equals(listing, venue)) held.clear();
        venue = listing;
        Map<AggregationPeriod, Bars> bars = new EnumMap<>(AggregationPeriod.class);
        boolean coming = false;
        for (AlertNeed need : request.condition().needs()) {
            if (!(need instanceof AlertNeed.Bars wanted)) continue;
            Held there = held.get(wanted.period());
            if (listing != null && (there == null || there.count() < wanted.count())) {
                there = new Held(wanted.count(), null);
                held.put(wanted.period(), there);
                worker.execute(() -> load(listing, wanted));
            }
            if (there == null || there.candles() == null) coming = true;
            else bars.put(wanted.period(), live(listing, wanted.period(), there.candles(), spot, now));
        }
        return AlertPreview.of(request, spot, now, bars, coming);
    }

    private Bars live(Listing listing, AggregationPeriod period, List<Candle> candles, Spot spot, Instant now) {
        Bars live = Bars.live(period, market.calendar(listing), candles, now);
        if (spot != null) live.price(spot.time() == null || spot.time().isAfter(now) ? now : spot.time(), spot.price(), BigDecimal.ZERO);
        return live;
    }

    private void load(Listing listing, AlertNeed.Bars wanted) {
        List<Candle> found = List.of();
        try {
            found = new AlertHistory(market, listing, market.calendar(listing)).candles(wanted.period(), wanted.count(), clock.instant());
        } catch (RuntimeException unavailable) {
            // The alarm can be set all the same; the desk asks for them again and again.
        }
        synchronized (this) {
            Held there = held.get(wanted.period());
            if (!Objects.equals(listing, venue) || there == null || there.count() != wanted.count()) return;
            held.put(wanted.period(), new Held(wanted.count(), found));
        }
        arrived.run();
    }
}
