package demo.ui.fx.research.screener;

import javafx.scene.Node;

import java.util.Locale;

/** How a change of prices reads in every window about whole markets: always with its sign, green above and red below zero. */
public final class Change {
    /** What stands for a number nobody knows. */
    public static final String NONE = "–";

    private Change() {
    }

    /** Always the same number of decimals, so that a column can be read from top to bottom. */
    public static String signed(double value, int decimals) {
        if (Double.isNaN(value)) return NONE;
        String text = String.format(Locale.GERMANY, "%,." + decimals + "f", Math.abs(value));
        boolean none = text.chars().noneMatch(digit -> digit >= '1' && digit <= '9');
        return (none ? "" : value < 0 ? "−" : "+") + text;
    }

    public static String percent(double value, int decimals) {
        return Double.isNaN(value) ? NONE : signed(value, decimals) + " %";
    }

    /** Green and red for what is shown with so many decimals, nothing for none. */
    public static void colour(Node node, double change, int decimals) {
        node.getStyleClass().removeAll("price-up", "price-down");
        String shown = signed(change, decimals);
        if (shown.startsWith("+")) node.getStyleClass().add("price-up");
        if (shown.startsWith("−")) node.getStyleClass().add("price-down");
    }
}
