package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertMemory;
import com.aresstack.aitrader.domain.alerts.conditions.ChangeCondition;
import com.aresstack.aitrader.domain.alerts.conditions.ExtremeCondition;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import com.aresstack.aitrader.domain.alerts.conditions.TrailingCondition;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.aresstack.aitrader.application.alerts.Bench.BERLIN;
import static com.aresstack.aitrader.application.alerts.Bench.DEMO;
import static com.aresstack.aitrader.application.alerts.Bench.VENUE;
import static com.aresstack.aitrader.application.alerts.Bench.of;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlertReplayTest {
    private final Bench.Market market = new Bench.Market();
    private final Instant now = time("2027-03-12T12:00");

    private static Instant time(String berlin) {
        return LocalDateTime.parse(berlin).atZone(BERLIN).toInstant();
    }

    private static Alert alert(AlertCondition condition, String watched, double price, boolean always) {
        Instant since = time(watched);
        return new Alert("a", DEMO, VENUE, condition, "", "", "", always, null, true, false, since, of(price), AlertMemory.EMPTY, since, null);
    }

    private List<Candle> candles(AggregationPeriod period) {
        var all = market.candles.get(period);
        return all == null ? List.of() : List.copyOf(all.values());
    }

    private AlertReplay.Result run(AggregationPeriod step, Alert alert) {
        return new AlertReplay(step, candles(step), Map.of(AggregationPeriod.ONE_DAY, candles(AggregationPeriod.ONE_DAY)), market.calendar(VENUE), now).run(alert);
    }

    @Test
    void aGapOverTheMarkGoesOffAtTheFirstPriceBeyondIt() {
        market.candles(AggregationPeriod.FIFTEEN_MINUTES, "2027-03-11T17:15", new double[]{205, 206, 204, 205});
        market.candles(AggregationPeriod.FIFTEEN_MINUTES, "2027-03-12T09:00", new double[]{190, 192, 188, 191});
        var result = run(AggregationPeriod.FIFTEEN_MINUTES, alert(PriceCondition.below(of(200)), "2027-03-11T17:00", 205, false));
        assertEquals(1, result.hits().size());
        assertEquals(0, of(190).compareTo(result.hits().getFirst().price()), "there was no price at the mark itself");
        assertEquals(time("2027-03-12T09:00"), result.hits().getFirst().time());
    }

    @Test
    void theCandleTheWatchingEndedInCountsOnlyWithItsEnd() {
        market.candles(AggregationPeriod.FIFTEEN_MINUTES, "2027-03-12T09:00", new double[]{205, 206, 199, 203});
        var before = run(AggregationPeriod.FIFTEEN_MINUTES, alert(PriceCondition.below(of(200)), "2027-03-12T09:10", 203, false));
        assertTrue(before.hits().isEmpty(), "the low may have been before the alarm was set");
        var after = run(AggregationPeriod.FIFTEEN_MINUTES, alert(PriceCondition.below(of(204)), "2027-03-12T09:10", 205, false));
        assertEquals(1, after.hits().size());
    }

    @Test
    void aCloseCountsAtTheEndOfItsDayOnly() {
        market.candles(AggregationPeriod.ONE_DAY, "2027-03-08T00:00", new double[]{205, 210, 204, 208}, new double[]{208, 209, 195, 204},
                new double[]{204, 205, 198, 199}, new double[]{199, 203, 197, 202});
        var alert = alert(PriceCondition.below(of(200)).closing(), "2027-03-08T20:00", 208, false);
        var result = run(AggregationPeriod.ONE_DAY, alert);
        assertEquals(1, result.hits().size());
        assertEquals("schließt unter 200,00 €", result.hits().getFirst().headline());
        assertEquals("2027-03-10T17:40", result.hits().getFirst().time().atZone(BERLIN).toLocalDateTime().toString());
    }

    @Test
    void theDayOfAPercentageBeginsAnewEveryMorning() {
        market.candles(AggregationPeriod.ONE_DAY, "2027-03-09T00:00", new double[]{100, 100, 100, 100}, new double[]{100, 101, 96, 97}, new double[]{97, 97, 92, 93});
        market.candles(AggregationPeriod.FIFTEEN_MINUTES, "2027-03-10T09:00", new double[]{100, 100, 97, 97});
        market.candles(AggregationPeriod.FIFTEEN_MINUTES, "2027-03-11T09:00", new double[]{96, 96, 95, 95}, new double[]{95, 95, 91, 93});
        var result = run(AggregationPeriod.FIFTEEN_MINUTES,
                alert(new ChangeCondition(ChangeCondition.Since.TODAY, ChangeCondition.Direction.DOWN, of(5)), "2027-03-10T08:00", 100, true));
        assertEquals(1, result.hits().size(), "over both days together it was more, on one day only once");
        assertEquals(time("2027-03-11T09:00").plus(Duration.ofMinutes(25)), result.hits().getFirst().time());
        assertEquals("heute −6,2 %", result.hits().getFirst().headline());
    }

    @Test
    void theMarkFollowsTheHighestPrice() {
        market.candles(AggregationPeriod.FIFTEEN_MINUTES, "2027-03-12T09:00", new double[]{100, 110, 100, 110}, new double[]{110, 110, 104, 105});
        var result = run(AggregationPeriod.FIFTEEN_MINUTES, alert(new TrailingCondition(of(5)), "2027-03-12T08:00", 100, false));
        assertEquals(1, result.hits().size());
        assertEquals(0, of(104.5).compareTo(result.hits().getFirst().price()));
    }

    @Test
    void aNewHighIsToldOnceADay() {
        double[][] days = new double[60][];
        for (int i = 0; i < days.length; i++) days[i] = new double[]{100, 101, 99, 100};
        market.candles(AggregationPeriod.ONE_DAY, "2026-12-16T00:00", days);
        List<Candle> known = candles(AggregationPeriod.ONE_DAY).stream().filter(day -> day.time().isBefore(time("2027-03-11T00:00"))).toList();
        market.candles.remove(AggregationPeriod.ONE_DAY);
        market.candles(AggregationPeriod.FIFTEEN_MINUTES, "2027-03-11T09:00", new double[]{100, 103, 100, 102}, new double[]{102, 104, 101, 104});
        market.candles(AggregationPeriod.FIFTEEN_MINUTES, "2027-03-12T09:00", new double[]{104, 106, 104, 105});
        List<Candle> all = new ArrayList<>(known);
        all.add(new Candle(time("2027-03-11T00:00"), of(100), of(104), of(100), of(104), 100));
        var replay = new AlertReplay(AggregationPeriod.FIFTEEN_MINUTES, candles(AggregationPeriod.FIFTEEN_MINUTES),
                Map.of(AggregationPeriod.ONE_DAY, all), market.calendar(VENUE), now);
        var result = replay.run(alert(new ExtremeCondition(true), "2027-03-11T08:00", 100, true));
        assertEquals(List.of("2027-03-11", "2027-03-12"),
                result.hits().stream().map(hit -> hit.time().atZone(BERLIN).toLocalDate().toString()).toList());
    }
}
