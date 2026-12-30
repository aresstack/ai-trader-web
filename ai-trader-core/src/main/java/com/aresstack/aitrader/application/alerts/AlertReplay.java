package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertHit;
import com.aresstack.aitrader.domain.alerts.AlertNeed;
import com.aresstack.aitrader.domain.alerts.Finding;
import com.aresstack.aitrader.domain.alerts.Spot;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Goes through the time nobody watched, as if its prices came in one after the other: the first price of a
 * candle, its two extremes, its last one. The conditions cannot tell the difference to live prices.
 */
final class AlertReplay {
    /**
     * @param alert watched up to the end of the replay
     * @param hits  how often it went off, oldest first
     */
    record Result(Alert alert, List<AlertHit> hits) {
    }

    private final AggregationPeriod step;
    private final List<Candle> path;
    private final Map<AggregationPeriod, List<Candle>> loaded;
    private final TradingCalendar calendar;
    private final Instant now;

    /**
     * @param step   period of the candles in {@code path}
     * @param path   the time that was missed, oldest first
     * @param loaded candles the conditions look at, with enough of them before the missed time
     */
    AlertReplay(AggregationPeriod step, List<Candle> path, Map<AggregationPeriod, List<Candle>> loaded, TradingCalendar calendar, Instant now) {
        this.step = step;
        this.path = path;
        this.loaded = loaded;
        this.calendar = calendar;
        this.now = now;
    }

    Result run(Alert start) {
        return new Run(start).go();
    }

    private final class Run {
        private final Instant from;
        private final Instant end;
        private final Map<AggregationPeriod, Bars> bars = new EnumMap<>(AggregationPeriod.class);
        private final List<AlertHit> hits = new ArrayList<>();
        private Alert alert;
        private BigDecimal before;

        Run(Alert alert) {
            this.alert = alert;
            this.from = alert.watchedUntil();
            this.end = alert.until() != null && alert.until().isBefore(now) ? alert.until() : now;
            for (AlertNeed need : alert.condition().needs()) {
                if (need instanceof AlertNeed.Bars wanted) {
                    bars.put(wanted.period(), Bars.replay(wanted.period(), calendar, loaded.getOrDefault(wanted.period(), List.of()), from));
                }
            }
        }

        Result go() {
            // The look before anything was missed: what had closed by then is known, not new.
            if (!bars.isEmpty()) look(from, null, false);
            LocalDate day = null;
            for (Candle candle : path) {
                if (done()) break;
                Instant opens = opens(candle), closes = closes(candle);
                if (!closes.isAfter(from) || !opens.isBefore(end)) continue;
                LocalDate today = calendar.dayOf(candle.time());
                if (day != null && !today.equals(day)) dayOver(day);
                day = today;
                follow(candle, opens, closes);
            }
            if (day != null && !done()) dayOver(day);
            return new Result(alert.watched(end), hits);
        }

        private void follow(Candle candle, Instant opens, Instant closes) {
            BigDecimal volume = candle.volume() == null ? BigDecimal.ZERO : candle.volume();
            if (opens.isBefore(from)) {
                // Its extremes may lie before the time that was missed; only its end is certain to belong to it.
                price(closes, candle.close(), volume, true);
                return;
            }
            Duration third = Duration.ofSeconds((Duration.between(opens, closes).toSeconds() + 1) / 3);
            boolean rising = candle.close().compareTo(candle.open()) >= 0;
            price(opens, candle.open(), BigDecimal.ZERO, true);
            price(opens.plus(third), rising ? candle.low() : candle.high(), BigDecimal.ZERO, false);
            price(opens.plus(third.multipliedBy(2)), rising ? candle.high() : candle.low(), BigDecimal.ZERO, false);
            price(closes, candle.close(), volume, false);
        }

        /** @param real a price that was made at that very moment; inside a candle the way there leads through the mark */
        private void price(Instant time, BigDecimal price, BigDecimal volume, boolean real) {
            if (price == null || price.signum() <= 0 || done() || time.isAfter(end)) return;
            for (Bars candles : bars.values()) candles.price(time, price, volume);
            look(time, price, !real);
            before = price;
        }

        private void dayOver(LocalDate day) {
            Instant over = Bars.end(AggregationPeriod.ONE_DAY, calendar, day.atStartOfDay(calendar.zone()).toInstant());
            if (bars.isEmpty() || over.isAfter(end) || !over.isAfter(from)) return;
            for (Bars candles : bars.values()) candles.until(over);
            look(over, before, false);
        }

        private boolean done() {
            return !alert.on();
        }

        private void look(Instant time, BigDecimal price, boolean through) {
            Optional<Spot> spot = Optional.ofNullable(price).map(value -> Spot.of(value, time));
            if (alert.createdPrice() == null && price != null) alert = alert.setAt(price);
            BigDecimal mark = through ? alert.condition().mark(moment(time, spot)).orElse(null) : null;
            Finding finding = alert.condition().check(moment(time, spot));
            if (finding.hit().isEmpty()) {
                alert = alert.with(finding.memory());
                return;
            }
            Finding.Hit hit = finding.hit().get();
            if (mark != null && before != null && between(mark, before, price)) hit = hit.at(mark);
            AlertHit missed = AlertHit.of(hit, time, true);
            hits.add(missed);
            alert = alert.hit(missed, finding.memory());
        }

        private Moment moment(Instant time, Optional<Spot> spot) {
            return new Moment(time, calendar.zone(), alert, spot, bars, List.of());
        }

        private static boolean between(BigDecimal mark, BigDecimal one, BigDecimal other) {
            return mark.compareTo(one.min(other)) > 0 && mark.compareTo(one.max(other)) < 0;
        }
    }

    private Instant opens(Candle candle) {
        if (step != AggregationPeriod.ONE_DAY) return candle.time();
        LocalDate day = calendar.dayOf(candle.time());
        return day.atTime(calendar.sessionOpen(day)).atZone(calendar.zone()).toInstant();
    }

    /** The last second of a candle; the running one ends now. */
    private Instant closes(Candle candle) {
        Instant end = step == AggregationPeriod.ONE_DAY ? calendar.sessionEnd(calendar.dayOf(candle.time())) : candle.time().plus(step.length());
        Instant last = end.minusSeconds(1);
        return last.isAfter(now) ? now : last;
    }
}
