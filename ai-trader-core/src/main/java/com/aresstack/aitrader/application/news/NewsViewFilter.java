package com.aresstack.aitrader.application.news;

import com.aresstack.aitrader.domain.news.NewsEntry;
import com.aresstack.aitrader.domain.news.NewsExclusivity;
import com.aresstack.aitrader.domain.news.NewsScope;

import java.util.List;

/**
 * Source and scope part of a news view's filter.
 *
 * @param origin        which sources to show
 * @param instrumentId  selected instrument the list is narrowed to; null for no restriction
 * @param withSector    with an instrument: also show articles linked to a sector
 * @param withMarket    with an instrument: also show general market articles of the additional source
 */
public record NewsViewFilter(Origin origin, String instrumentId, boolean withSector, boolean withMarket) {
    public enum Origin {
        /** Everything, each article once. */
        ALL,
        /** Articles only the additional source carried, including those that could not be compared. */
        ADDITIONAL,
        /** Articles comdirect carried. */
        COMDIRECT
    }

    public NewsViewFilter {
        origin = origin == null ? Origin.ALL : origin;
    }

    public List<NewsEntry> apply(List<NewsEntry> entries) {
        return entries.stream().filter(this::matches).toList();
    }

    public boolean matches(NewsEntry entry) {
        boolean comdirect = entry.carriedBy(NewsMerger.COMDIRECT);
        boolean origins = switch (origin) {
            case ALL -> true;
            case COMDIRECT -> comdirect;
            case ADDITIONAL -> entry.exclusivity() == NewsExclusivity.ADDITIONAL
                    || entry.exclusivity() == NewsExclusivity.UNVERIFIED;
        };
        if (!origins) return false;
        if (instrumentId == null) return true;
        if (entry.headline().mentions(instrumentId)) return true;
        if (comdirect) return false;
        return (withSector && entry.linked(NewsScope.SECTOR))
                || (withMarket && entry.linked(NewsScope.MARKET) && !entry.linked(NewsScope.COMPANY));
    }
}
