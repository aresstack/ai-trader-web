package com.aresstack.aitrader.analysis.research.sectors;

import com.aresstack.aitrader.domain.research.sectors.GroupLevel;
import com.aresstack.aitrader.domain.research.sectors.PeriodReturn;
import com.aresstack.aitrader.domain.research.sectors.ReturnPeriod;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import com.aresstack.aitrader.domain.research.sectors.SectorGroup;
import com.aresstack.aitrader.domain.research.sectors.SectorStock;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The return a stock is compared with for its sector or industry, and where that return comes
 * from. A delivered aggregate keeps the scope the source gave it; without one the return is
 * computed from the members of the universe and says so.
 *
 * @param value  the reference return, null when there is none
 * @param origin where it comes from
 * @param scope  what it covers, shown next to the number
 */
public record GroupReference(PeriodReturn value, Origin origin, String scope) {
    public enum Origin {
        /** Aggregate as delivered by the source. */
        DELIVERED("geliefert"),
        /** Capitalisation-weighted return of the comparable members with a known capitalisation. */
        COMPUTED("aus Mitgliedern berechnet"),
        /** Plain mean of the comparable members, used while fewer than 80 % of them have a capitalisation. */
        EQUAL_WEIGHTED("aus Mitgliedern gleichgewichtet berechnet"),
        NONE("nicht verfügbar");

        private final String label;

        Origin(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public Optional<PeriodReturn> performance() {
        return Optional.ofNullable(value);
    }

    public static GroupReference of(SectorBoard board, GroupLevel level, String name, ReturnPeriod period) {
        Optional<PeriodReturn> delivered = board.group(level, name).flatMap(group -> group.performance(period));
        if (delivered.isPresent()) {
            String scope = board.groupScope() == null ? "Umfang nicht angegeben" : board.groupScope();
            return new GroupReference(delivered.get(), Origin.DELIVERED, scope);
        }
        List<SectorStock> members = board.members(level, name);
        // Weights that cover only a few members would describe those few, not the group.
        if (capShare(members) >= MIN_CAP_SHARE) {
            PeriodReturn computed = weighted(members, period);
            if (computed != null) return new GroupReference(computed, Origin.COMPUTED, board.universeLabel());
        }
        PeriodReturn mean = equalWeighted(members, period);
        if (mean != null) return new GroupReference(mean, Origin.EQUAL_WEIGHTED, board.universeLabel());
        return new GroupReference(null, Origin.NONE, "");
    }

    /** Capitalisation-weighted return; each company counts once even with several share classes. */
    static PeriodReturn weighted(List<SectorStock> members, ReturnPeriod period) {
        Breadth breadth = Breadth.of(members, period);
        PeriodReturn frame = breadth.frame();
        if (frame == null) return null;
        BigDecimal weights = BigDecimal.ZERO;
        BigDecimal sum = BigDecimal.ZERO;
        Set<String> companies = new HashSet<>();
        for (SectorStock stock : members) {
            PeriodReturn value = stock.performance(period).orElse(null);
            if (value == null || stock.marketCap() == null || stock.marketCap().signum() <= 0) continue;
            if (RelativePerformance.obstacle(value, frame).isPresent()) continue;
            if (!companies.add(stock.company())) continue;
            weights = weights.add(stock.marketCap());
            sum = sum.add(stock.marketCap().multiply(value.percent()));
        }
        if (weights.signum() == 0) return null;
        return new PeriodReturn(sum.divide(weights, MathContext.DECIMAL64), frame.session(), frame.from(), frame.basis(), frame.currency());
    }

    /** Share of members with a capitalisation from which on the group return is weighted by it. */
    public static final double MIN_CAP_SHARE = 0.8;

    static double capShare(List<SectorStock> members) {
        if (members.isEmpty()) return 0;
        return members.stream().filter(stock -> stock.marketCap() != null && stock.marketCap().signum() > 0).count() / (double) members.size();
    }

    /** Mean return of the comparable members, used while too few of them have a capitalisation to weight with. */
    static PeriodReturn equalWeighted(List<SectorStock> members, ReturnPeriod period) {
        PeriodReturn frame = Breadth.of(members, period).frame();
        if (frame == null) return null;
        BigDecimal sum = BigDecimal.ZERO;
        Set<String> companies = new HashSet<>();
        for (SectorStock stock : members) {
            PeriodReturn value = stock.performance(period).orElse(null);
            if (value == null || RelativePerformance.obstacle(value, frame).isPresent()) continue;
            if (!companies.add(stock.company())) continue;
            sum = sum.add(value.percent());
        }
        if (companies.isEmpty()) return null;
        return new PeriodReturn(sum.divide(BigDecimal.valueOf(companies.size()), MathContext.DECIMAL64), frame.session(), frame.from(),
                frame.basis(), frame.currency());
    }

    /** Levels and names of all groups of a board: the delivered ones and those only the stocks name. */
    public static List<SectorGroup> groups(SectorBoard board, GroupLevel level) {
        java.util.LinkedHashMap<String, SectorGroup> groups = new java.util.LinkedHashMap<>();
        for (SectorGroup group : board.groups()) {
            if (group.level() == level) groups.put(group.name().toLowerCase(java.util.Locale.ROOT), group);
        }
        for (SectorStock stock : board.stocks()) {
            String name = level == GroupLevel.SECTOR ? stock.sector() : stock.industry();
            if (name == null) continue;
            String parent = level == GroupLevel.INDUSTRY ? stock.sector() : null;
            SectorGroup known = groups.get(name.toLowerCase(java.util.Locale.ROOT));
            if (known == null) {
                groups.put(name.toLowerCase(java.util.Locale.ROOT), new SectorGroup(level, name, parent, null, null, null));
            } else if (known.parent() == null && parent != null) {
                groups.put(name.toLowerCase(java.util.Locale.ROOT),
                        new SectorGroup(level, known.name(), parent, known.returns(), known.marketCap(), known.stockCount()));
            }
        }
        return List.copyOf(groups.values());
    }
}
