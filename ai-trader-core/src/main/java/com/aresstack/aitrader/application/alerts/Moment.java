package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.Happening;
import com.aresstack.aitrader.domain.alerts.Situation;
import com.aresstack.aitrader.domain.alerts.Spot;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** One look, now or in the replay. */
record Moment(Instant time, ZoneId zone, Alert alert, Optional<Spot> price, Map<AggregationPeriod, Bars> candles,
              List<Happening> happened) implements Situation {
    @Override public List<Candle> bars(AggregationPeriod period) {
        Bars bars = candles.get(period);
        return bars == null ? List.of() : bars.candles();
    }

    @Override public boolean running(AggregationPeriod period) {
        Bars bars = candles.get(period);
        return bars != null && bars.running();
    }
}
