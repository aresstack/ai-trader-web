package com.aresstack.aitrader.analysis.alerts;

import com.aresstack.aitrader.analysis.evidence.IndicatorSignals;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertField;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import com.aresstack.aitrader.domain.alerts.AlertMemory;
import com.aresstack.aitrader.domain.alerts.AlertNeed;
import com.aresstack.aitrader.domain.alerts.Finding;
import com.aresstack.aitrader.domain.alerts.Situation;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * An indicator gives one of the signals whose track record is measured: the MACD crosses its signal line, the average
 * of 50 days that of 200. It counts at the close of a candle, as it was measured.
 *
 * @param evidence how often the signal was right so far; asked only when it has shown
 */
public record SignalCondition(EvidenceSubject signal, AlertBars bars, Supplier<Evidence> evidence) implements AlertCondition {
    public static final String KIND = "signal";
    private static final String CLOSED = "closed", PREFIX = "indicator/";
    /** Candles after the first value, so that it is known on which side of its line the indicator stood. */
    private static final int BEFORE = 100;

    public SignalCondition {
        Objects.requireNonNull(signal, "signal");
        Objects.requireNonNull(evidence, "evidence");
        bars.need(IndicatorSignals.warmUp(signal.id()));
    }

    @Override public String kind() {
        return KIND;
    }

    @Override public Map<String, String> settings() {
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put(KIND, value(signal));
        bars.write(settings);
        return settings;
    }

    private static String value(EvidenceSubject signal) {
        return signal.id().substring(PREFIX.length());
    }

    /** "Goldenes Kreuz" without what it consists of. */
    private static String name(EvidenceSubject signal) {
        int colon = signal.label().indexOf(": ");
        return colon < 0 ? signal.label() : signal.label().substring(0, colon);
    }

    @Override public String text(Alert alert) {
        return name(signal) + " " + bars.chart();
    }

    @Override public Set<AlertNeed> needs() {
        return Set.of(AlertNeed.PRICE, AlertNeed.bars(bars.period(), count()));
    }

    private int count() {
        return IndicatorSignals.warmUp(signal.id()) + BEFORE;
    }

    @Override public String missing(Situation now) {
        return !bars.candles(now).isEmpty() && bars.closed(now).size() <= IndicatorSignals.warmUp(signal.id()) ? "Kursverlauf zu kurz" : "";
    }

    /** A signal is read as a hint where the price goes; where it went since the alarm was set says nothing about it. */
    @Override public int went(Alert alert) {
        return signal.expectation() == Expectation.HIGHER ? 1 : signal.expectation() == Expectation.LOWER ? -1 : 0;
    }

    @Override public Finding check(Situation now) {
        List<Candle> closed = bars.closed(now);
        AlertMemory memory = now.memory();
        Instant looked = memory.get(CLOSED).map(Instant::parse).orElse(null);
        // What had shown when the alarm was set is no news; the first look only remembers how far that was.
        if (closed.isEmpty()) return Finding.nothing(looked == null && !bars.candles(now).isEmpty() ? memory.with(CLOSED, Instant.EPOCH.toString()) : memory);
        Candle last = closed.getLast();
        if (looked != null && !last.time().isAfter(looked)) return Finding.nothing(memory);
        memory = memory.with(CLOSED, last.time().toString());
        if (looked == null) return Finding.nothing(memory);
        int fresh = (int) closed.stream().filter(candle -> candle.time().isAfter(looked)).count();
        List<Candle> seen = Readings.newest(closed, count() + fresh);
        List<Integer> given = IndicatorSignals.given(signal.id(), seen);
        if (given.isEmpty() || !seen.get(given.getLast()).time().isAfter(looked)) return Finding.nothing(memory);
        String record = bars == AlertBars.DAY ? Readings.record(evidence, now.alert(), signal.id()) : "";
        return Finding.hit(new Finding.Hit(seen.get(given.getLast()).close(), signal.label(), "zeigt " + reading() + ": " + signal.label(),
                record.isEmpty() ? Character.toUpperCase(bars.chart().charAt(0)) + bars.chart().substring(1) : record), memory);
    }

    private String reading() {
        return switch (signal.expectation()) {
            case HIGHER -> "ein Kaufsignal";
            case LOWER -> "ein Verkaufssignal";
            default -> "ein Signal";
        };
    }

    /** "Signal eines Indikators" in the list of kinds. */
    public static final class Kind implements AlertKind {
        /** What has kinds of its own, with settings a signal does not have. */
        private static final Set<String> ELSEWHERE = Set.of("sma-20", "sma-50", "sma-200", "ema-20", "wma-14", "rsi");
        private final Supplier<Evidence> evidence;
        private final List<EvidenceSubject> signals;

        /** @param evidence the measured track records, asked for at every hit */
        public Kind(Supplier<Evidence> evidence) {
            this.evidence = Objects.requireNonNull(evidence, "evidence");
            // Whoever buys looks for the signals that speak for it first.
            this.signals = IndicatorSignals.all().stream().filter(signal -> !ELSEWHERE.contains(value(signal).substring(0, value(signal).lastIndexOf('/'))))
                    .sorted((one, other) -> Boolean.compare(one.expectation() != Expectation.HIGHER, other.expectation() != Expectation.HIGHER)).toList();
        }

        @Override public String id() {
            return KIND;
        }

        @Override public String label() {
            return "Signal eines Indikators";
        }

        @Override public String group() {
            return CHART;
        }

        @Override public List<AlertField> fields() {
            return List.of(AlertField.choice(KIND, "", "macd/up", signals.stream().map(signal -> AlertField.option(value(signal), name(signal))).toArray(AlertField.Choice[]::new)),
                    AlertBars.field());
        }

        @Override public boolean repeats() {
            return true;
        }

        @Override public Optional<String> impossible(Map<String, String> settings, String field) {
            EvidenceSubject signal = signal(settings.getOrDefault(KIND, ""));
            return AlertBars.read(settings).impossible(IndicatorSignals.warmUp(signal.id()), field, name(signal));
        }

        /** Takes the id, and from an advisor also the name: "Goldenes Kreuz". */
        @Override public AlertCondition read(Map<String, String> settings) {
            return new SignalCondition(signal(settings.getOrDefault(KIND, "")), AlertBars.read(settings), evidence);
        }

        private EvidenceSubject signal(String wanted) {
            String text = wanted.isBlank() ? "macd/up" : wanted.strip();
            return signals.stream().filter(signal -> value(signal).equalsIgnoreCase(text) || signal.id().equalsIgnoreCase(text)).findFirst()
                    .or(() -> signals.stream().filter(signal -> name(signal).equalsIgnoreCase(text) || signal.label().equalsIgnoreCase(text)).findFirst())
                    .orElseThrow(() -> new IllegalArgumentException("Dieses Signal gibt es nicht: " + text));
        }
    }
}
