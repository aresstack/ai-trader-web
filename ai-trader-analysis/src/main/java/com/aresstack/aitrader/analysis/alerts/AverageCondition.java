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
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The price comes to a moving average. The average is the one the chart draws, its running candle included, so
 * the alarm goes off where the user sees the two lines meet, and at most once in a candle.
 *
 * @param average  a moving average with its period
 * @param atClose  counts only what a candle closes at
 * @param evidence how often such a crossing was right so far; asked only when there is one
 */
public record AverageCondition(Side side, IndicatorSpec average, AlertBars bars, boolean atClose, Supplier<Evidence> evidence) implements AlertCondition {
    public static final String KIND = "average";
    private static final String CLOSED = "closed", CANDLE = "candle", WENT = "went";
    private static final Set<IndicatorType> AVERAGES = Set.of(IndicatorType.SMA, IndicatorType.EMA, IndicatorType.WMA);

    public AverageCondition {
        Objects.requireNonNull(side, "side");
        Objects.requireNonNull(average, "average");
        Objects.requireNonNull(evidence, "evidence");
        if (!AVERAGES.contains(average.type())) throw new IllegalArgumentException("Das ist kein gleitender Durchschnitt: " + average.label());
        bars.need(period(average));
    }

    private static int period(IndicatorSpec average) {
        return average.intValue("period");
    }

    @Override public String kind() {
        return KIND;
    }

    @Override public Map<String, String> settings() {
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("side", side.value());
        settings.put(KIND, value(average));
        bars.write(settings);
        if (atClose) settings.put("when", "close");
        return settings;
    }

    private static String value(IndicatorSpec average) {
        return average.type().name().toLowerCase(Locale.ROOT) + "-" + period(average);
    }

    @Override public String text(Alert alert) {
        return side.word() + " " + average.label() + " " + bars.chart() + (!atClose ? "" : bars == AlertBars.DAY ? " zum Tagesschluss" : " zum Kerzenschluss");
    }

    @Override public Set<AlertNeed> needs() {
        return Set.of(AlertNeed.PRICE, AlertNeed.bars(bars.period(), count()));
    }

    /** An exponential average remembers more than its period; after three of them the rest no longer shows. */
    private int count() {
        int period = period(average);
        return average.type() == IndicatorType.EMA ? Math.max(3 * period, period + 60) : period + 2;
    }

    /** Where the average is now; the line in the chart moves with it. */
    @Override public Optional<BigDecimal> mark(Situation now) {
        return at(Readings.last(average, Readings.newest(bars.candles(now), count() + 1)));
    }

    private static Optional<BigDecimal> at(double value) {
        return Double.isNaN(value) || value <= 0 ? Optional.empty() : Optional.of(AlertText.rounded(BigDecimal.valueOf(value)));
    }

    @Override public Optional<Distance> distance(Situation now) {
        return mark(now).flatMap(line -> now.price().flatMap(spot -> atClose ? Distance.of(spot.price(), line) : Mark.distance(spot.price(), line, side.way())));
    }

    @Override public String already(Situation now) {
        return mark(now).flatMap(line -> now.price().map(spot -> Mark.already(spot.price(), line, side.way()))).orElse("");
    }

    @Override public String missing(Situation now) {
        return !bars.candles(now).isEmpty() && mark(now).isEmpty() ? "Kursverlauf zu kurz" : "";
    }

    @Override public int went(Alert alert) {
        return alert.memory().number(WENT).map(BigDecimal::signum).orElse(0);
    }

    @Override public Finding check(Situation now) {
        return atClose ? closes(now) : touches(now);
    }

    private Finding touches(Situation now) {
        AlertMemory memory = now.memory();
        BigDecimal line = mark(now).orElse(null);
        if (line == null || now.price().isEmpty()) return Finding.nothing(memory);
        BigDecimal price = now.price().get().price();
        Mark.Step step = Mark.step(Mark.since(memory, now.alert().createdPrice(), line), price, line, side.way());
        String candle = bars.candles(now).getLast().time().toString();
        // A price that swings around its average has told what there is to tell in this candle.
        if (!step.crossed() || step.memory().get(CANDLE).filter(candle::equals).isPresent()) return Finding.nothing(step.memory());
        return hit(now.alert(), price, line, step.up(), step.memory().with(CANDLE, candle));
    }

    private Finding hit(Alert alert, BigDecimal price, BigDecimal line, boolean up, AlertMemory memory) {
        String word = side == Side.REACHED && !atClose ? "bei " : up ? "über " : "unter ";
        String headline = (atClose ? "schließt " : "") + word + average.label() + " (" + AlertText.price(line, alert.currency()) + ")";
        String sentence = atClose ? "hat " + word + named() + " geschlossen"
                : side == Side.REACHED ? "hat " + named() + " erreicht" : "ist " + word + named() + (up ? " gestiegen" : " gefallen");
        String record = bars == AlertBars.DAY ? Readings.record(evidence, alert, EvidenceIds.indicator(value(average), up)) : "";
        return Finding.hit(new Finding.Hit(price, headline, sentence, record), memory.with(WENT, up ? "1" : "-1"));
    }

    /** "den 200-Tage-Durchschnitt", "den exponentiellen 50-Stunden-Durchschnitt", "den SMA 50 im 5-Minuten-Chart" */
    private String named() {
        if (bars != AlertBars.DAY && bars != AlertBars.HOUR) return "den " + average.label() + " " + bars.chart();
        String way = switch (average.type()) {
            case EMA -> "exponentiellen ";
            case WMA -> "gewichteten ";
            default -> "";
        };
        return "den " + way + period(average) + (bars == AlertBars.DAY ? "-Tage-Durchschnitt" : "-Stunden-Durchschnitt");
    }

    /** Every finished candle is looked at once. Only a crossing counts: one candle on this side, the next on the other. */
    private Finding closes(Situation now) {
        List<Candle> closed = bars.closed(now);
        AlertMemory memory = now.memory();
        Instant looked = memory.get(CLOSED).map(Instant::parse).orElse(null);
        // What had closed when the alarm was set is known; the first look only remembers it.
        if (closed.isEmpty()) return Finding.nothing(looked == null && !bars.candles(now).isEmpty() ? memory.with(CLOSED, Instant.EPOCH.toString()) : memory);
        Candle last = closed.getLast();
        if (looked != null && !last.time().isAfter(looked)) return Finding.nothing(memory);
        memory = memory.with(CLOSED, last.time().toString());
        if (looked == null) return Finding.nothing(memory);
        int fresh = (int) closed.stream().filter(candle -> candle.time().isAfter(looked)).count();
        closed = Readings.newest(closed, count() + fresh);
        double[] line = Readings.line(average, closed);
        for (int i = closed.size() - 1; i > 0 && closed.get(i).time().isAfter(looked); i--) {
            double before = closed.get(i - 1).close().doubleValue() - line[i - 1], after = closed.get(i).close().doubleValue() - line[i];
            boolean up = before <= 0 && after > 0, down = before >= 0 && after < 0;
            if (side == Side.ABOVE ? up : side == Side.BELOW ? down : up || down) {
                return hit(now.alert(), closed.get(i).close(), at(line[i]).orElseThrow(), up, memory);
            }
        }
        return Finding.nothing(memory);
    }

    /** "Gleitender Durchschnitt" in the list of kinds. */
    public static final class Kind implements AlertKind {
        private static final Pattern WRITTEN = Pattern.compile("(sma|ema|wma|gd)?[^a-z0-9]*(\\d{1,3})", Pattern.CASE_INSENSITIVE);
        private final Supplier<Evidence> evidence;

        /** @param evidence the measured track records, asked for at every hit */
        public Kind(Supplier<Evidence> evidence) {
            this.evidence = Objects.requireNonNull(evidence, "evidence");
        }

        @Override public String id() {
            return KIND;
        }

        @Override public String label() {
            return "Gleitender Durchschnitt";
        }

        @Override public String group() {
            return CHART;
        }

        @Override public List<AlertField> fields() {
            List<AlertField.Choice> averages = new ArrayList<>();
            for (int period : new int[] {20, 38, 50, 100, 200}) averages.add(option(IndicatorType.SMA, period));
            for (int period : new int[] {9, 20, 50, 100, 200}) averages.add(option(IndicatorType.EMA, period));
            return List.of(
                    AlertField.choice("side", "", Side.ABOVE.value(), AlertField.option(Side.ABOVE.value(), "Kurs " + Side.ABOVE.label()),
                            AlertField.option(Side.BELOW.value(), "Kurs " + Side.BELOW.label()), AlertField.option(Side.REACHED.value(), "Kurs " + Side.REACHED.label())),
                    AlertField.choice(KIND, "", "sma-200", averages.toArray(AlertField.Choice[]::new)),
                    AlertBars.field(),
                    AlertField.choice("when", "", "now", AlertField.option("now", "sofort"), AlertField.option("close", "zum Kerzenschluss")));
        }

        private static AlertField.Choice option(IndicatorType type, int period) {
            IndicatorSpec average = IndicatorSpec.of(type).with("period", period);
            return AlertField.option(value(average), average.label());
        }

        @Override public Optional<String> impossible(Map<String, String> settings, String field) {
            IndicatorSpec average = average(settings);
            return AlertBars.read(settings).impossible(period(average), field, average.label());
        }

        /** Takes what an advisor writes as well: "SMA 200", "EMA50", "200". */
        @Override public AlertCondition read(Map<String, String> settings) {
            return new AverageCondition(Side.read(settings.getOrDefault("side", "")), average(settings), AlertBars.read(settings), "close".equals(settings.get("when")), evidence);
        }

        private static IndicatorSpec average(Map<String, String> settings) {
            String wanted = settings.getOrDefault(KIND, "").strip();
            Matcher written = WRITTEN.matcher(wanted.isEmpty() ? "sma-200" : wanted);
            if (!written.matches()) throw new IllegalArgumentException("Diesen Durchschnitt gibt es nicht: " + wanted);
            String name = written.group(1) == null || written.group(1).equalsIgnoreCase("gd") ? "SMA" : written.group(1);
            return IndicatorSpec.of(IndicatorType.parse(name).orElseThrow()).with("period", Integer.parseInt(written.group(2)));
        }
    }
}
