package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaRun;
import com.aresstack.aitrader.application.ideas.IdeaSource;
import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.application.ideas.MarketDays;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.TrackRecord;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ideas from rules over daily prices. Each run measures the rules on the whole stored history of every security it
 * sees and hands today's signals out together with that measurement. What was computed for a security is kept until
 * its prices change, so only the first run after a new trading day takes its time.
 */
final class RuleSource implements IdeaSource {
    /** A signal from the last closes can still be followed; the program is not open every evening. */
    private static final int FRESH = 3;
    private static final int LEAST_BARS = 60;
    private static final double MANY_RULES = 3;

    /** What the rules made of one security, valid while its bars stay the same. */
    private record Known(LocalDate last, int size, double sum, Map<String, Cases> cases, Map<String, Signal> newest) {
        static double sum(List<DailyBar> bars) {
            double sum = 0;
            for (DailyBar bar : bars) sum += bar.close().doubleValue();
            return sum;
        }
    }

    private record Found(ChartRule rule, Candidate candidate) {
    }

    private final String id;
    private final String name;
    private final String description;
    private final List<ChartRule> rules;
    private final Map<String, Known> known = new ConcurrentHashMap<>();

    RuleSource(String id, String name, String description, List<ChartRule> rules) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.rules = List.copyOf(rules);
    }

    @Override public String id() {
        return id;
    }

    @Override public String name() {
        return name;
    }

    @Override public String description() {
        return description;
    }

    @Override public Search begin(IdeaRun run) {
        return new Search() {
            private final Map<String, Tally> totals = new HashMap<>();
            private final List<Found> found = new ArrayList<>();
            private final List<Candidate> waiting = new ArrayList<>();

            @Override public void look(IdeaStock stock) {
                if (stock.size() < LEAST_BARS) return;
                LocalDate today = MarketDays.today(stock.security().market(), run.now());
                Known mine = known.compute(stock.security().key(), (key, before) -> fits(before, stock) ? before : examine(stock));
                mine.cases().forEach((rule, cases) -> totals.computeIfAbsent(rule, key -> new Tally()).add(cases));
                for (ChartRule rule : rules) {
                    Signal signal = mine.newest().get(rule.id());
                    if (signal != null) found.add(new Found(rule, candidate(stock, rule, signal, today)));
                    else rule.waiting(Course.of(stock), stock.security(), today).ifPresent(waiting::add);
                }
            }

            @Override public List<Candidate> finish() {
                List<Candidate> all = new ArrayList<>(waiting);
                for (Found one : found) {
                    Tally tally = totals.get(one.rule().id());
                    TrackRecord record = tally == null ? null : tally.record(one.rule().name());
                    Candidate judged = judged(one, record);
                    if (judged != null) all.add(judged);
                }
                return all;
            }
        };
    }

    private static boolean fits(Known before, IdeaStock stock) {
        return before != null && before.size() == stock.size() && before.last().equals(stock.last().orElseThrow().session())
                && before.sum() == Known.sum(stock.bars());
    }

    private Known examine(IdeaStock stock) {
        Course course = Course.of(stock);
        Map<String, Cases> cases = new HashMap<>();
        Map<String, Signal> newest = new HashMap<>();
        for (ChartRule rule : rules) {
            List<Signal> signals = rule.signals(course);
            if (signals.isEmpty()) continue;
            Cases mine = RuleReplay.of(course, signals);
            if (mine.count() > 0) cases.put(rule.id(), mine);
            Signal last = signals.getLast();
            // A price that has left the range between stop and target since has decided the signal already.
            if (course.last() - last.index() < FRESH && last.ratio(course.close[course.last()]) > 0) newest.put(rule.id(), last);
        }
        return new Known(course.day(course.last()), course.size(), Known.sum(stock.bars()), cases, newest);
    }

    private Candidate candidate(IdeaStock stock, ChartRule rule, Signal signal, LocalDate today) {
        Course course = Course.of(stock);
        Candidate.Builder idea = Candidate.lead(id, stock.security(), IdeaDirection.RISING, signal.horizon())
                .levels(PriceLevels.of(course.close[course.last()], signal.stop(), signal.target()));
        rule.explain(course, signal, stock.security(), idea, today);
        return idea.build();
    }

    /**
     * A rule that has to prove itself speaks only when it did better than buying on any day. Without that proof a
     * formation may still support an idea of somebody else; it is worth half then. The proof is stricter than usual,
     * because among dozens of rules measured at once some always look good by luck.
     */
    private static Candidate judged(Found one, TrackRecord record) {
        Candidate idea = one.candidate();
        if (one.rule().standsAlone() || record != null && record.proven(MANY_RULES)) {
            return new Candidate(idea.source(), idea.security(), idea.direction(), Candidate.Role.LEAD, idea.horizon(), idea.levels(), idea.lapses(),
                    idea.reasons(), idea.objections(), idea.dates(), record, null);
        }
        if (!one.rule().supportsUnproven() || record != null && record.enough() && record.advantage() <= 0) return null;
        return new Candidate(idea.source(), idea.security(), idea.direction(), Candidate.Role.SUPPORT, idea.horizon(), null, "",
                idea.reasons().stream().map(reason -> reason.worth(reason.points() / 2)).toList(), idea.objections(), idea.dates(), null, null);
    }

    /** What the rules achieved on everything seen so far, by rule; for the documentation and the tests. */
    Map<String, TrackRecord> records() {
        Map<String, Tally> totals = new HashMap<>();
        known.values().forEach(one -> one.cases().forEach((rule, cases) -> totals.computeIfAbsent(rule, key -> new Tally()).add(cases)));
        Map<String, TrackRecord> records = new HashMap<>();
        for (ChartRule rule : rules) if (totals.containsKey(rule.id())) records.put(rule.id(), totals.get(rule.id()).record(rule.name()));
        return records;
    }
}
