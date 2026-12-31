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
    /** Fewer days say nothing about what is usual. */
    private static final int ENOUGH = 5;

    public VolumeCondition {
        if (times == null || times.compareTo(BigDecimal.ONE) <= 0) {
            throw new IllegalArgumentException("Das Vielfache muss größer als 1 sein.");
        }
    }

    @Override public String kind() {
        return KIND;
    }

    @Override public Map<String, String> settings() {
        return Map.of("times", AlertText.plain(times));
    }

    @Override public String text(Alert alert) {
        return AlertText.number(times) + "-mal so viel Handel wie üblich";
    }

    @Override public Set<AlertNeed> needs() {
        return Set.of(AlertNeed.PRICE, AlertNeed.bars(AggregationPeriod.ONE_DAY, DAYS + 1));
    }

    /** Trading of the last days that are over, the newest first; days without any are none. */
    private static List<BigDecimal> usual(Situation now) {
        List<Candle> days = now.bars(AggregationPeriod.ONE_DAY);
        int end = days.size() - (now.running(AggregationPeriod.ONE_DAY) ? 1 : 0);
        return days.subList(0, end).reversed().stream().map(Candle::volume).filter(volume -> volume != null && volume.signum() > 0).limit(DAYS).toList();
    }

    private static BigDecimal today(Situation now) {
        BigDecimal named = now.price().map(Spot::dayVolume).orElse(null);
        return named != null || !now.running(AggregationPeriod.ONE_DAY) ? named : now.bars(AggregationPeriod.ONE_DAY).getLast().volume();
    }

    /** Today's trading as a multiple of the usual day; empty without both numbers. */
    private OptionalDouble share(Situation now) {
        List<BigDecimal> usual = usual(now);
        BigDecimal today = today(now);
        if (usual.size() < ENOUGH || today == null) return OptionalDouble.empty();
        return OptionalDouble.of(today.doubleValue() / usual.stream().mapToDouble(BigDecimal::doubleValue).average().orElseThrow());
    }

    /** Some venues name prices without saying how much was traded; there it would wait for ever. */
    @Override public String missing(Situation now) {
        List<Candle> days = now.bars(AggregationPeriod.ONE_DAY);
        if (days.isEmpty() || usual(now).size() >= ENOUGH) return "";
        return days.stream().allMatch(day -> day.volume() == null || day.volume().signum() == 0) ? "kein Volumen von diesem Handelsplatz" : "Kursverlauf zu kurz";
    }

    @Override public Optional<Distance> distance(Situation now) {
        OptionalDouble share = share(now);
        if (share.isEmpty()) return Optional.empty();
        double left = Math.max(0, 1 - share.getAsDouble() / times.doubleValue()) * 100;
        return Optional.of(new Distance(left, "heute " + AlertText.number(BigDecimal.valueOf(Math.round(share.getAsDouble() * 10) / 10d)) + "-mal"));
    }

    /** Also once it has been told today. */
    @Override public String already(Situation now) {
        OptionalDouble share = share(now);
        boolean told = now.memory().get("done").filter(now.day().toString()::equals).isPresent();
        return !told && (share.isEmpty() || share.getAsDouble() < times.doubleValue()) ? "" : "Heute wird schon so viel gehandelt. Es zählt ab dem nächsten Handelstag.";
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
            return instrument.isIndex() ? Optional.of("ein Index hat kein Volumen") : Optional.empty();
        }

        @Override public AlertCondition read(Map<String, String> settings) {
            return new VolumeCondition(AlertText.readPositive(settings.get("times"), "Das Vielfache"));
        }
    }
}
