package com.aresstack.aitrader.domain.alerts.conditions;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertField;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import com.aresstack.aitrader.domain.alerts.AlertMemory;
import com.aresstack.aitrader.domain.alerts.AlertNeed;
import com.aresstack.aitrader.domain.alerts.Distance;
import com.aresstack.aitrader.domain.alerts.Finding;
import com.aresstack.aitrader.domain.alerts.Situation;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** A new high or low of the last 52 weeks; for an alarm for every time at most once a day. */
public record ExtremeCondition(boolean high) implements AlertCondition {
    public static final String KIND = "extreme";
    private static final int SESSIONS = 262;

    @Override public String kind() {
        return KIND;
    }

    @Override public Map<String, String> settings() {
        return Map.of("side", high ? "high" : "low");
    }

    @Override public String text(Alert alert) {
        return high ? "neues 52-Wochen-Hoch" : "neues 52-Wochen-Tief";
    }

    @Override public Set<AlertNeed> needs() {
        return Set.of(AlertNeed.PRICE, AlertNeed.bars(AggregationPeriod.ONE_DAY, SESSIONS));
    }

    /** The highest (or lowest) price of the finished days; empty until they are loaded. */
    @Override public Optional<BigDecimal> mark(Situation now) {
        List<Candle> days = now.bars(AggregationPeriod.ONE_DAY);
        int end = days.size() - (now.running(AggregationPeriod.ONE_DAY) ? 1 : 0);
        Instant from = now.time().atZone(now.zone()).minus(52, ChronoUnit.WEEKS).toInstant();
        BigDecimal found = null;
        for (int i = 0; i < end; i++) {
            Candle day = days.get(i);
            if (day.time().isBefore(from)) continue;
            BigDecimal value = high ? day.high() : day.low();
            if (found == null || (high ? value.compareTo(found) > 0 : value.compareTo(found) < 0)) found = value;
        }
        return Optional.ofNullable(found);
    }

    private Mark.Way way() {
        return high ? Mark.Way.UP : Mark.Way.DOWN;
    }

    /** The old extreme itself is no new one: the price has to go beyond it. */
    private BigDecimal beyond(BigDecimal mark) {
        return mark.add(high ? new BigDecimal("0.0001") : new BigDecimal("-0.0001"));
    }

    /** Once a day is enough: a price that goes on rising makes a new high with every trade. */
    private static boolean told(Situation now) {
        return now.memory().get("done").filter(now.day().toString()::equals).isPresent();
    }

    @Override public Optional<Distance> distance(Situation now) {
        return mark(now).flatMap(mark -> now.price().flatMap(spot -> Mark.distance(spot.price(), beyond(mark), way())))
                .map(left -> told(now) ? new Distance(left.percent(), Mark.TOLD) : left);
    }

    @Override public String already(Situation now) {
        if (told(now)) return "Das ist heute schon gemeldet. Es zählt wieder ab dem nächsten Handelstag.";
        return mark(now).flatMap(mark -> now.price().map(spot -> Mark.already(spot.price(), beyond(mark), way()))).orElse("");
    }

    @Override public Finding check(Situation now) {
        AlertMemory memory = now.memory();
        BigDecimal mark = mark(now).orElse(null);
        if (mark == null || now.price().isEmpty()) return Finding.nothing(memory);
        BigDecimal price = now.price().get().price();
        String today = now.day().toString();
        if (!today.equals(memory.get("day").orElse(null))) {
            boolean first = memory.get("day").isEmpty();
            memory = memory.with("day", today);
            memory = first ? Mark.forget(memory) : Mark.fresh(memory, way());
        } else if (told(now)) {
            return Finding.nothing(memory);
        }
        Mark.Step step = Mark.step(memory, price, beyond(mark), way());
        if (!step.crossed()) return Finding.nothing(step.memory());
        return Finding.hit(new Finding.Hit(price, text(now.alert()),
                high ? "ist auf ein neues 52-Wochen-Hoch gestiegen" : "ist auf ein neues 52-Wochen-Tief gefallen"),
                step.memory().with("done", today));
    }

    /** "52-Wochen-Hoch oder -Tief" in the list of kinds. */
    public static final class Kind implements AlertKind {
        @Override public String id() {
            return KIND;
        }

        @Override public String label() {
            return "52-Wochen-Hoch oder -Tief";
        }

        @Override public String group() {
            return CHART;
        }

        @Override public List<AlertField> fields() {
            return List.of(AlertField.choice("side", "", "high", AlertField.option("high", "neues Hoch"), AlertField.option("low", "neues Tief")));
        }

        @Override public AlertCondition read(Map<String, String> settings) {
            return new ExtremeCondition(!"low".equals(settings.get("side")));
        }
    }
}
