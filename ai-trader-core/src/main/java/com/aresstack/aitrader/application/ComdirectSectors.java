package com.aresstack.aitrader.application;

import com.aresstack.aitrader.domain.MarketScope.Branch;
import com.aresstack.aitrader.domain.research.sectors.Sector;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
    /** What Comdirect lists under the name of something else. */
    private static final Map<Branch, String> ALSO = Map.of(
            new Branch(DISCRETIONARY, "Autozulieferer"), "Automobile",
            new Branch(COMMUNICATION, "Telekommunikation"), "Kommunikation",
            Branch.of(UTILITIES), "Energie");

    static {
        BRANCHES.put("Automobile", new Branch(DISCRETIONARY, "Autohersteller"));
        BRANCHES.put("Banken", new Branch(FINANCIALS, "Banken"));
        BRANCHES.put("Biotechnologie", new Branch(HEALTH, "Biotechnologie"));
        BRANCHES.put("Chemie", new Branch(MATERIALS, "Chemie"));
        BRANCHES.put("Einzelhandel", new Branch(DISCRETIONARY, "Einzelhandel"));
        BRANCHES.put("Energie", Branch.of(ENERGY));
        BRANCHES.put("Essen & Trinken", new Branch(STAPLES, "Lebensmittel"));
        BRANCHES.put("Freizeit", new Branch(DISCRETIONARY, "Reisen und Freizeit"));
        BRANCHES.put("Gesundheit", Branch.of(HEALTH));
        BRANCHES.put("Halbleiter", new Branch(TECHNOLOGY, "Halbleiter"));
        BRANCHES.put("Hardware", new Branch(TECHNOLOGY, "Computer und Geräte"));
        BRANCHES.put("Immobilien", Branch.of(REAL_ESTATE));
        BRANCHES.put("Industrie", Branch.of(INDUSTRIALS));
        BRANCHES.put("Internet", new Branch(COMMUNICATION, "Internet"));
        BRANCHES.put("IT-Services", new Branch(TECHNOLOGY, "IT-Dienstleister"));
        BRANCHES.put("Kommunikation", Branch.of(COMMUNICATION));
        BRANCHES.put("Software", new Branch(TECHNOLOGY, "Software"));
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
        List<String> names = new ArrayList<>();
        BRANCHES.forEach((name, own) -> {
            if (branch.industry().isEmpty() ? own.sector() == branch.sector() : own.equals(branch)) names.add(name);
        });
        if (names.isEmpty() && ALSO.containsKey(branch)) names.add(ALSO.get(branch));
        return List.copyOf(names);
    }

    /** The one sector of Comdirect that means exactly this. */
    static Optional<String> name(Branch branch) {
        return BRANCHES.entrySet().stream().filter(entry -> entry.getValue().equals(branch)).map(Map.Entry::getKey).findFirst();
    }

    static boolean belongs(Collection<String> sectors, Branch branch) {
        return names(branch).stream().anyMatch(Set.copyOf(sectors)::contains);
    }
}
