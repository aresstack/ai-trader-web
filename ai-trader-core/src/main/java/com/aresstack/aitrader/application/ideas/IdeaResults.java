package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import com.aresstack.aitrader.domain.trader.TraderProfile;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * The balance of the idea book: what became of the ideas altogether, by the source that found them and by who
 * wrote them down. Ideas put aside count like all others.
 *
 * @param sources one line per idea source that ever took part, the most frequent first
 * @param authors  one line per author: the program's rules and each advisor
 * @param products what following every idea with the share, a warrant, a knock-out or a certificate would have
 *                 brought; empty before the first idea ended
 */
public record IdeaResults(Line all, List<Line> sources, List<Line> authors, List<ProductLine> products) {
    /**
     * The closed ideas followed with one kind of product.
     *
     * @param closed how many ended
     * @param gains  how many of them with a gain
     * @param mean   mean result in percent of the money put in: after costs for the share, after the gap between
     *               ask and bid for the others
     * @param worst  the worst single result in percent
     */
    public record ProductLine(TraderProfile.Product product, int closed, int gains, double mean, double worst) {
        public boolean enough() {
            return closed >= Line.ENOUGH;
        }

        public double gainRate() {
            return gains * 100.0 / closed;
        }
    }

    /**
     * @param open    ideas still running
     * @param targets closed ideas that reached the target
     * @param stops   closed ideas that ended at the stop
     * @param expired closed ideas whose time ran out
     * @param gains   closed ideas that ended with a gain after costs
     * @param mean    mean result after costs of the closed ideas, in percent; NaN without any
     * @param market  what the market did meanwhile, in the mean, in percent; NaN without a comparison
     */
    public record Line(String id, String name, int open, int targets, int stops, int expired, int gains, double mean, double market) {
        /** Closed ideas from which on a rate says something. */
        public static final int ENOUGH = 15;

        public int closed() {
            return targets + stops + expired;
        }

        public boolean enough() {
            return closed() >= ENOUGH;
        }

        /** Share of the closed ideas that reached the target, in percent. */
        public double hitRate() {
            return closed() == 0 ? Double.NaN : targets * 100.0 / closed();
        }

        /** Share of the closed ideas that ended with a gain after costs, in percent. */
        public double gainRate() {
            return closed() == 0 ? Double.NaN : gains * 100.0 / closed();
        }

        /** Percentage points better than the market per idea; NaN without a comparison. */
        public double advantage() {
            return mean - market;
        }
    }

    /**
     * How the closed ideas added up until the end of a day, when the same amount went into each of them.
     *
     * @param ideas  sum of their results after costs, in percent of that amount
     * @param market the same amounts in the market over the same days; {@code NaN} without a comparison
     */
    public record Point(LocalDate day, double ideas, double market) {
    }

    /** The course of the closed ideas, a point for every day on which one ended, the oldest first. */
    public static List<Point> course(Collection<IdeaEntry> entries) {
        Map<LocalDate, double[]> days = new TreeMap<>();
        boolean compared = false;
        for (IdeaEntry entry : entries) {
            IdeaOutcome outcome = entry.outcome();
            if (!outcome.closed()) continue;
            double[] sums = days.computeIfAbsent(outcome.day(), day -> new double[2]);
            sums[0] += outcome.afterCosts();
            if (outcome.market() == null) continue;
            sums[1] += outcome.market();
            compared = true;
        }
        List<Point> points = new ArrayList<>();
        double ideas = 0, market = 0;
        for (Map.Entry<LocalDate, double[]> day : days.entrySet()) {
            ideas += day.getValue()[0];
            market += day.getValue()[1];
            points.add(new Point(day.getKey(), ideas, compared ? market : Double.NaN));
        }
        return points;
    }

    public IdeaResults {
        sources = List.copyOf(sources);
        authors = List.copyOf(authors);
        products = List.copyOf(products);
    }

    public Optional<Line> source(String id) {
        return sources.stream().filter(line -> line.id().equals(id)).findFirst();
    }

    public Optional<Line> author(String id) {
        return authors.stream().filter(line -> line.id().equals(id)).findFirst();
    }

    /**
     * @param sourceName what the user calls a source; asked with its id
     * @param authorName what the user calls an author; asked with its id
     */
    public static IdeaResults of(Collection<IdeaEntry> entries, Function<String, String> sourceName, Function<String, String> authorName) {
        Set<String> sources = new LinkedHashSet<>(), authors = new LinkedHashSet<>();
        for (IdeaEntry entry : entries) {
            sources.addAll(entry.idea().sources());
            authors.add(entry.idea().author());
        }
        return new IdeaResults(line("", "Alle Ideen", entries),
                lines(sources, sourceName, id -> entries.stream().filter(entry -> entry.idea().sources().contains(id)).toList()),
                lines(authors, authorName, id -> entries.stream().filter(entry -> entry.idea().author().equals(id)).toList()), products(entries));
    }

    private static List<ProductLine> products(Collection<IdeaEntry> entries) {
        List<ProductLine> lines = new ArrayList<>();
        for (TraderProfile.Product kind : TraderProfile.Product.values()) {
            List<Double> results = new ArrayList<>();
            for (IdeaEntry entry : entries) {
                // Only ideas written down with their products, so that all lines tell about the same ideas.
                if (entry.open() || entry.outcome().products().isEmpty()) continue;
                if (kind == TraderProfile.Product.SHARE) results.add(entry.outcome().afterCosts());
                else entry.outcome().product(kind).ifPresent(outcome -> results.add(outcome.percent()));
            }
            if (results.isEmpty()) continue;
            lines.add(new ProductLine(kind, results.size(), (int) results.stream().filter(result -> result > 0).count(),
                    results.stream().mapToDouble(Double::doubleValue).average().orElseThrow(), results.stream().mapToDouble(Double::doubleValue).min().orElseThrow()));
        }
        return lines;
    }

    private static List<Line> lines(Set<String> ids, Function<String, String> name, Function<String, List<IdeaEntry>> mine) {
        List<Line> lines = new ArrayList<>();
        for (String id : ids) lines.add(line(id, name.apply(id), mine.apply(id)));
        lines.sort(Comparator.comparingInt((Line line) -> line.closed()).reversed().thenComparing(Line::name));
        return lines;
    }

    private static Line line(String id, String name, Collection<IdeaEntry> entries) {
        int open = 0, targets = 0, stops = 0, expired = 0, gains = 0, compared = 0;
        double sum = 0, market = 0;
        for (IdeaEntry entry : entries) {
            IdeaOutcome outcome = entry.outcome();
            switch (outcome.state()) {
                case OPEN -> open++;
                case TARGET -> targets++;
                case STOP -> stops++;
                case EXPIRED -> expired++;
            }
            if (!outcome.closed()) continue;
            if (outcome.afterCosts() > 0) gains++;
            sum += outcome.afterCosts();
            if (outcome.market() != null) {
                market += outcome.market();
                compared++;
            }
        }
        int closed = targets + stops + expired;
        return new Line(id, name == null || name.isBlank() ? id : name, open, targets, stops, expired, gains,
                closed == 0 ? Double.NaN : sum / closed, compared == 0 ? Double.NaN : market / compared);
    }
}
