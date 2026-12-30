package demo.ui.fx.ui;

import com.aresstack.aitrader.application.impact.IndustryGroup;
import demo.ui.fx.toolwindow.Icons;

import java.util.Map;

/**
 * The line icon of an industry group, wherever an industry is shown by a sign: on the countries of the globe, in the
 * card of a country and in the menu that names them. Our own paths on the grid of {@link Icons}, legible at 12 pixels.
 */
public final class IndustryIcons {
    private static final Map<String, String> PATHS = Map.ofEntries(
            Map.entry("autos", "M5.5 11 L7.5 5.5 H16.5 L18.5 11 M3.5 11 H20.5 V17 H3.5 Z M6.5 17 V19.5 M17.5 17 V19.5 M7.5 14 H7.51 M16.5 14 "
                    + "H16.51"),
            Map.entry("banken", "M3.5 9 L12 3.5 L20.5 9 Z M6.5 9 V17.5 M12 9 V17.5 M17.5 9 V17.5 M3.5 20.5 H20.5"),
            Map.entry("bau", "M8 20.5 V3.5 M4.5 20.5 H11.5 M3.5 7.5 H20.5 M8 3.5 L18 7.5 V13"),
            Map.entry("bergbau", "M4 20 L14.5 9.5 M7.5 4 C13.5 4 20 10.5 20 16.5"),
            Map.entry("chemie", "M9 3.5 H15 M10 3.5 V9.5 L5 18.5 A1.5 1.5 0 0 0 6.3 20.5 H17.7 A1.5 1.5 0 0 0 19 18.5 L14 9.5 V3.5 M8 15 H16"),
            Map.entry("dienste", "M4 8.5 H20 V19 H4 Z M9 8.5 V5 H15 V8.5"),
            Map.entry("elektronik", "M7 3 H17 V21 H7 Z M11.5 17.5 H12.5"),
            Map.entry("elektrotechnik", "M9 3 V8 M15 3 V8 M6 8 H18 V11 A6 6 0 0 1 6 11 Z M12 17 V21"),
            Map.entry("halbleiter", "M7.5 7.5 H16.5 V16.5 H7.5 Z M9.5 3.5 V7 M14.5 3.5 V7 M9.5 17 V20.5 M14.5 17 V20.5 M3.5 9.5 H7 M3.5 14.5 H7 M17 "
                    + "9.5 H20.5 M17 14.5 H20.5"),
            Map.entry("handel", "M5 8.5 H19 L18 20.5 H6 Z M9 8.5 V7 A3 3 0 0 1 15 7 V8.5"),
            Map.entry("haushalt", "M7 11 H17 V20.5 H7 Z M12 11 V4.5 M7.5 4.5 H14.5"),
            Map.entry("immobilien", "M3.5 11.5 L12 4 L20.5 11.5 M6 9.5 V20 H18 V9.5"),
            Map.entry("lebensmittel", "M7.5 11 V20.5 M4.5 3.5 V8 A3 3 0 0 0 10.5 8 V3.5 M7.5 3.5 V11 M17.5 20.5 V3.5 C14.5 5 14 9 14 13 H17.5"),
            Map.entry("luftfahrt", "M12 3 V20 M3 14.5 L12 8.5 L21 14.5 M8 20.5 L12 17.5 L16 20.5"),
            Map.entry("maschinen", "M9.8 6.0 L10.2 2.9 L13.8 2.9 L14.2 6.0 L16.1 7.1 L19.0 5.9 L20.8 9.0 L18.3 10.9 L18.3 13.1 L20.8 15.0 L19.0 "
                    + "18.1 L16.1 16.9 L14.2 18.0 L13.8 21.1 L10.2 21.1 L9.8 18.0 L7.9 16.9 L5.0 18.1 L3.2 15.0 L5.7 13.1 L5.7 10.9 "
                    + "L3.2 9.0 L5.0 5.9 L7.9 7.1 Z M12 9.4 A2.6 2.6 0 1 0 12 14.6 A2.6 2.6 0 1 0 12 9.4 Z"),
            Map.entry("medien", "M3.5 5 H20.5 V17 H3.5 Z M10 8.5 L15 11 L10 13.5 Z M8 20.5 H16"),
            Map.entry("misch", "M4 4 H10 V10 H4 Z M14 4 H20 V10 H14 Z M4 14 H10 V20 H4 Z M14 14 H20 V20 H14 Z"),
            Map.entry("mode", "M7 5 H17 L21 10 L12 20 L3 10 Z M3 10 H21"),
            Map.entry("oel", "M12 3 C12 3 5.5 10.5 5.5 14.5 A6.5 6.5 0 0 0 18.5 14.5 C18.5 10.5 12 3 12 3 Z"),
            Map.entry("papier", "M4 8 L12 3.5 L20 8 V16.5 L12 21 L4 16.5 Z M4 8 L12 12.5 L20 8 M12 12.5 V21"),
            Map.entry("pharma", "M5 12.6 L12.6 5 A4.5 4.5 0 0 1 19 11.4 L11.4 19 A4.5 4.5 0 0 1 5 12.6 Z M8.8 8.8 L15.2 15.2"),
            Map.entry("reisen", "M4 4.5 H20 L12 13 Z M12 13 V20 M8 20 H16"),
            Map.entry("software", "M8 7 L3 12 L8 17 M16 7 L21 12 L16 17 M13.5 5 L10.5 19"),
            Map.entry("strom", "M13.5 3 L5.5 13.5 H11.5 L10.5 21 L18.5 10 H12.5 Z"),
            Map.entry("telekom", "M12 11 V20.5 M12 8 H12.01 M7.5 4 A6 6 0 0 0 7.5 12 M16.5 4 A6 6 0 0 1 16.5 12 M8 20.5 H16"),
            Map.entry("transport", "M2.5 5.5 H13.5 V15.5 H2.5 Z M13.5 9 H18 L21.5 12.5 V15.5 H13.5 M7 15.5 A2 2 0 1 0 7 19.5 A2 2 0 1 0 7 15.5 Z "
                    + "M17 15.5 A2 2 0 1 0 17 19.5 A2 2 0 1 0 17 15.5 Z"),
            Map.entry("versicherungen", "M3.5 12.5 A8.5 8.5 0 0 1 20.5 12.5 Z M12 12.5 V18.5 A2 2 0 0 0 16 18.5"));

    private IndustryIcons() {
    }

    /** The path for {@link Icons#of}; companies of every kind share the four squares. */
    public static String of(IndustryGroup group) {
        return PATHS.getOrDefault(group.code(), PATHS.get("misch"));
    }

    /** For tests: whether a group has a sign of its own. */
    static boolean known(IndustryGroup group) {
        return PATHS.containsKey(group.code());
    }
}
