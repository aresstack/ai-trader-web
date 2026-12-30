package com.aresstack.aitrader.application.events;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The exchanges a closed day of which is worth a word, by the city everybody calls them by. The most important first;
 * the exchanges of small countries are left out, because hardly anything traded here depends on them.
 */
public final class ExchangeCities {
    private static final Map<String, String> CITIES = new LinkedHashMap<>();

    static {
        CITIES.put("USA", "New York");
        CITIES.put("Deutschland", "Frankfurt");
        CITIES.put("Großbritannien", "London");
        CITIES.put("Japan", "Tokio");
        CITIES.put("China", "Shanghai");
        CITIES.put("Hongkong", "Hongkong");
        CITIES.put("Frankreich", "Paris");
        CITIES.put("Schweiz", "Zürich");
        CITIES.put("Niederlande", "Amsterdam");
        CITIES.put("Italien", "Mailand");
        CITIES.put("Spanien", "Madrid");
        CITIES.put("Kanada", "Toronto");
        CITIES.put("Österreich", "Wien");
        CITIES.put("Schweden", "Stockholm");
        CITIES.put("Dänemark", "Kopenhagen");
        CITIES.put("Norwegen", "Oslo");
        CITIES.put("Finnland", "Helsinki");
        CITIES.put("Belgien", "Brüssel");
        CITIES.put("Australien", "Sydney");
        CITIES.put("Südkorea", "Seoul");
        CITIES.put("Taiwan", "Taipeh");
        CITIES.put("Indien", "Mumbai");
    }

    private static final List<String> ORDER = List.copyOf(CITIES.values());
    /** So many are named in a title; the others are counted. */
    private static final int NAMED = 3;

    private ExchangeCities() {
    }

    /** The city of a country's leading exchange; empty for countries the calendar leaves out. */
    public static Optional<String> of(String country) {
        return Optional.ofNullable(CITIES.get(EventCountries.name(country)));
    }

    /** Where in the order of importance a city stands. */
    static int rank(String city) {
        int place = ORDER.indexOf(city);
        return place < 0 ? ORDER.size() : place;
    }

    /** "London geschlossen", "London, Tokio und Zürich geschlossen", "London, Tokio und 4 weitere geschlossen". */
    static String closed(List<String> cities) {
        int count = cities.size();
        String names = count == 1 ? cities.get(0)
                : count <= NAMED ? String.join(", ", cities.subList(0, count - 1)) + " und " + cities.get(count - 1)
                : String.join(", ", cities.subList(0, NAMED - 1)) + " und " + (count - NAMED + 1) + " weitere";
        return names + " geschlossen";
    }
}
