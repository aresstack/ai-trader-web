package com.aresstack.aitrader.analysis.research.sectors;

import com.aresstack.aitrader.analysis.research.sectors.RelativePerformance.Comparison;
import com.aresstack.aitrader.application.research.sectors.ScreenerHits;
import com.aresstack.aitrader.application.research.sectors.UpcomingEvents;
import com.aresstack.aitrader.domain.research.sectors.GroupLevel;
import com.aresstack.aitrader.domain.research.sectors.PeriodReturn;
import com.aresstack.aitrader.domain.research.sectors.ReturnPeriod;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import com.aresstack.aitrader.domain.research.sectors.SectorGroup;
import com.aresstack.aitrader.domain.research.sectors.SectorStock;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * The rows of the sector comparison: groups with their breadth, the members of one group with
 * their gap to it, and one stock next to industry, sector and index. Pure calculation on a
 * {@link SectorBoard}; everything that cannot be compared carries its reason.
 */
public final class SectorComparison {
    /** Gap in percentage points from which a stock counts as clearly behind or its industry as clearly weak. */
    public static final BigDecimal DEFAULT_THRESHOLD = BigDecimal.ONE;

    private SectorComparison() {
    }

    /**
     * One sector or industry.
     *
     * @param vsBenchmark group return minus index return
     * @param hits        screener hits among the members; they only mark and never feed the breadth
     */
    public record GroupRow(SectorGroup group, GroupReference reference, Comparison vsBenchmark, Breadth breadth, int hits) {
        public String name() {
            return group.name();
        }
    }

    /** One member of a group with its gap to the group's reference return. */
    public record MemberRow(SectorStock stock, PeriodReturn performance, Comparison vsGroup, boolean hit,
                            UpcomingEvents.Event event) {
        public Optional<UpcomingEvents.Event> nextEvent() {
            return Optional.ofNullable(event);
        }
    }

    /** Which news a look at the numbers suggests checking; an offer, not a finding. */
    public enum NewsHint {
        NONE(""),
        COMPANY("Die Aktie liegt deutlich hinter ihrer Branche. Zur Prüfung: Unternehmensmeldungen."),
        COMPANY_AND_INDUSTRY("Die Branche ist insgesamt schwach. Zur Prüfung: Unternehmens- und zusätzlich Branchenmeldungen.");

        private final String text;

        NewsHint(String text) {
            this.text = text;
        }

        public String text() {
            return text;
        }
    }

    /**
     * One stock next to its industry, sector and the index.
     *
     * @param breadth industry breadth over all members
     * @param others  industry breadth without the stock itself; its median is the "median of the others"
     */
    public record StockView(SectorStock stock, PeriodReturn performance, GroupReference industry, GroupReference sector,
                            String benchmarkName, PeriodReturn benchmark, Comparison vsIndustry, Comparison vsSector,
                            Comparison vsBenchmark, Breadth breadth, Breadth others, NewsHint hint) {
        /** Stock return minus the median of the other members, in percentage points. */
        public Optional<BigDecimal> vsOthersMedian() {
            if (performance == null || others.median() == null) return Optional.empty();
            if (RelativePerformance.obstacle(performance, others.frame()).isPresent()) return Optional.empty();
            return Optional.of(performance.percent().subtract(others.median()));
        }
    }

    public static List<GroupRow> groups(SectorBoard board, GroupLevel level, ReturnPeriod period, ScreenerHits hits) {
        PeriodReturn benchmark = board.benchmark(period).orElse(null);
        List<GroupRow> rows = new ArrayList<>();
        for (SectorGroup group : GroupReference.groups(board, level)) {
            List<SectorStock> members = board.members(level, group.name());
            GroupReference reference = GroupReference.of(board, level, group.name(), period);
            int marked = (int) members.stream().filter(stock -> hits.contains(stock.symbol())).count();
            rows.add(new GroupRow(group, reference, RelativePerformance.compare(reference.value(), benchmark),
                    Breadth.of(members, period), marked));
        }
        return rows;
    }

    /** All available members of a group, hits marked; never only the hits. */
    public static List<MemberRow> members(SectorBoard board, GroupLevel level, String group, ReturnPeriod period,
                                          ScreenerHits hits, UpcomingEvents events, LocalDate today) {
        GroupReference reference = GroupReference.of(board, level, group, period);
        List<MemberRow> rows = new ArrayList<>();
        for (SectorStock stock : board.members(level, group)) {
            PeriodReturn performance = stock.performance(period).orElse(null);
            rows.add(new MemberRow(stock, performance, RelativePerformance.compare(performance, reference.value()),
                    hits.contains(stock.symbol()), events.next(stock.symbol(), today).orElse(null)));
        }
        return rows;
    }

    public static Optional<StockView> stock(SectorBoard board, String symbol, ReturnPeriod period) {
        return stock(board, symbol, period, DEFAULT_THRESHOLD);
    }

    public static Optional<StockView> stock(SectorBoard board, String symbol, ReturnPeriod period, BigDecimal threshold) {
        Optional<SectorStock> found = board.stock(symbol);
        if (found.isEmpty()) return Optional.empty();
        SectorStock stock = found.get();
        PeriodReturn performance = stock.performance(period).orElse(null);
        GroupReference industry = GroupReference.of(board, GroupLevel.INDUSTRY, stock.industry(), period);
        GroupReference sector = GroupReference.of(board, GroupLevel.SECTOR, stock.sector(), period);
        PeriodReturn benchmark = board.benchmark(period).orElse(null);
        List<SectorStock> members = board.members(GroupLevel.INDUSTRY, stock.industry());
        Comparison vsIndustry = RelativePerformance.compare(performance, industry.value());
        return Optional.of(new StockView(stock, performance, industry, sector, board.benchmarkName(), benchmark, vsIndustry,
                RelativePerformance.compare(performance, sector.value()), RelativePerformance.compare(performance, benchmark),
                Breadth.of(members, period), Breadth.of(members, period, stock.symbol()),
                hint(performance, industry.value(), vsIndustry, threshold)));
    }

    /** Behind the industry by at least the threshold: company news; industry down by at least the threshold: industry news too. */
    static NewsHint hint(PeriodReturn stock, PeriodReturn industry, Comparison vsIndustry, BigDecimal threshold) {
        if (stock == null || !stock.falling() || vsIndustry.points().isEmpty()) return NewsHint.NONE;
        if (vsIndustry.points().get().compareTo(threshold.negate()) <= 0) return NewsHint.COMPANY;
        if (industry.percent().compareTo(threshold.negate()) <= 0) return NewsHint.COMPANY_AND_INDUSTRY;
        return NewsHint.NONE;
    }

    /** Largest lag behind the group first; rows without a comparable gap last. */
    public static Comparator<MemberRow> byLargestLag() {
        return Comparator.comparing((MemberRow row) -> row.vsGroup().points().orElse(null),
                Comparator.nullsLast(Comparator.naturalOrder()));
    }

    /** Highest share of falling members first; groups without comparable members last. */
    public static Comparator<GroupRow> byFallingShare() {
        return Comparator.comparing((GroupRow row) -> row.breadth().fallingShare().orElse(null),
                Comparator.nullsLast(Comparator.<BigDecimal>naturalOrder().reversed()));
    }
}
