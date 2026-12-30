package com.aresstack.aitrader.application;

import com.aresstack.aitrader.domain.MarketScope.Branch;
import com.aresstack.aitrader.domain.research.sectors.Sector;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import static com.aresstack.aitrader.domain.research.sectors.Sector.COMMUNICATION;
import static com.aresstack.aitrader.domain.research.sectors.Sector.DISCRETIONARY;
import static com.aresstack.aitrader.domain.research.sectors.Sector.ENERGY;
import static com.aresstack.aitrader.domain.research.sectors.Sector.FINANCIALS;
import static com.aresstack.aitrader.domain.research.sectors.Sector.HEALTH;
import static com.aresstack.aitrader.domain.research.sectors.Sector.INDUSTRIALS;
import static com.aresstack.aitrader.domain.research.sectors.Sector.MATERIALS;
import static com.aresstack.aitrader.domain.research.sectors.Sector.REAL_ESTATE;
import static com.aresstack.aitrader.domain.research.sectors.Sector.STAPLES;
import static com.aresstack.aitrader.domain.research.sectors.Sector.TECHNOLOGY;
import static com.aresstack.aitrader.domain.research.sectors.Sector.UTILITIES;

/**
 * The sectors Comdirect sorts its indexes into, and the lines of business they are in the rest of the application.
 * The names of the industries are those of {@link com.aresstack.aitrader.application.briefing.CompanyDirectory}.
 */
final class ComdirectSectors {
    private static final Map<String, Branch> BRANCHES = new LinkedHashMap<>();
    /** Industries, and a whole sector, that Comdirect lists under the name of something else. */
    private static final Map<String, String> ALSO = Map.of("Autozulieferer", "Automobile", "Telekommunikation", "Kommunikation", UTILITIES.label(), "Energie");

    static {
        BRANCHES.put("Automobile", Branch.of(DISCRETIONARY, "Autohersteller"));
        BRANCHES.put("Banken", Branch.of(FINANCIALS, "Banken"));
        BRANCHES.put("Biotechnologie", Branch.of(HEALTH, "Biotechnologie"));
        BRANCHES.put("Chemie", Branch.of(MATERIALS, "Chemie"));
        BRANCHES.put("Einzelhandel", Branch.of(DISCRETIONARY, "Einzelhandel"));
        BRANCHES.put("Energie", Branch.of(ENERGY));
        BRANCHES.put("Essen & Trinken", Branch.of(STAPLES, "Lebensmittel"));
        BRANCHES.put("Freizeit", Branch.of(DISCRETIONARY, "Reisen und Freizeit"));
        BRANCHES.put("Gesundheit", Branch.of(HEALTH));
        BRANCHES.put("Halbleiter", Branch.of(TECHNOLOGY, "Halbleiter"));
        BRANCHES.put("Hardware", Branch.of(TECHNOLOGY, "Computer und Geräte"));
        BRANCHES.put("Immobilien", Branch.of(REAL_ESTATE));
        BRANCHES.put("Industrie", Branch.of(INDUSTRIALS));
        BRANCHES.put("Internet", Branch.of(COMMUNICATION, "Internet"));
        BRANCHES.put("IT-Services", Branch.of(TECHNOLOGY, "IT-Dienstleister"));
        BRANCHES.put("Kommunikation", Branch.of(COMMUNICATION));
        BRANCHES.put("Software", Branch.of(TECHNOLOGY, "Software"));
    }

    private ComdirectSectors() {
    }

    /** What a sector of Comdirect is called everywhere else; empty for one that has come up since. */
    static Optional<Branch> branch(String name) {
        return name == null ? Optional.empty() : Optional.ofNullable(BRANCHES.get(name)).or(() -> Sector.of(name).map(Branch::of));
    }

    /**
     * The sectors of Comdirect that make up a line of business: one for an industry, several for a whole sector, none
     * where Comdirect has no such sector.
     */
    static List<String> names(Branch branch) {
        if (branch == null) return List.of();
        boolean whole = branch.industries().isEmpty();
        List<String> names = new ArrayList<>();
        BRANCHES.forEach((name, own) -> {
            boolean part = whole ? own.sector() == branch.sector() : !own.industries().isEmpty() && branch.industries().containsAll(own.industries());
            if (part) names.add(name);
        });
        if (names.isEmpty()) (whole ? Set.of(branch.name()) : branch.industries()).stream().map(ALSO::get).filter(Objects::nonNull).distinct().sorted().forEach(names::add);
        return List.copyOf(names);
    }

    /** The one sector of Comdirect that means exactly this. */
    static Optional<String> name(Branch branch) {
        return BRANCHES.entrySet().stream().filter(entry -> entry.getValue().industries().equals(branch.industries())
                && (!branch.industries().isEmpty() || entry.getValue().sector() == branch.sector())).map(Map.Entry::getKey).findFirst();
    }

    /** Whether one of the sectors is part of a line of business; a list may also go by whole sectors, as the sample data do. */
    static boolean belongs(Collection<String> sectors, Branch branch) {
        return branch.industries().isEmpty() && sectors.contains(branch.name()) || names(branch).stream().anyMatch(Set.copyOf(sectors)::contains);
    }
}
