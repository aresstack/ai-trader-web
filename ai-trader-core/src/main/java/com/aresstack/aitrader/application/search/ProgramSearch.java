package com.aresstack.aitrader.application.search;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Finds what the program itself has to offer by the words people have for it: "news" finds the window "Nachrichten",
 * "dunkel" the colours, "theta" the term in the glossary. Nobody has to know in which menu something is.
 *
 * <p>Features make their entries known with {@link #register}. How well an entry fits is decided here alone, word by
 * word with {@link Words}, so all kinds of entries are weighed alike.
 */
public final class ProgramSearch {
    private static final Logger LOG = Logger.getLogger(ProgramSearch.class.getName());
    /** More than that nobody reads; who does not find it types another letter. */
    private static final int MOST = 30;
    /** What it is worth that the title begins with what was typed. */
    private static final double BEGINS = 2;

    /** How sure it is that an entry is meant, the surest first. */
    public enum Closeness {
        /** Its title is what was typed. */
        NAMED,
        /** Another word for it is what was typed. */
        CALLED,
        /** Every word typed belongs to it. */
        FITS,
        /** It only looks alike: a slip of the keyboard, or just some of the words. */
        GUESS
    }

    public record Hit(ProgramEntry entry, Closeness closeness) {
        /** Whether what was typed is a name of the entry and not only a part of one. */
        public boolean exact() {
            return closeness == Closeness.NAMED || closeness == Closeness.CALLED;
        }
    }

    private record Source(String id, int order, SearchProvider provider) {
    }

    private record Ranked(Hit hit, double score) {
    }

    private static final Comparator<Ranked> BEST_FIRST = Comparator.comparing((Ranked ranked) -> ranked.hit().closeness())
            .thenComparing(Comparator.comparingDouble(Ranked::score).reversed());

    private volatile List<Source> sources = List.of();

    /**
     * @param id    names the feature; registering the same id again replaces its entries
     * @param order which entries come first when they fit equally well, lower ones do (windows 100, perspectives 200,
     *              commands 300, settings 400, instructions 500, lessons 600, terms 700)
     */
    public synchronized void register(String id, int order, SearchProvider provider) {
        List<Source> next = new ArrayList<>(sources);
        next.removeIf(source -> source.id().equals(id));
        next.add(new Source(id, order, Objects.requireNonNull(provider, "provider")));
        next.sort(Comparator.comparingInt(Source::order).thenComparing(Source::id));
        sources = List.copyOf(next);
    }

    /** What fits a typed text, the best first. Entries that only look alike are listed when nothing fits. */
    public List<Hit> find(String typed) {
        List<String> wanted = Words.telling(typed);
        if (wanted.isEmpty()) return List.of();
        List<String> all = Words.all(typed);
        String beginning = String.join(" ", all);
        List<Ranked> found = new ArrayList<>();
        for (Source source : sources) {
            try {
                for (ProgramEntry entry : source.provider().entries()) {
                    rank(entry, all, wanted, beginning).ifPresent(found::add);
                }
            } catch (RuntimeException failure) {
                LOG.log(Level.WARNING, "Die Suche findet „" + source.id() + "“ gerade nicht.", failure);
            }
        }
        boolean sure = found.stream().anyMatch(ranked -> ranked.hit().closeness() != Closeness.GUESS);
        return found.stream().filter(ranked -> !sure || ranked.hit().closeness() != Closeness.GUESS)
                .sorted(BEST_FIRST).limit(MOST).map(Ranked::hit).toList();
    }

    /**
     * @param all    the words typed
     * @param wanted those among them that carry the meaning
     */
    private static Optional<Ranked> rank(ProgramEntry entry, List<String> all, List<String> wanted, String beginning) {
        double score = 0;
        int found = 0;
        boolean sure = true;
        for (String word : wanted) {
            double best = 0;
            boolean certain = false;
            String stem = Words.stem(word);
            for (ProgramEntry.Text text : entry.texts()) {
                if (text.place().wholeWords()) {
                    if (!text.stems().contains(stem)) continue;
                    best = Math.max(best, Words.SAME * text.place().worth);
                    certain = true;
                    continue;
                }
                for (String candidate : text.words()) {
                    double likeness = Words.likeness(word, candidate);
                    if (likeness == 0) continue;
                    best = Math.max(best, likeness * text.place().worth);
                    certain |= likeness != Words.SLIP;
                }
            }
            if (best > 0) found++;
            score += best;
            sure &= certain;
        }
        // Someone who writes a whole sentence uses words no entry has; half of them have to be there.
        if (found == 0 || found * 2 < wanted.size()) return Optional.empty();
        score /= wanted.size();
        if (Words.plain(entry.title()).startsWith(beginning)) score += BEGINS;
        return Optional.of(new Ranked(new Hit(entry, closeness(entry, all, wanted, sure && found == wanted.size())), score));
    }

    private static Closeness closeness(ProgramEntry entry, List<String> all, List<String> wanted, boolean sure) {
        Closeness best = sure ? Closeness.FITS : Closeness.GUESS;
        for (ProgramEntry.Text text : entry.texts()) {
            // "Wo sind die Einstellungen?" is a question about the settings and not what they are called.
            if (text.place().wholeWords() || !same(all, text.all()) && !same(wanted, text.all())) continue;
            if (text.place() == ProgramEntry.Place.TITLE) return Closeness.NAMED;
            best = Closeness.CALLED;
        }
        return best;
    }

    private static boolean same(List<String> typed, List<String> words) {
        if (typed.size() != words.size()) return false;
        for (int i = 0; i < typed.size(); i++) if (Words.likeness(typed.get(i), words.get(i)) < Words.SAME) return false;
        return true;
    }
}
