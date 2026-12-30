package com.aresstack.aitrader.application.impact;

import com.aresstack.aitrader.domain.research.sectors.Sector;

import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * The industry somebody looks at: a group in everyday words ("Autos"), a single industry of the company directory
 * ("Autozulieferer") or a whole sector ("Technologie").
 *
 * @param label      as the user reads it
 * @param sector     only for a whole sector, else null
 * @param industries names of the company directory; empty for a whole sector
 */
public record IndustryChoice(String label, Sector sector, Set<String> industries) {
    public IndustryChoice {
        Objects.requireNonNull(label, "label");
        industries = Set.copyOf(industries);
        if (industries.isEmpty() == (sector == null)) throw new IllegalArgumentException("Either a sector or industries: " + label);
    }

    public static IndustryChoice of(IndustryGroup group) {
        return new IndustryChoice(group.label(), null, new TreeSet<>(group.industries()));
    }

    public static IndustryChoice of(Sector sector) {
        return new IndustryChoice(sector.label(), sector, Set.of());
    }

    public static IndustryChoice ofIndustry(String industry) {
        return new IndustryChoice(industry, null, Set.of(industry));
    }

    public boolean fits(CountryIndustries.Firm firm) {
        return sector != null ? firm.sector() == sector : industries.contains(firm.industry());
    }
}
