package com.aresstack.aitrader.application.impact;

import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.application.world.LeadIndexes;
import com.aresstack.aitrader.application.world.WorldCountries;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.MarketScope.Branch;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import com.aresstack.aitrader.domain.world.LeadIndex;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Between what is chosen on the globe and what all windows with a list understand ({@link MarketScope}): a country, a part
 * of the world or an index on the one side, an industry on the other.
 */
public final class WorldScope {
    private final WorldCountries countries;
    private final IndustryGroups groups;
    /** The country an index stands for, by its ISIN. */
    private final Map<String, String> homes;

    public WorldScope(WorldCountries countries) {
        this(countries, IndustryGroups.bundled(), LeadIndexes.bundled());
    }

    WorldScope(WorldCountries countries, IndustryGroups groups, List<LeadIndex> indexes) {
        this.countries = Objects.requireNonNull(countries, "countries");
        this.groups = groups;
        homes = indexes.stream().collect(Collectors.toMap(LeadIndex::isin, LeadIndex::countryCode, (one, other) -> one));
    }

    // ── What the user chose on the globe ────────────────────────

    /** @param chosen null or the whole world leaves everything in, which is null as well */
    public MarketScope.Place place(WorldCountries.Place chosen) {
        if (chosen == null || chosen.codes().isEmpty()) return null;
        // "Suezkanal" is in one country, too, and keeps its name.
        return chosen.codes().size() == 1 && chosen.label().equals(countries.name(chosen.codes().iterator().next()))
                ? MarketScope.Place.country(chosen.codes().iterator().next(), chosen.label()) : MarketScope.Place.region(chosen.label(), chosen.codes());
    }

    /** @param chosen null for all industries, which is null as well */
    public Branch branch(IndustryChoice chosen) {
        if (chosen == null) return null;
        if (chosen.sector() != null) return Branch.of(chosen.sector());
        Set<Sector> sectors = chosen.industries().stream().map(StockSectors::sectorOf).flatMap(Optional::stream).collect(Collectors.toSet());
        return new Branch(chosen.label(), sectors.size() == 1 ? sectors.iterator().next() : null, chosen.industries());
    }

    // ── What another window chose ───────────────────────────────

    /**
     * Where the globe turns to. An index is the country it stands for, one of several countries all of them.
     *
     * @return empty when there is no such place on the globe, or nobody can say where the companies of the index are
     */
    public Optional<WorldCountries.Place> place(MarketScope.Place chosen) {
        String home = homes.get(chosen.index());
        Set<String> codes = home != null ? Set.of(home) : chosen.countries().stream().filter(code -> countries.country(code).isPresent()).collect(Collectors.toUnmodifiableSet());
        if (codes.isEmpty()) return Optional.empty();
        // By its name a strait has its spot on the map, and a part of the world the countries this window counts to it.
        WorldCountries.Place named = countries.place(chosen.name());
        if (named.known() && named.codes().equals(codes)) return Optional.of(named);
        return Optional.of(new WorldCountries.Place(codes.size() == 1 ? countries.name(codes.iterator().next()) : chosen.name(), codes, true));
    }

    /** @return empty when no company of the application is in such an industry */
    public Optional<IndustryChoice> industry(Branch chosen) {
        if (chosen.industries().isEmpty()) return Optional.of(IndustryChoice.of(chosen.sector()));
        Set<String> known = new HashSet<>(chosen.industries());
        known.removeIf(industry -> groups.of(industry).unknown());
        if (known.isEmpty()) return Optional.empty();
        // Several industries under a word everybody knows are the group the user finds in the menu under that word.
        return groups.all().stream().filter(group -> Set.copyOf(group.industries()).equals(known)).findFirst().map(IndustryChoice::of)
                .or(() -> Optional.of(new IndustryChoice(chosen.name(), null, known)));
    }
}
