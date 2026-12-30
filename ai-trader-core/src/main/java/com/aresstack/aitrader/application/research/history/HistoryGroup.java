package com.aresstack.aitrader.application.research.history;

import java.util.List;
import java.util.Objects;

/**
 * Securities whose daily bars are wanted together: the members of an index or of a watchlist.
 *
 * @param id    stable id, for an index its code such as {@code sp500}
 * @param label what people call it
 */
public record HistoryGroup(String id, String label, List<Member> members) {
    /** @param market the market whose listing carries the prices */
    public record Member(String isin, String name, HomeMarket market) {
        public Member {
            Objects.requireNonNull(isin, "isin");
            Objects.requireNonNull(market, "market");
            name = name == null || name.isBlank() ? isin : name;
        }
    }

    public HistoryGroup {
        Objects.requireNonNull(id, "id");
        label = label == null || label.isBlank() ? id : label;
        members = List.copyOf(members);
    }
}
