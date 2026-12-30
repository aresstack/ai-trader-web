package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.analysis.indicator.IndicatorEngine;
import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.analysis.pattern.PatternRules;
import com.aresstack.aitrader.analysis.pattern.PatternSettings;
import com.aresstack.aitrader.application.evidence.ShareSignals;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Situation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.TreeMap;

/**
 * Everything that is measured, and the way to find it in a price history. One catalogue is used by
 * several threads at once.
 */
public final class SignalCatalog {
    private final List<SignalSource> sources;
    private final List<EvidenceSubject> subjects;
    private final Map<String, EvidenceSubject> byId = new HashMap<>();
    private String rules;

    SignalCatalog(List<SignalSource> sources) {
        this.sources = List.copyOf(sources);
        List<EvidenceSubject> all = new ArrayList<>();
        for (SignalSource source : sources) all.addAll(source.subjects());
        all.sort(java.util.Comparator.comparing(EvidenceSubject::family));
        this.subjects = Collections.unmodifiableList(all);
        for (EvidenceSubject subject : all) byId.put(subject.id(), subject);
    }

    /** The whole catalogue with the tolerances the application recognises patterns with at the moment. */
    public static SignalCatalog standard() {
        return standard(PatternRules.inForce());
    }

    /** Pullbacks, chart formations, candlestick patterns, indicator signals, trends and strategies. */
    public static SignalCatalog standard(PatternSettings patterns) {
        IndicatorEngine engine = new Ta4jIndicatorEngine();
        return new SignalCatalog(List.of(new PriceSubjects(engine), new PatternSubjects(patterns), new IndicatorSubjects(engine),
                new TrendSubjects(), new StrategySubjects(engine, patterns)));
    }

    public List<EvidenceSubject> subjects() {
        return subjects;
    }

    public Optional<EvidenceSubject> subject(String id) {
        return Optional.ofNullable(byId.get(id));
    }

    /** Works through one history: the days of every signal, the trend of each day and the prices an outcome needs. */
    public ShareSignals examine(PriceHistory prices) {
        int n = prices.size();
        float[] open = new float[n];
        float[] close = new float[n];
        for (int i = 0; i < n; i++) {
            open[i] = (float) prices.open(i);
            close[i] = (float) prices.close(i);
        }
        return new ShareSignals(prices.isin(), prices.name(), prices.market().id(), prices.stamp(), prices.days(), open, close,
                TrendState.of(prices.closes()), find(prices));
    }

    /** Per signal the indices of the days whose close gave it, ascending and each once. */
    Map<String, int[]> find(PriceHistory prices) {
        Map<String, Days> found = new LinkedHashMap<>();
        for (SignalSource source : sources) source.find(prices, (subject, index) -> found.computeIfAbsent(subject, key -> new Days()).add(index));
        Map<String, int[]> signals = new TreeMap<>();
        found.forEach((subject, days) -> signals.put(subject, days.sorted()));
        return signals;
    }

    private static final class Days {
        private int[] values = new int[16];
        private int size;

        void add(int index) {
            if (size == values.length) values = Arrays.copyOf(values, size * 2);
            values[size++] = index;
        }

        int[] sorted() {
            return Arrays.stream(values, 0, size).sorted().distinct().toArray();
        }
    }

    /**
     * Fingerprint of the rules: the signals they find in a fixed invented history. When a pattern, an
     * indicator or a strategy is changed anywhere in the application, the finds change with it, and
     * whatever was measured by the old rules is recognised as outdated without anyone having to
     * remember it. What the user has chosen counts by itself, as not every choice shows in that history.
     */
    public synchronized String rules() {
        if (rules == null) {
            long hash = 17;
            for (EvidenceSubject subject : subjects) hash = 31 * hash + subject.id().hashCode();
            for (SignalSource source : sources) hash = 31 * hash + source.choices().hashCode();
            for (Map.Entry<String, int[]> entry : find(probe()).entrySet()) {
                hash = 31 * hash + entry.getKey().hashCode();
                hash = 31 * hash + Arrays.hashCode(entry.getValue());
            }
            rules = Long.toHexString(hash);
        }
        return rules;
    }

    /** Six years of invented daily prices with calm and wild stretches, always the same. */
    private static PriceHistory probe() {
        Random random = new Random(20261230);
        List<DailyBar> bars = new ArrayList<>();
        LocalDate day = LocalDate.of(2018, 1, 1);
        double close = 100;
        for (int i = 0; i < 1500; i++) {
            double wild = 0.008 + 0.012 * (1 + Math.sin(i / 90.0)) / 2;
            double open = close * (1 + 0.4 * wild * random.nextGaussian());
            double next = open * (1 + wild * random.nextGaussian() + 0.0004 * Math.sin(i / 200.0) * 5);
            if (random.nextInt(120) == 0) next *= 0.93;
            double high = Math.max(open, next) * (1 + 0.6 * wild * Math.abs(random.nextGaussian()));
            double low = Math.min(open, next) * (1 - 0.6 * wild * Math.abs(random.nextGaussian()));
            double volume = 1_000_000 * Math.exp(0.5 * random.nextGaussian());
            bars.add(new DailyBar(day.plusDays(i), price(open), price(high), price(low), price(next), BigDecimal.valueOf((long) volume)));
            close = next;
        }
        return PriceHistory.of("PROBE", "", Situation.Market.ANY, bars, LocalDate.MAX, List.of());
    }

    private static BigDecimal price(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }
}
