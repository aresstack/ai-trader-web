package com.aresstack.aitrader.domain.news;

/**
 * Link of an item to a company, a sector or the market.
 *
 * @param key     ticker symbol for {@link NewsScope#COMPANY}, sector or industry name for
 *                {@link NewsScope#SECTOR}, empty for {@link NewsScope#MARKET}
 * @param certain false when the link rests on an ambiguous short symbol or an unverified mapping
 */
public record NewsLink(NewsScope scope, String key, boolean certain) {
    public NewsLink {
        if (scope == null) throw new IllegalArgumentException("Zuordnung ohne Art.");
        key = key == null ? "" : key.strip();
    }

    public static NewsLink market() {
        return new NewsLink(NewsScope.MARKET, "", true);
    }

    public static NewsLink company(String symbol, boolean certain) {
        return new NewsLink(NewsScope.COMPANY, symbol, certain);
    }

    public static NewsLink sector(String name) {
        return new NewsLink(NewsScope.SECTOR, name, true);
    }
}
