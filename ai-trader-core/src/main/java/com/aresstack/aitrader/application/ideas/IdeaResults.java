package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * The balance of the idea book: what became of the ideas altogether, by the source that found them and by who
 * wrote them down. Ideas put aside count like all others.
 *
 * @param sources one line per idea source that ever took part, the most frequent first
 * @param authors one line per author: the program's rules and each advisor
 */
public record IdeaResults(Line all, List<Line> sources, List<Line> authors) {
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

    public IdeaResults {
        sources = List.copyOf(sources);
        authors = List.copyOf(authors);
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
                lines(authors, authorName, id -> entries.stream().filter(entry -> entry.idea().author().equals(id)).toList()));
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
