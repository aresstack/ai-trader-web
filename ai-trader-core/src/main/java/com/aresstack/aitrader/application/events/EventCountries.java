package com.aresstack.aitrader.application.events;

import java.util.Locale;
import java.util.Map;

/** One German name per country, so the dates two sources write differently ("DE", "Deutschland") are the same. */
public final class EventCountries {
    public static final String USA = "USA";
    public static final String GERMANY = "Deutschland";
    public static final String EURO_AREA = "Euroraum";

    private static final Map<String, String> NAMES = Map.ofEntries(
            Map.entry("us", USA), Map.entry("usa", USA), Map.entry("united states", USA), Map.entry("vereinigte staaten", USA),
            Map.entry("de", GERMANY), Map.entry("germany", GERMANY), Map.entry("deutschland", GERMANY),
            Map.entry("eu", EURO_AREA), Map.entry("ez", EURO_AREA), Map.entry("eurozone", EURO_AREA), Map.entry("euro area", EURO_AREA),
            Map.entry("euroland", EURO_AREA), Map.entry("euroraum", EURO_AREA), Map.entry("europäische union", EURO_AREA),
            Map.entry("european union", EURO_AREA),
            Map.entry("fr", "Frankreich"), Map.entry("france", "Frankreich"), Map.entry("it", "Italien"), Map.entry("italy", "Italien"),
            Map.entry("es", "Spanien"), Map.entry("spain", "Spanien"), Map.entry("nl", "Niederlande"), Map.entry("netherlands", "Niederlande"),
            Map.entry("at", "Österreich"), Map.entry("austria", "Österreich"), Map.entry("ch", "Schweiz"), Map.entry("switzerland", "Schweiz"),
            Map.entry("gb", "Großbritannien"), Map.entry("uk", "Großbritannien"), Map.entry("united kingdom", "Großbritannien"),
            Map.entry("vereinigtes königreich", "Großbritannien"), Map.entry("jp", "Japan"), Map.entry("japan", "Japan"),
            Map.entry("cn", "China"), Map.entry("china", "China"), Map.entry("ca", "Kanada"), Map.entry("canada", "Kanada"));

    private EventCountries() {
    }

    /** The name the calendar writes; an unknown country keeps the source's spelling. */
    public static String name(String country) {
        if (country == null) return "";
        String text = country.strip();
        return NAMES.getOrDefault(text.toLowerCase(Locale.ROOT), text);
    }

    /** The markets a private investor in Germany watches first: their dates count as they are. */
    static boolean near(String name) {
        return name.startsWith(USA) || GERMANY.equals(name) || EURO_AREA.equals(name);
    }
}
