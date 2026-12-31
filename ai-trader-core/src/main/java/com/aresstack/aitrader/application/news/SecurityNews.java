package com.aresstack.aitrader.application.news;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.news.NewsEntry;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * The news of the program for every part that wants to know what is written about a security: the same ones the news
 * window shows, whoever asks. Nobody else asks a source. Reading what is there and having something looked after are two
 * things here: {@link #known} asks nobody, and whoever wants more says how much a source may be asked for it.
 *
 * <p>A warrant has the news of what it follows. Take it from {@code ResearchServices}.
 */
public interface SecurityNews {
    /** How much the sources may be asked about one security, each level with what the one before it allows. */
    enum Effort {
        /** Nobody is asked. */
        NONE,
        /** The sources that answer any number of questions; for one of many securities. */
        FREE,
        /** Also those that allow few of them or let the next one wait; for one the user follows. */
        SCARCE,
        /** Everything there is, also its public page at the broker; for one the user looks at. */
        FULL
    }

    /**
     * What there is on a question.
     *
     * @param entries newest first
     * @param silent  why a source had no answer to it, each with its name; empty when all of them had one
     * @param reached whether any source answers at all; without one an empty list does not say that nothing happened
     */
    record Found(List<NewsEntry> entries, List<String> silent, boolean reached) {
        public Found {
            entries = List.copyOf(entries);
            silent = List.copyOf(silent);
        }

        public static Found nothing() {
            return new Found(List.of(), List.of(), false);
        }
    }

    /**
     * What the program has about a security right now. Quick, asks nobody.
     *
     * @param since what was last reported on before that is left out
     * @return a story as one entry with the leading report, tagged with everything it concerns and in any case with the
     *         security's id; its other reports are the similar ones. One without an address is read in the program.
     */
    List<NewsEntry> known(Instrument security, Instant since);

    /**
     * The same once the program has looked after the security, which it does at most every few minutes, however many ask; it
     * goes back as far as news are kept. May block.
     */
    Found read(Instrument security, Instant since, Effort effort);

    /**
     * Every single report since then, about anything, for somebody who waits for a new one. Each is tagged with the ids and
     * ISINs of all it is about; one that repeats the words of an earlier one stands among the similar ones of that. May block.
     *
     * @param enough how long ago the program may have read its sources; if it did so before that, it reads them first
     */
    Found latest(Instant since, Duration enough);

    /** Told on any thread, and often, when there may be something new. */
    Subscription onChange(Runnable changed);

    /** While somebody shows what is new, the program reads its sources more often; closing the answer ends that. */
    Subscription watch();

    /** For a program without news. */
    static SecurityNews none() {
        return new SecurityNews() {
            @Override public List<NewsEntry> known(Instrument security, Instant since) { return List.of(); }
            @Override public Found read(Instrument security, Instant since, Effort effort) { return Found.nothing(); }
            @Override public Found latest(Instant since, Duration enough) { return Found.nothing(); }
            @Override public Subscription onChange(Runnable changed) { return () -> { }; }
            @Override public Subscription watch() { return () -> { }; }
        };
    }
}
