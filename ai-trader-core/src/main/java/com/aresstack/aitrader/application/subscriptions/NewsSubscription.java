package com.aresstack.aitrader.application.subscriptions;

import java.time.Instant;

/**
 * One standing order for news: a feed of a publisher, or a search that a news search service answers as a feed.
 * It is read again and again until somebody cancels it, so every subscription says who wanted it and what for.
 *
 * @param id        stable short id, e.g. {@code abo-3}; what a tool or the window names it by
 * @param label     name shown in lists and with every headline
 * @param address   the https address that is read
 * @param query     the search words of a {@link Kind#SEARCH}; empty for a feed
 * @param engine    id of the search service that answers a {@link Kind#SEARCH}; empty for a feed
 * @param purpose   what the news are wanted for, in the words of whoever subscribed
 * @param createdBy {@link #USER} or the name of the advisor that subscribed
 */
public record NewsSubscription(String id, Kind kind, String label, String address, String query, String engine,
                               String purpose, String createdBy, Instant createdAt) {
    public static final String USER = "Nutzer";
    private static final String ORIGIN = NewsSubscriptions.PROVIDER + "/";

    public enum Kind {
        FEED("Feed"), SEARCH("Suche");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public NewsSubscription {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("Abo ohne Kennung.");
        if (kind == null) throw new IllegalArgumentException("Abo ohne Art.");
        address = address == null ? "" : address.strip();
        if (!address.toLowerCase(java.util.Locale.ROOT).startsWith("https://")) {
            throw new IllegalArgumentException("Abo-Adressen müssen mit https:// beginnen.");
        }
        query = query == null ? "" : query.strip();
        engine = engine == null ? "" : engine.strip();
        label = label == null || label.isBlank() ? (query.isEmpty() ? host(address) : query) : label.strip();
        purpose = purpose == null ? "" : purpose.strip();
        createdBy = createdBy == null || createdBy.isBlank() ? USER : createdBy.strip();
        if (createdAt == null) throw new IllegalArgumentException("Abo ohne Datum.");
    }

    public boolean byUser() {
        return USER.equals(createdBy);
    }

    /**
     * The source its headlines name wherever they are kept, so that each of them can tell which order brought it. The id
     * of the newest order is given again once it is cancelled, therefore the time of the order is part of it.
     */
    public String origin() {
        return ORIGIN + id + "/" + createdAt.getEpochSecond();
    }

    /** Whether a source is a subscription, a running or a cancelled one. */
    public static boolean isOrigin(String provider) {
        return provider.startsWith(ORIGIN);
    }

    static String host(String address) {
        try {
            String host = java.net.URI.create(address).getHost();
            return host == null ? address : host.startsWith("www.") ? host.substring(4) : host;
        } catch (IllegalArgumentException malformed) {
            return address;
        }
    }
}
