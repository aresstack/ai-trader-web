package com.aresstack.aitrader.domain.news;

/**
 * Link of an item to a company, a sector or the market.
 *
 * @param key     ticker symbol for {@link NewsScope#COMPANY}, or the ISIN where the source goes by it; sector or industry name for
 *                {@link NewsScope#SECTOR}; for {@link NewsScope#MARKET} the ISO country code of the market the
 *                source's general list is about (e.g. {@code US}), empty when the source does not say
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

    /** General news about the market of one country, e.g. {@code market("US")}. */
    public static NewsLink market(String country) {
        return new NewsLink(NewsScope.MARKET, country == null ? "" : country.strip().toUpperCase(java.util.Locale.ROOT), true);
    }

    public static NewsLink company(String symbol, boolean certain) {
        return new NewsLink(NewsScope.COMPANY, symbol, certain);
    }

    public static NewsLink sector(String name) {
        return new NewsLink(NewsScope.SECTOR, name, true);
    }
}
