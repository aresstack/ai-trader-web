package demo.ui.fx.research.insight;

import java.text.Collator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Countries by their names; what is stored is the code with two letters. */
final class Countries {
    private static final String EURO_AREA = "Euroraum";
    /** Every name with its code, in the order of a German list. */
    private static final Map<String, String> CODES = codes();

    private Countries() {
    }

    private static Map<String, String> codes() {
        Map<String, String> codes = new TreeMap<>(Collator.getInstance(Locale.GERMAN));
        for (String code : Locale.getISOCountries()) codes.put(name(code), code);
        codes.put(EURO_AREA, "EU");
        return codes;
    }

    /** Those a hypothesis is most often about come first, then all others by name. */
    static List<String> names() {
        List<String> names = new ArrayList<>(List.of("USA", "China", "Deutschland", EURO_AREA));
        CODES.keySet().stream().filter(name -> !names.contains(name)).forEach(names::add);
        return names;
    }

    static String name(String code) {
        if ("EU".equals(code)) return EURO_AREA;
        if ("US".equals(code)) return "USA";
        String name = Locale.of("", code).getDisplayCountry(Locale.GERMAN);
        return name.isBlank() ? code : name;
    }

    /** The code of a listed name; empty when there is no such country. */
    static String code(String name) {
        return CODES.getOrDefault(name, "");
    }
}
