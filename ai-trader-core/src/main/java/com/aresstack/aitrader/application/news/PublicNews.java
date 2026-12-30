package com.aresstack.aitrader.application.news;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * The headlines the broker's site shows to every visitor: those of one security, which reach further back than the feed
 * behind the login, and those of each category. Such a site is read slowly and seldom, so an answer takes some seconds
 * and most questions are answered with "not due". Every method may throw when the site cannot be read.
 */
public interface PublicNews {
    /** Id of the source in everything that comes from here. */
    String PROVIDER = "comdirect-web";

    /** How the site keeps a security; each kind has addresses of its own. */
    enum Kind { SHARE, INDEX, FUND }

    /** @param id the article's id at the site */
    record Headline(String id, String title, Instant time, String url) {
    }

    /** @param further whether older headlines follow on another page */
    record Page(List<Headline> headlines, boolean further) {
        public Page {
            headlines = List.copyOf(headlines);
        }
    }

    /** @param category the category in the site's words, e.g. "Top News"; empty for the list of everything */
    record Listing(String category, List<Headline> headlines) {
        public Listing {
            headlines = List.copyOf(headlines);
        }
    }

    /**
     * The headlines the site relates to one security.
     *
     * @param page 0 for the newest ones
     */
    Page about(String isin, Kind kind, int page);

    /**
     * Reads the list that waits longest for it; empty when none is due.
     *
     * @param everything true when nobody else delivers the general news, so the list of everything is read as well
     */
    Optional<Listing> next(boolean everything);

    /** No such site, e.g. in tests. */
    static PublicNews none() {
        return new PublicNews() {
            @Override public Page about(String isin, Kind kind, int page) {
                return new Page(List.of(), false);
            }

            @Override public Optional<Listing> next(boolean everything) {
                return Optional.empty();
            }
        };
    }
}
