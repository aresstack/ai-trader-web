package demo.ui.fx.chart;

import javafx.scene.paint.Color;

import java.util.Collection;
import java.util.List;

/**
 * The colours of the securities drawn over a chart. Three of them keep apart from each other and from the
 * chart's own line, also for people who tell colours apart differently (checked with a palette validator for
 * the white and the dark picture); green and red stay with rising and falling prices. A security keeps its
 * colour when another one goes, so the choice names a place in this list, not a position in the legend.
 */
final class ComparisonColours {
    private static final List<String> LIGHT = List.of("#d97706", "#b83280", "#0f9aa8");
    private static final List<String> DARK = List.of("#d68a2a", "#c2508f", "#30b0a6");

    private ComparisonColours() {
    }

    /** @param stored "1" to "3" for one of the chart's own colours, otherwise the user's hex colour */
    static Color of(String stored, boolean dark) {
        List<String> own = dark ? DARK : LIGHT;
        int place = place(stored);
        if (place >= 0) return Color.web(own.get(place));
        try {
            return Color.web(stored);
        } catch (IllegalArgumentException | NullPointerException unreadable) {
            return Color.web(own.getFirst());
        }
    }

    /** The first of the chart's own colours none of the others wears. */
    static String free(Collection<String> worn) {
        for (int place = 0; place < LIGHT.size(); place++) {
            String name = Integer.toString(place + 1);
            if (!worn.contains(name)) return name;
        }
        return "1";
    }

    /** Whether the choice is one of the chart's own colours. */
    static boolean own(String stored) {
        return place(stored) >= 0;
    }

    private static int place(String stored) {
        return stored != null && stored.length() == 1 && stored.charAt(0) >= '1' && stored.charAt(0) <= '0' + LIGHT.size() ? stored.charAt(0) - '1' : -1;
    }

    /** Text on a filling of this colour: dark on a light one, white on a dark one. */
    static Color ink(Color filling) {
        double brightness = 0.299 * filling.getRed() + 0.587 * filling.getGreen() + 0.114 * filling.getBlue();
        return brightness > 0.6 ? Color.web("#15181d") : Color.WHITE;
    }
}
