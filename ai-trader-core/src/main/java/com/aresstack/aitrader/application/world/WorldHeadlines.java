package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.domain.NewsHeadline;

import java.time.Instant;
import java.util.List;

/**
 * Where the world situation has its headlines from: the one stock of news everybody in the program reads. Reading it asks
 * no source, so the globe and the advisors know what was loaded, also while a source refuses to answer.
 */
public interface WorldHeadlines {
    /**
     * One report of the stock.
     *
     * @param url       address at the publisher; empty when nobody gives one
     * @param carriedBy the sources that carried it, e.g. "comdirect, Bundesbank"
     * @param code      the short name its text can be asked for by; empty when it has none
     */
    record Item(NewsHeadline headline, String url, String carriedBy, String code) {
    }

    /**
     * What there is at one moment.
     *
     * @param items   newest first, each once
     * @param since   from this moment on the stock is complete; what is older has to be asked for, see {@link #earlier}
     * @param sources one line per source: what it delivered or why it delivered nothing
     * @param state   how new all of it is and which sources do not answer right now, in whole sentences
     * @param readAt  when something last came in; null while nothing ever did
     */
    record Reading(List<Item> items, Instant since, List<String> sources, String state, Instant readAt) {
        public Reading {
            items = List.copyOf(items);
            sources = List.copyOf(sources);
        }
    }

    /** What there is now. Right after the start of the program it may wait for the first answers, so call it from a worker. */
    Reading read();

    /** What is kept of the time before {@link Reading#since}, newest first; reads the disk, so call it from a worker. */
    List<Item> earlier(Instant from, Instant until);

    /** A program without news. */
    static WorldHeadlines none() {
        return of(List.of());
    }

    /** Headlines that stay the same, e.g. a story somebody puts together to try what the program makes of it. */
    static WorldHeadlines of(List<NewsHeadline> headlines) {
        Reading all = new Reading(headlines.stream().map(headline -> new Item(headline, "", "", "")).toList(), Instant.EPOCH, List.of(), "", null);
        return new WorldHeadlines() {
            @Override public Reading read() {
                return all;
            }

            @Override public List<Item> earlier(Instant from, Instant until) {
                return List.of();
            }
        };
    }
}
