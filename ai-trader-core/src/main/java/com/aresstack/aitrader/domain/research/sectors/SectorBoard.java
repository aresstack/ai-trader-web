package com.aresstack.aitrader.domain.research.sectors;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.EnumMap;
import java.util.Objects;
import java.util.Optional;

/**
 * One snapshot of a stock universe with its sectors and industries: the shared data of sector
 * comparison and market map. Immutable; a refresh produces a new board.
 *
 * @param universe       id of the universe the stocks belong to, e.g. {@code "sp500"}
 * @param universeLabel  display name of the universe
 * @param classification name of the sector and industry scheme the source uses
 * @param source         where the data came from, shown to the user
 * @param asOf           when the source was read
 * @param synthetic      true for example data that must never be read as market data
 * @param groupScope     what the delivered group aggregates cover, e.g. "US-Gesamtmarkt"; they are only
 *                       aggregates of the universe when this equals {@code universeLabel}
 * @param benchmarkName  name of the comparison index, null when none was delivered
 * @param benchmark      returns of the comparison index
 * @param groups         delivered sector and industry aggregates, possibly empty
 * @param stocks         the stocks, possibly empty when the source only delivers aggregates
 */
public record SectorBoard(String universe, String universeLabel, String classification, String source, Instant asOf,
                          boolean synthetic, String groupScope, String benchmarkName,
                          Map<ReturnPeriod, PeriodReturn> benchmark, List<SectorGroup> groups, List<SectorStock> stocks) {
    public SectorBoard {
        Objects.requireNonNull(universe, "universe");
        universeLabel = universeLabel == null || universeLabel.isBlank() ? universe : universeLabel;
        classification = classification == null || classification.isBlank() ? "unbekannt" : classification;
        source = source == null ? "" : source;
        Objects.requireNonNull(asOf, "asOf");
        groupScope = groupScope == null || groupScope.isBlank() ? null : groupScope;
        benchmark = benchmark == null || benchmark.isEmpty() ? Map.of() : Map.copyOf(new EnumMap<>(benchmark));
        groups = groups == null ? List.of() : List.copyOf(groups);
        stocks = stocks == null ? List.of() : List.copyOf(stocks);
    }

    public boolean isEmpty() {
        return groups.isEmpty() && stocks.isEmpty();
    }

    /** True when the source delivered aggregates but no single stocks. */
    public boolean aggregatesOnly() {
        return stocks.isEmpty() && !groups.isEmpty();
    }

    /** True when the delivered group aggregates cover exactly the universe of the stocks. */
    public boolean groupsMatchUniverse() {
        return groupScope != null && groupScope.equalsIgnoreCase(universeLabel);
    }

    public Optional<SectorStock> stock(String symbol) {
        if (symbol == null) return Optional.empty();
        return stocks.stream().filter(stock -> stock.symbol().equalsIgnoreCase(symbol)).findFirst();
    }

    public Optional<SectorGroup> group(GroupLevel level, String name) {
        if (name == null) return Optional.empty();
        return groups.stream().filter(group -> group.level() == level && group.name().equalsIgnoreCase(name)).findFirst();
    }

    public List<SectorStock> members(GroupLevel level, String name) {
        if (name == null) return List.of();
        return stocks.stream().filter(stock -> name.equalsIgnoreCase(level == GroupLevel.SECTOR ? stock.sector() : stock.industry())).toList();
    }

    public Optional<PeriodReturn> benchmark(ReturnPeriod period) {
        return Optional.ofNullable(benchmark.get(period));
    }
}
