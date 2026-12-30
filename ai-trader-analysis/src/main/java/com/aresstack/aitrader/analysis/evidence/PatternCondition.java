package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.pattern.PatternRegistry;
import com.aresstack.aitrader.analysis.pattern.PatternSeries;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceText;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertField;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import com.aresstack.aitrader.domain.alerts.AlertMemory;
import com.aresstack.aitrader.domain.alerts.AlertNeed;
import com.aresstack.aitrader.domain.alerts.Finding;
import com.aresstack.aitrader.domain.alerts.Situation;
import com.aresstack.aitrader.domain.product.ProductKinds;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * A pattern is complete on the daily chart: a certain one, or any that is read as a reason to buy
 * or to sell. Every day is looked at once, when it is over, with the rules the chart uses. The
 * notice also says how often the pattern was right so far, as far as that is measured.
 *
 * @param wanted   {@link #BUY}, {@link #SELL} or the id of a {@link PatternKind}
 * @param evidence the track records; asked only when a pattern has shown
 */
public record PatternCondition(String wanted, Supplier<Evidence> evidence) implements AlertCondition {
    public static final String KIND = "pattern";
    /** Any pattern that is read as a reason to buy, except the single candles that come every few days. */
    public static final String BUY = "buy";
    /** The same for selling. */
    public static final String SELL = "sell";
    private static final String CLOSED = "closed";
    /** Enough for the widest formation, the move before it and the time it may take to break out. */
    private static final int DAYS = 400;
    private static final Set<PatternKind> EVERY = EnumSet.allOf(PatternKind.class);

    public PatternCondition {
        Objects.requireNonNull(evidence, "evidence");
        if (!BUY.equals(wanted) && !SELL.equals(wanted) && PatternKind.byId(wanted).isEmpty()) {
            throw new IllegalArgumentException("Dieses Muster gibt es nicht: " + wanted);
        }
    }

    @Override public String kind() {
        return KIND;
    }

    @Override public Map<String, String> settings() {
        return Map.of(KIND, wanted);
    }

    @Override public String text(Alert alert) {
        return label(wanted) + " im Tageschart";
    }

    private static String label(String wanted) {
        return BUY.equals(wanted) ? "Kaufmuster" : SELL.equals(wanted) ? "Verkaufsmuster" : PatternKind.byId(wanted).map(PatternKind::label).orElse(wanted);
    }

    @Override public Set<AlertNeed> needs() {
        return Set.of(AlertNeed.PRICE, AlertNeed.bars(AggregationPeriod.ONE_DAY, DAYS));
    }

    /** A pattern is about a shape; where the price went since the alarm was set says nothing about it. */
    @Override public int went(Alert alert) {
        return 0;
    }

    @Override public Finding check(Situation now) {
        List<Candle> days = now.bars(AggregationPeriod.ONE_DAY);
        AlertMemory memory = now.memory();
        int count = days.size() - (now.running(AggregationPeriod.ONE_DAY) ? 1 : 0);
        Instant looked = memory.get(CLOSED).map(Instant::parse).orElse(null);
        // What was there when the alarm was set is no news; the first look only remembers it.
        if (looked == null) return days.isEmpty() ? Finding.nothing(memory) : Finding.nothing(closed(memory, days, count));
        if (count <= 0 || !days.get(count - 1).time().isAfter(looked)) return Finding.nothing(memory);
        List<PatternMatch> found = shown(days.subList(0, count), looked);
        memory = closed(memory, days, count);
        return found.isEmpty() ? Finding.nothing(memory) : Finding.hit(hit(now.alert(), days.get(count - 1), found), memory);
    }

    private static AlertMemory closed(AlertMemory memory, List<Candle> days, int count) {
        return memory.with(CLOSED, (count <= 0 ? Instant.EPOCH : days.get(count - 1).time()).toString());
    }

    /** The patterns that became complete on the days after the last look, formations before candles. */
    private List<PatternMatch> shown(List<Candle> days, Instant looked) {
        List<PatternMatch> shown = new ArrayList<>();
        // Always the whole catalogue, as the chart does it: some shapes step back for others.
        for (PatternMatch match : PatternRegistry.standard().detect(PatternSeries.of(days), EVERY)) {
            int complete = complete(match);
            if (complete >= 0 && days.get(complete).time().isAfter(looked) && fits(match)) shown.add(match);
        }
        shown.sort((one, other) -> Boolean.compare(candle(one.kind()), candle(other.kind())));
        return shown;
    }

    /** The day on which the pattern counts: a formation only once a close has confirmed it. -1 as long as it does not. */
    private static int complete(PatternMatch match) {
        if (candle(match.kind()) || PatternSubjects.directedFromStart(match.kind())) return match.knownIndex();
        return match.confirmed() ? match.resolvedIndex() : -1;
    }

    private boolean fits(PatternMatch match) {
        PatternKind kind = match.kind();
        if (kind.id().equals(wanted)) return true;
        if (kind.frequent() || PatternSubjects.directedFromStart(kind)) return false;
        return match.direction() == (BUY.equals(wanted) ? PatternDirection.BULLISH : SELL.equals(wanted) ? PatternDirection.BEARISH : null);
    }

    private static boolean candle(PatternKind kind) {
        return kind.category() == PatternCategory.CANDLE;
    }

    private Finding.Hit hit(Alert alert, Candle day, List<PatternMatch> found) {
        Set<String> names = new LinkedHashSet<>();
        for (PatternMatch match : found) names.add(match.kind().label());
        String text = "zeigt " + said(found.get(0), List.copyOf(names));
        return new Finding.Hit(day.close(), text, text, record(alert, found.get(0)));
    }

    /** "ein Kaufmuster: Doppelboden", "Kaufmuster: Doppelboden und Hammer", "einen Aufwärtstrend". */
    private static String said(PatternMatch first, List<String> names) {
        boolean up = first.direction() == PatternDirection.BULLISH;
        if (first.kind() == PatternKind.AUTO_TREND) return up ? "einen Aufwärtstrend" : "einen Abwärtstrend";
        if (first.kind() == PatternKind.ELLIOTT_WAVE) return "eine Elliott-Welle " + (up ? "aufwärts" : "abwärts");
        String reading = up ? "Kaufmuster" : first.direction() == PatternDirection.BEARISH ? "Verkaufsmuster" : "Muster";
        return (names.size() == 1 ? "ein " : "") + reading + ": " + listed(names);
    }

    private static String listed(List<String> names) {
        if (names.size() == 1) return names.get(0);
        return String.join(", ", names.subList(0, names.size() - 1)) + " und " + names.get(names.size() - 1);
    }

    /** "Nach 10 Tagen in 54 % höher (sonst 52 %), 214 Fälle"; empty while too little is measured. */
    private String record(Alert alert, PatternMatch match) {
        Evidence measured = evidence.get();
        Instrument share = alert.instrument();
        if (measured == null) return "";
        return measured.closest(PatternSubjects.of(match), share == null ? com.aresstack.aitrader.domain.evidence.Situation.ANY : measured.situation(share.isin()))
                .filter(report -> report.headline().enough()).map(EvidenceText::brief).orElse("");
    }

    /** "Muster erkannt" in the list of kinds. */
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
            return "Muster erkannt";
        }

        @Override public String group() {
            return CHART;
        }

        @Override public List<AlertField> fields() {
            List<AlertField.Choice> choices = new ArrayList<>();
            choices.add(AlertField.option(BUY, "ein Kaufmuster"));
            choices.add(AlertField.option(SELL, "ein Verkaufsmuster"));
            for (PatternKind kind : PatternKind.values()) choices.add(AlertField.option(kind.id(), kind.label()));
            return List.of(AlertField.choice(KIND, "", BUY, choices.toArray(AlertField.Choice[]::new)));
        }

        @Override public Optional<String> unavailable(Instrument instrument) {
            return ProductKinds.derived(instrument) ? Optional.of("nur beim Basiswert") : Optional.empty();
        }

        @Override public boolean repeats() {
            return true;
        }

        /** Takes the id, and from an advisor also the name: "Hammer", "double bottom". */
        @Override public AlertCondition read(Map<String, String> settings) {
            String wanted = settings.getOrDefault(KIND, "").strip();
            if (wanted.isEmpty()) wanted = BUY;
            if (!wanted.equals(BUY) && !wanted.equals(SELL) && PatternKind.byId(wanted).isEmpty()) wanted = named(wanted);
            return new PatternCondition(wanted, evidence);
        }

        private static String named(String text) {
            if (text.equalsIgnoreCase("Kaufmuster") || text.equalsIgnoreCase("ein Kaufmuster")) return BUY;
            if (text.equalsIgnoreCase("Verkaufsmuster") || text.equalsIgnoreCase("ein Verkaufsmuster")) return SELL;
            List<PatternKind> kinds = PatternKind.search(text);
            for (PatternKind kind : kinds) if (kind.label().equalsIgnoreCase(text) || kind.englishName().equalsIgnoreCase(text)) return kind.id();
            return kinds.size() == 1 ? kinds.get(0).id() : text;
        }
    }
}
