package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.indexes.BranchGuide;
import com.aresstack.aitrader.domain.MarketGeography;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.MarketScope.Branch;
import com.aresstack.aitrader.domain.MarketScope.Part;
import com.aresstack.aitrader.domain.MarketScope.Place;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Between the choices of the market overview and what all windows with a list understand ({@link MarketScope}): "Asien" and
 * "Japan" are places everywhere, "Autos" is a line of business.
 *
 * <p>The other way round the overview takes what it can: a country it knows, one of its regions or lines of business
 * ({@link BranchGuide}) by the choice of that name; an index, an area such as the euro area and a line of business it has no
 * name for, such as "Fluggesellschaften", as they are ({@link MarketMap.Filter#more}). For the rest it says what is missing.
 */
public final class OverviewScope {
    private final MarketMap market;

    public OverviewScope(MarketMap market) {
        this.market = Objects.requireNonNull(market, "market");
    }

    // ── What the user chose here ───────────────────────────────

    /** What the choice means to other windows; "Welt" and "Rohstoffe" are no places, they stay in the overview. */
    public static MarketScope of(MarketMap.Filter filter) {
        return new MarketScope(place(filter), filter.sector() != null ? BranchGuide.bundled().branch(filter.sector()).orElse(null) : filter.more().branch());
    }

    private static Place place(MarketMap.Filter filter) {
        Optional<MarketGeography.Country> country = MarketGeography.countryNamed(filter.country());
        if (country.isPresent()) return Place.country(country.get().code(), country.get().name());
        if (filter.more().place() != null) return filter.more().place();
        return region(filter.region()).orElse(null);
    }

    private static Optional<Place> region(String name) {
        return name == null || MarketGeography.codes(name).isEmpty() ? Optional.empty() : Optional.of(Place.region(name, MarketGeography.codes(name)));
    }

    // ── What another window chose ──────────────────────────────

    /** The filter that shows a place, starting from what is chosen now; one that cannot be shown leaves everything in. */
    public MarketMap.Filter show(MarketMap.Filter now, Place place) {
        if (place == null || !knows(place)) return region(now.region()).isEmpty() && now.region() != null ? now.withCountry(null) : now.withPlace(null);
        if (place.isIndex()) return now.withPlace(place);
        Optional<Place> region = region(place.name()).filter(place::equals);
        if (region.isPresent()) return now.withPlace(null).withRegion(place.name());
        if (place.countries().size() > 1) return now.withPlace(place);
        MarketGeography.Country country = MarketGeography.countryOfIsin(place.countries().iterator().next()).orElseThrow();
        // The region it was chosen in stays, so that the next country of the region is one step away.
        boolean kept = now.area().map(area -> area.holds(country.code())).orElseGet(() -> now.region() == null || now.region().equals(country.region()));
        return (kept ? now : now.withPlace(null)).withCountry(country.name());
    }

    /** The filter that shows a line of business, starting from what is chosen now. */
    public MarketMap.Filter show(MarketMap.Filter now, Branch branch) {
        if (branch == null || !knows(branch)) return now.sector() != null && BranchGuide.bundled().branch(now.sector()).isEmpty() ? now : now.withBranch(null);
        return BranchGuide.bundled().exactly(branch).map(same -> now.withSector(same.name())).orElseGet(() -> now.withBranch(branch));
    }

    /** Why the overview cannot be narrowed to a part of the scope, in a sentence; no entry for what it can use. */
    public Map<Part, String> gaps(MarketScope scope) {
        Map<Part, String> gaps = new EnumMap<>(Part.class);
        // Before the first list has arrived nobody can say what is in it.
        if (market.isEmpty()) return gaps;
        if (scope.place() != null && !knows(scope.place())) {
            gaps.put(Part.PLACE, scope.place().isIndex() ? "Diesen Index führt die Marktübersicht nicht." : "Für " + scope.place().name() + " gibt es hier keine Indizes.");
        }
        if (scope.branch() != null && !knows(scope.branch())) {
            gaps.put(Part.BRANCH, "Die Marktübersicht führt " + scope.branch().name() + " nicht als eigene Branche.");
        }
        return gaps;
    }

    private boolean knows(Place place) {
        if (place.isIndex()) return market.index(place.index()).isPresent();
        List<String> present = market.countries((String) null);
        return place.countries().stream().map(MarketGeography::countryOfIsin).flatMap(Optional::stream).anyMatch(country -> present.contains(country.name()));
    }

    private boolean knows(Branch branch) {
        List<String> present = market.sectors();
        return present.contains(branch.name()) || BranchGuide.bundled().within(branch).stream().anyMatch(present::contains);
    }
}
