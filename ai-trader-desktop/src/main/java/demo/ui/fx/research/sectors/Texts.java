package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.analysis.research.sectors.Period;
import javafx.scene.Node;

import java.util.Locale;

/** How numbers and periods read in the windows of the sectors and the map. */
final class Texts {
    /** What stands for a number nobody knows. */
    static final String NONE = "–";

    private Texts() {
    }

    /** The column of a period: the day is "Heute", as everywhere in the program. */
    static String title(Period period) {
        return period == Period.DAY ? "Heute" : period.title();
    }

    /** Within a sentence, e.g. "in einer Woche". */
    static String within(Period period) {
        return switch (period) {
            case DAY -> "heute";
            case WEEK -> "in einer Woche";
            case MONTH -> "in einem Monat";
            case QUARTER -> "in drei Monaten";
        };
    }

    /** Always the same number of decimals, so that a column can be read from top to bottom. */
    static String signed(double value, int decimals) {
        if (Double.isNaN(value)) return NONE;
        String text = String.format(Locale.GERMANY, "%,." + decimals + "f", Math.abs(value));
        boolean none = text.chars().noneMatch(digit -> digit >= '1' && digit <= '9');
        return (none ? "" : value < 0 ? "−" : "+") + text;
    }

    static String percent(double value, int decimals) {
        return Double.isNaN(value) ? NONE : signed(value, decimals) + " %";
    }

    /** Green and red for a change of prices, nothing for none. */
    static void colour(Node node, double change) {
        node.getStyleClass().removeAll("price-up", "price-down");
        String shown = signed(change, 2);
        if (shown.startsWith("+")) node.getStyleClass().add("price-up");
        if (shown.startsWith("−")) node.getStyleClass().add("price-down");
    }
}
