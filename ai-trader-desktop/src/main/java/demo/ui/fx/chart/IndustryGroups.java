package demo.ui.fx.chart;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A handful of broad industries with a fixed colour each, so that what belongs together is seen
 * together: the provider's industry names are fine-grained ("Versorger", "Erneuerbare Energien"),
 * an investor asks whether "energy" is moving. A name that fits none of the words stays as it is.
 */
public final class IndustryGroups {
    private record Group(String name, String colour, List<String> words) { }

    /** Checked in this order; the first group with a matching word wins. */
    private static final List<Group> GROUPS = List.of(
            new Group("Versicherungen", "#8e7cc3", List.of("versicher", "insurance")),
            new Group("Banken & Finanzen", "#5b8def", List.of("bank", "finanz", "börse", "boerse", "vermögen", "financ")),
            new Group("Energie & Versorger", "#f2a93b", List.of("energie", "energy", "versorg", "strom", "öl", "erdgas", "gas ", "utilities", "wasserstoff")),
            new Group("Automobil", "#e06c75", List.of("automobil", "autozuliefer", "fahrzeug", "reifen", "automotive", "nutzfahrzeug")),
            new Group("Chemie", "#56b6c2", List.of("chemie", "chemical", "kunststoff", "baustoff", "zement")),
            new Group("Pharma & Gesundheit", "#98c379", List.of("pharma", "gesundheit", "medizin", "biotech", "health", "dialyse", "diagnost")),
            new Group("Software & IT", "#c678dd", List.of("software", "informationstechn", "it-dienst", "internet", "datenverarbeitung")),
            new Group("Technologie", "#61afef", List.of("halbleiter", "elektro", "technolog", "hardware", "semiconductor")),
            new Group("Telekommunikation", "#d19a66", List.of("telekom", "telecom")),
            new Group("Immobilien", "#be5046", List.of("immobil", "real estate", "wohnungs")),
            new Group("Transport & Logistik", "#7f9f7f", List.of("logistik", "transport", "verkehr", "luftverkehr", "post")),
            new Group("Konsum & Handel", "#e5c07b", List.of("konsum", "handel", "textil", "bekleidung", "kosmetik", "körperpflege", "nahrung",
                    "sportartikel", "luxus", "getränk", "consumer", "retail")),
            new Group("Medien", "#b8a1d9", List.of("medien", "media", "verlag")),
            new Group("Industrie", "#9aa5b1", List.of("industrie", "maschinen", "anlagen", "luftfahrt", "rüstung", "bau", "verteidigung", "industrial")));

    /**
     * Members whose provider industry would put them elsewhere than an investor expects.
     * Siemens Energy builds power plants and wind turbines; Angelo counts it with RWE and E.ON.
     */
    private static final Map<String, String> BY_ISIN = Map.of("DE000ENER6Y0", "Energie & Versorger");

    /** Colours for names outside the fixed groups, chosen by the name so they stay the same. */
    private static final List<String> SPARE = List.of("#6fb1a0", "#c58a6a", "#8fa3d6", "#b7c26a", "#d58fb0", "#7fb4c9");

    private IndustryGroups() {
    }

    /** The broad industry of a member; empty when the provider gave none. */
    public static String of(String isin, String providerIndustry) {
        String fixed = isin == null ? null : BY_ISIN.get(isin.toUpperCase(Locale.ROOT));
        if (fixed != null) return fixed;
        if (providerIndustry == null || providerIndustry.isBlank()) return "";
        String text = providerIndustry.toLowerCase(Locale.ROOT) + " ";
        for (Group group : GROUPS) {
            for (String word : group.words()) if (text.contains(word)) return group.name();
        }
        return providerIndustry.strip();
    }

    /** The standard colour of an industry as a web colour. */
    public static String defaultColour(String group) {
        for (Group known : GROUPS) if (known.name().equals(group)) return known.colour();
        return SPARE.get(Math.floorMod(group.hashCode(), SPARE.size()));
    }

    /** Parse "name=#rrggbb;name=#rrggbb" as stored with the preferences. */
    public static Map<String, String> parse(String stored) {
        Map<String, String> colours = new LinkedHashMap<>();
        if (stored == null) return colours;
        for (String part : stored.split(";")) {
            int at = part.lastIndexOf('=');
            if (at > 0 && part.length() - at == 8 && part.charAt(at + 1) == '#') colours.put(part.substring(0, at), part.substring(at + 1));
        }
        return colours;
    }

    public static String format(Map<String, String> colours) {
        StringBuilder text = new StringBuilder();
        colours.forEach((name, colour) -> text.append(text.length() == 0 ? "" : ";").append(name.replace(";", " ").replace("=", " ")).append('=').append(colour));
        return text.toString();
    }
}
