package com.aresstack.aitrader.analysis.alerts;

import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceIds;
import com.aresstack.aitrader.domain.Candle;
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
import com.aresstack.aitrader.domain.alerts.conditions.Mark;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition.Side;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The relative strength index rises above or falls below a level. The user sees a price for it as well: the one at
 * which the index gets there, worked back from the candles so far.
 *
 * @param above    whether it has to rise above the level; else it has to fall below it
 * @param level    between 0 and 100
 * @param atClose  counts only the value at which a candle closes
 * @param evidence how often such a value was right so far; asked only when it is there
 */
public record RsiCondition(boolean above, BigDecimal level, int period, AlertBars bars, boolean atClose, Supplier<Evidence> evidence) implements AlertCondition {
    public static final String KIND = "rsi";
    static final int USUAL = 14;
    private static final String CLOSED = "closed", CANDLE = "candle", WENT = "went";
    /** So far the index has to come back before it counts again; it moves by a point all the time. */
    private static final double AWAY = 2;

    public RsiCondition {
        Objects.requireNonNull(evidence, "evidence");
        if (level == null || level.signum() <= 0 || level.compareTo(BigDecimal.valueOf(100)) >= 0) {
            throw new IllegalArgumentException("Der RSI liegt zwischen 0 und 100.");
        }
        if (period < 2 || period > 50) throw new IllegalArgumentException("Der RSI rechnet mit 2 bis 50 Kerzen.");
        bars.need(period);
    }

    @Override public String kind() {
        return KIND;
    }

    @Override public Map<String, String> settings() {
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("side", (above ? Side.ABOVE : Side.BELOW).value());
        settings.put("level", AlertText.plain(level));
        if (period != USUAL) settings.put("period", String.valueOf(period));
        bars.write(settings);
        if (atClose) settings.put("when", "close");
        return settings;
    }

    private String name() {
        return period == USUAL ? "RSI" : "RSI (" + period + ")";
    }

    private String word() {
        return above ? "über " : "unter ";
    }

    @Override public String text(Alert alert) {
        return name() + " " + word() + AlertText.number(level) + " " + bars.chart() + (!atClose ? "" : bars == AlertBars.DAY ? " zum Tagesschluss" : " zum Kerzenschluss");
    }

    @Override public Set<AlertNeed> needs() {
        return Set.of(AlertNeed.PRICE, AlertNeed.bars(bars.period(), count()));
    }

    /** The index remembers the moves before its period, too; after so many candles the rest no longer shows. */
    private int count() {
        return bars == AlertBars.DAY ? period * 12 : period * 5;
    }

    private IndicatorSpec spec() {
        return IndicatorSpec.of(IndicatorType.RSI).with("period", period);
    }

    private OptionalDouble value(Situation now) {
        double value = Readings.last(spec(), Readings.newest(bars.candles(now), count() + 1));
        return Double.isNaN(value) ? OptionalDouble.empty() : OptionalDouble.of(value);
    }

    /**
     * The price at which the index gets to the level in the running candle. The engine weighs gains against losses,
     * and only the last move of both depends on the price; two trial prices give away how much there is of each.
     */
    @Override public Optional<BigDecimal> mark(Situation now) {
        List<Candle> closed = Readings.newest(bars.closed(now), count());
        if (closed.size() <= period) return Optional.empty();
        double last = closed.getLast().close().doubleValue(), trial = last * 0.05, target = level.doubleValue() / 100;
        double still = share(closed, last), up = share(closed, last + trial), down = share(closed, last - trial);
        double all = up > still ? trial * (1 - up) / (up - still) : down < still ? trial * down / (still - down) : 0;
        if (!(all > 0)) return Optional.empty();
        double gains = still * all;
        double price = target >= still ? last + (target * all - gains) / (1 - target) : last - (gains / target - all);
        if (!(price > 0) || Double.isInfinite(price)) return Optional.empty();
        // At the very cent that is shown the level is reached.
        int digits = price < 10 ? 4 : 2;
        BigDecimal exact = BigDecimal.valueOf(price);
        return Optional.of(exact.setScale(digits, above ? RoundingMode.CEILING : RoundingMode.FLOOR));
    }

    /** The index as a share of one if the next candle closed at this price. */
    private double share(List<Candle> closed, double price) {
        return Readings.last(spec(), Readings.closing(closed, price)) / 100;
    }

    /** The index itself is what the user knows; the way of the price only puts the nearest first. */
    @Override public Optional<Distance> distance(Situation now) {
        OptionalDouble value = value(now);
        if (value.isEmpty()) return Optional.empty();
        double way = mark(now).flatMap(mark -> now.price().flatMap(spot -> Distance.of(spot.price(), mark))).map(Distance::percent).orElse(Double.MAX_VALUE);
        return Optional.of(new Distance(way, name() + " " + Math.round(value.getAsDouble())));
    }

    @Override public String already(Situation now) {
        OptionalDouble value = value(now);
        if (value.isEmpty() || !Mark.beyond(BigDecimal.valueOf(value.getAsDouble()), level, above ? Mark.Way.UP : Mark.Way.DOWN)) return "";
        return "Der RSI steht schon bei " + Math.round(value.getAsDouble()) + ". Es zählt, sobald er von " + (above ? "unten" : "oben") + " wiederkommt.";
    }

    @Override public String missing(Situation now) {
        return !bars.candles(now).isEmpty() && value(now).isEmpty() ? "Kursverlauf zu kurz" : "";
    }

    @Override public int went(Alert alert) {
        return alert.memory().number(WENT).map(BigDecimal::signum).orElse(0);
    }

    @Override public Finding check(Situation now) {
        return atClose ? closes(now) : reaches(now);
    }

    private Finding reaches(Situation now) {
        AlertMemory memory = now.memory();
        OptionalDouble value = value(now);
        if (value.isEmpty() || now.price().isEmpty()) return Finding.nothing(memory);
        Mark.Step step = Mark.step(memory, BigDecimal.valueOf(value.getAsDouble()), level, above ? Mark.Way.UP : Mark.Way.DOWN, AWAY);
        String candle = bars.candles(now).getLast().time().toString();
        if (!step.crossed() || step.memory().get(CANDLE).filter(candle::equals).isPresent()) return Finding.nothing(step.memory());
        return hit(now.alert(), now.price().get().price(), value.getAsDouble(), step.memory().with(CANDLE, candle));
    }

    private Finding hit(Alert alert, BigDecimal price, double value, AlertMemory memory) {
        String mark = AlertText.number(level);
        String detail = name() + " " + AlertText.number(BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP)) + " " + bars.chart();
        // Only the usual levels are measured.
        boolean usual = period == USUAL && bars == AlertBars.DAY && level.compareTo(BigDecimal.valueOf(above ? 70 : 30)) == 0;
        String record = usual ? Readings.record(evidence, alert, EvidenceIds.indicator(KIND, above)) : "";
        return Finding.hit(new Finding.Hit(price, name() + " " + word() + mark, "ist im " + name() + " " + word() + mark + (above ? " gestiegen" : " gefallen"),
                record.isEmpty() ? detail : detail + ". " + record), memory.with(WENT, above ? "1" : "-1"));
    }

    /** Every finished candle is looked at once: this one beyond the level, the one before it not. */
    private Finding closes(Situation now) {
        List<Candle> closed = bars.closed(now);
        AlertMemory memory = now.memory();
        Instant looked = memory.get(CLOSED).map(Instant::parse).orElse(null);
        if (closed.isEmpty()) return Finding.nothing(looked == null && !bars.candles(now).isEmpty() ? memory.with(CLOSED, Instant.EPOCH.toString()) : memory);
        Candle last = closed.getLast();
        if (looked != null && !last.time().isAfter(looked)) return Finding.nothing(memory);
        memory = memory.with(CLOSED, last.time().toString());
        if (looked == null) return Finding.nothing(memory);
        int fresh = (int) closed.stream().filter(candle -> candle.time().isAfter(looked)).count();
        closed = Readings.newest(closed, count() + fresh);
        double[] line = Readings.line(spec(), closed);
        for (int i = closed.size() - 1; i > 0 && closed.get(i).time().isAfter(looked); i--) {
            double before = line[i - 1] - level.doubleValue(), after = line[i] - level.doubleValue();
            if (above ? before <= 0 && after > 0 : before >= 0 && after < 0) return hit(now.alert(), closed.get(i).close(), line[i], memory);
        }
        return Finding.nothing(memory);
    }

    /** "RSI" in the list of kinds. */
    public static final class Kind implements AlertKind {
        private final Supplier<Evidence> evidence;

        /** @param evidence the measured track records, asked for at every hit */
        public Kind(Supplier<Evidence> evidence) {
            this.evidence = Objects.requireNonNull(evidence, "evidence");
        }

        @Override public String id() {
            return KIND;
        }

        @Override public String label() {
            return "RSI";
        }

        @Override public String group() {
            return CHART;
        }

        @Override public List<AlertField> fields() {
            return List.of(
                    AlertField.choice("side", "", Side.BELOW.value(), AlertField.option(Side.BELOW.value(), Side.BELOW.label()),
                            AlertField.option(Side.ABOVE.value(), Side.ABOVE.label())),
                    AlertField.number("level", "RSI", "30", "").presetWhen("side", Side.ABOVE.value(), "70"),
                    AlertBars.field(),
                    AlertField.choice("when", "", "now", AlertField.option("now", "sofort"), AlertField.option("close", "zum Kerzenschluss")));
        }

        @Override public AlertCondition read(Map<String, String> settings) {
            boolean above = Side.ABOVE.value().equalsIgnoreCase(settings.getOrDefault("side", ""));
            String level = settings.getOrDefault("level", "").isBlank() ? above ? "70" : "30" : settings.get("level");
            String period = settings.getOrDefault("period", "");
            return new RsiCondition(above, AlertText.read(level, "Der RSI"), period.isBlank() ? USUAL : AlertText.read(period, "Die Periode").intValue(),
                    AlertBars.read(settings), "close".equals(settings.get("when")), evidence);
        }
    }
}
