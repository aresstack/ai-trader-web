package com.aresstack.aitrader.application.subscriptions;

import com.aresstack.aitrader.domain.news.ExternalNewsItem;

import java.time.Instant;
import java.util.List;

/** Reads what a subscription points at and knows the search services and the feeds worth proposing. */
public interface SubscriptionFeeds {
    /**
     * A news search that answers as a feed.
     *
     * @param terms what is known about the conditions of use, told to whoever subscribes
     */
    record Engine(String id, String label, String terms) {
    }

    /**
     * A feed a publisher offers, proposed for subscribing.
     *
     * @param topic what it is about, e.g. {@code Weltgeschehen}
     * @param terms what is known about the conditions of use
     */
    record Suggestion(String label, String address, String language, String topic, String terms) {
    }

    /** A feed that was read because somebody wants to follow it, so its publisher is not asked a second time for its headlines. */
    interface Opened {
        /** Where the feed stands; another address than the one asked for when that is a web page which names its feed. */
        String address();

        /** What the feed calls itself; empty when it says nothing. */
        String title();

        /** The headlines, as {@link SubscriptionFeeds#read} gives them. */
        List<ExternalNewsItem> items(NewsSubscription subscription, Instant now);
    }

    List<Engine> engines();

    List<Suggestion> suggestions();

    /**
     * The address a search is read from.
     *
     * @param language ISO 639-1 code, empty for English
     * @param country  ISO 3166 alpha-2 code of the edition, empty for the United States
     * @throws IllegalArgumentException when the engine is unknown or the query empty
     */
    String searchAddress(String engine, String query, String language, String country);

    /**
     * The feed behind an address somebody copied: the address itself or, where a normal web page stands there, the feed
     * that page names. Throws an exception with a readable message when there is none.
     */
    default Opened open(String address) {
        return new Opened() {
            @Override public String address() {
                return address;
            }

            @Override public String title() {
                return "";
            }

            @Override public List<ExternalNewsItem> items(NewsSubscription subscription, Instant now) {
                return read(subscription, now);
            }
        };
    }

    /** The headlines now; throws an exception with a readable message when the address cannot be read. */
    List<ExternalNewsItem> read(NewsSubscription subscription, Instant now);
}
