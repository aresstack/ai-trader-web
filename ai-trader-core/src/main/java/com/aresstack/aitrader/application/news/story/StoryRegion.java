package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.world.HeadlinePlaces;

import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;

/** The parts of the world the news can be narrowed to. Germany is a part of Europe and counts for both. */
public enum StoryRegion {
    GERMANY("Deutschland"),
    EUROPE("Europa"),
    USA("USA"),
    CHINA("China"),
    ASIA("Asien"),
    ELSEWHERE("Übrige Welt");

    private static final Set<String> EUROPEAN = Set.of("DE", "FR", "GB", "IT", "ES", "NL", "BE", "AT", "CH", "SE", "NO", "DK", "FI", "PL",
            "PT", "IE", "GR", "CZ", "HU", "RO", "BG", "HR", "SI", "SK", "LT", "LV", "EE", "LU", "MT", "CY", "IS", "UA", "RS", "TR",
            HeadlinePlaces.EURO_AREA);
    private static final Set<String> CHINESE = Set.of("CN", "HK", "TW");
    private static final Set<String> ASIAN = Set.of("CN", "HK", "TW", "JP", "KR", "IN", "SG", "ID", "MY", "TH", "VN", "PH", "PK", "BD", "KZ",
            "AU", "NZ");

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
}
