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

    /** The headlines now; throws an exception with a readable message when the address cannot be read. */
    List<ExternalNewsItem> read(NewsSubscription subscription, Instant now);
}
