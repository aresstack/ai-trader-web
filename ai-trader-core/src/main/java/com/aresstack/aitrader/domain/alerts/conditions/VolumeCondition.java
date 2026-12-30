package com.aresstack.aitrader.domain.alerts.conditions;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertField;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import com.aresstack.aitrader.domain.alerts.AlertMemory;
import com.aresstack.aitrader.domain.alerts.AlertNeed;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.Distance;
import com.aresstack.aitrader.domain.alerts.Finding;
import com.aresstack.aitrader.domain.alerts.Situation;
import com.aresstack.aitrader.domain.alerts.Spot;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;

/** Far more is traded today than on a usual day of the last four weeks; at most once a day. */
public record VolumeCondition(BigDecimal times) implements AlertCondition {
    public static final String KIND = "volume";
    private static final int DAYS = 20;

    public VolumeCondition {
        if (times == null || times.compareTo(BigDecimal.ONE) <= 0) {
            throw new IllegalArgumentException("Das Vielfache muss größer als 1 sein.");
        }
    }

    @Override public String kind() {
        return KIND;
    }

    @Override public Map<String, String> settings() {
        return Map.of("times", times.toPlainString());
    }

    @Override public String text(Alert alert) {
        return AlertText.number(times) + "-mal so viel Handel wie üblich";
    }

    @Override public Set<AlertNeed> needs() {
        return Set.of(AlertNeed.PRICE, AlertNeed.bars(AggregationPeriod.ONE_DAY, DAYS + 1));
    }

    /** Today's trading as a multiple of the usual day; empty without both numbers. */
    private OptionalDouble share(Situation now) {
        List<Candle> days = now.bars(AggregationPeriod.ONE_DAY);
        boolean running = now.running(AggregationPeriod.ONE_DAY);
        int end = days.size() - (running ? 1 : 0);
        double sum = 0;
        int counted = 0;
        for (int i = end - 1; i >= 0 && counted < DAYS; i--) {
            BigDecimal volume = days.get(i).volume();
            if (volume == null || volume.signum() <= 0) continue;
            sum += volume.doubleValue();
            counted++;
        }
        BigDecimal today = now.price().map(Spot::dayVolume).orElse(null);
        if (today == null && running) today = days.get(end).volume();
        if (counted < 5 || today == null) return OptionalDouble.empty();
        return OptionalDouble.of(today.doubleValue() / (sum / counted));
    }

    @Override public Optional<Distance> distance(Situation now) {
        OptionalDouble share = share(now);
        if (share.isEmpty()) return Optional.empty();
        double left = Math.max(0, 1 - share.getAsDouble() / times.doubleValue()) * 100;
        return Optional.of(new Distance(left, "heute " + AlertText.number(BigDecimal.valueOf(Math.round(share.getAsDouble() * 10) / 10d)) + "-mal"));
    }

    @Override public Finding check(Situation now) {
        AlertMemory memory = now.memory();
        OptionalDouble share = share(now);
        if (share.isEmpty()) return Finding.nothing(memory);
        String today = now.day().toString();
        if (memory.get("done").filter(today::equals).isPresent()) return Finding.nothing(memory);
        boolean there = share.getAsDouble() >= times.doubleValue();
        if (memory.get("day").isEmpty()) {
            // Already so on the day it is set: the user sees that, it is no news.
            return Finding.nothing(memory.with("day", today).with("done", there ? today : null));
        }
        if (!there) return Finding.nothing(memory);
        String size = AlertText.number(BigDecimal.valueOf(Math.round(share.getAsDouble() * 10) / 10d));
        return Finding.hit(new Finding.Hit(now.price().map(Spot::price).orElse(null), size + "-mal so viel Handel wie üblich",
                "wird heute ungewöhnlich stark gehandelt, " + size + "-mal so viel wie üblich"), memory.with("day", today).with("done", today));
    }

    /** "Ungewöhnlich viel Handel" in the list of kinds. */
    public static final class Kind implements AlertKind {
        @Override public String id() {
            return KIND;
        }

        @Override public String label() {
            return "Ungewöhnliches Volumen";
        }

        @Override public String group() {
            return CHART;
        }

        @Override public List<AlertField> fields() {
            return List.of(AlertField.number("times", "", "2", "-mal so viel wie üblich"));
        }

        @Override public Optional<String> unavailable(Instrument instrument) {
            return instrument.isIndex() ? Optional.of("Ein Index hat kein eigenes Handelsvolumen.") : Optional.empty();
        }

        @Override public AlertCondition read(Map<String, String> settings) {
            return new VolumeCondition(AlertText.readPositive(settings.get("times"), "Das Vielfache"));
        }
    }
}
