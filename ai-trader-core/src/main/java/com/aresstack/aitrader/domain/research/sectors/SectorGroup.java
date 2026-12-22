package com.aresstack.aitrader.domain.research.sectors;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * A sector or industry with the aggregate the source delivered for it. The aggregate belongs to
 * the scope the board names ({@link SectorBoard#groupScope()}), which need not be the universe of
 * the listed stocks.
 *
 * @param parent     sector of an industry, null for a sector or when unknown
 * @param returns    delivered group returns; a missing period stays missing
 * @param marketCap  delivered group capitalisation, null when unknown
 * @param stockCount number of stocks the source counts in the group, null when unknown
 */
public record SectorGroup(GroupLevel level, String name, String parent, Map<ReturnPeriod, PeriodReturn> returns,
                          BigDecimal marketCap, Integer stockCount) {
    public SectorGroup {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(name, "name");
        parent = parent == null || parent.isBlank() ? null : parent;
        returns = returns == null || returns.isEmpty() ? Map.of() : Map.copyOf(new EnumMap<>(returns));
    }

    public Optional<PeriodReturn> performance(ReturnPeriod period) {
        return Optional.ofNullable(returns.get(period));
    }
}
