package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.domain.MarketScope.Place;

import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** The parts of the world the news can be narrowed to. Germany is a part of Europe and counts for both. */
public enum StoryRegion {
    GERMANY("Deutschland"),
    EUROPE("Europa"),
    USA("USA"),
    CHINA("China"),
    ASIA("Asien"),
    ELSEWHERE("Übrige Welt");

    private static final Set<String> EUROPEAN = Set.of("DE", "FR", "GB", "IT", "ES", "NL", "BE", "AT", "CH", "SE", "NO", "DK", "FI", "PL",
            "PT", "IE", "GR", "CZ", "HU", "RO", "BG", "HR", "SI", "SK", "LT", "LV", "EE", "LU", "MT", "CY", "IS", "UA", "RS", "TR");
    private static final Set<String> CHINESE = Set.of("CN", "HK", "TW");
    private static final Set<String> ASIAN = Set.of("CN", "HK", "TW", "JP", "KR", "IN", "SG", "ID", "MY", "TH", "VN", "PH", "PK", "BD", "KZ",
            "AU", "NZ");
    /** Between the names of several regions chosen together. */
    private static final String AND = ", ";

    private final String label;

    StoryRegion(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** The regions a set of countries, given as ISO codes, belongs to. */
    public static Set<StoryRegion> of(Collection<String> countries) {
        Set<StoryRegion> regions = EnumSet.noneOf(StoryRegion.class);
        for (String code : countries) {
            if (code.equals("DE")) regions.add(GERMANY);
            if (EUROPEAN.contains(code)) regions.add(EUROPE);
            else if (code.equals("US")) regions.add(USA);
            else if (ASIAN.contains(code)) {
                if (CHINESE.contains(code)) regions.add(CHINA);
                regions.add(ASIA);
            } else regions.add(ELSEWHERE);
        }
        return regions;
    }

    private Set<String> codes() {
        return switch (this) {
            case GERMANY -> Set.of("DE");
            case EUROPE -> EUROPEAN;
            case USA -> Set.of("US");
            case CHINA -> CHINESE;
            case ASIA -> ASIAN;
            case ELSEWHERE -> Arrays.stream(Locale.getISOCountries()).filter(code -> of(Set.of(code)).contains(ELSEWHERE)).collect(Collectors.toSet());
        };
    }

    /** Regions as one place, the way every window with a list understands it: "Deutschland, USA". Empty for no region. */
    public static Optional<Place> place(Collection<StoryRegion> regions) {
        if (regions.isEmpty()) return Optional.empty();
        Set<StoryRegion> chosen = EnumSet.copyOf(regions);
        Set<String> codes = new HashSet<>();
        chosen.forEach(region -> codes.addAll(region.codes()));
        return Optional.of(Place.region(chosen.stream().map(StoryRegion::label).collect(Collectors.joining(AND)), codes));
    }

    /** The regions a place is called after, also one another window chose; none for a place that is no region of the news, e.g. "Japan". */
    public static Set<StoryRegion> in(Place place) {
        Set<StoryRegion> regions = EnumSet.noneOf(StoryRegion.class);
        if (place == null || place.isIndex()) return regions;
        for (String name : place.name().split(AND)) {
            Optional<StoryRegion> region = Arrays.stream(values()).filter(value -> value.label.equals(name)).findFirst();
            if (region.isEmpty()) return EnumSet.noneOf(StoryRegion.class);
            regions.add(region.get());
        }
        return regions;
    }
}
