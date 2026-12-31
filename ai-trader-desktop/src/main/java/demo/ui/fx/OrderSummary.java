package demo.ui.fx;

import javafx.geometry.Insets;
import javafx.geometry.VPos;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What is about to be sent, laid out so that one look is enough to check it: the first line is the title, "Limit: 2,50"
 * becomes a name with its value behind it, everything else is a line of its own.
 */
final class OrderSummary extends VBox {
    /** A short name in front of a colon, "Kurswert ca." too; a sentence has a full stop within, a list has dots between its parts. */
    private static final Pattern FACT = Pattern.compile("(\\s*)([^:·.]{2,28}\\.?):\\s+(.+)");
    private static final double WIDTH = 440;

    OrderSummary(String text) {
        super(6);
        setId("order-confirm-summary");
        getStyleClass().add("order-summary");
        setPrefWidth(WIDTH);
        GridPane facts = null;
        for (String line : text.split("\n")) {
            if (line.isBlank()) continue;
            Matcher fact = FACT.matcher(line);
            if (getChildren().isEmpty() || !fact.matches()) {
                Label whole = whole(line.strip());
                if (getChildren().isEmpty()) whole.getStyleClass().add("order-summary-title");
                getChildren().add(whole);
                facts = null;
                continue;
            }
            if (facts == null) getChildren().add(facts = table());
            Label name = new Label(fact.group(2)), value = whole(fact.group(3));
            name.getStyleClass().add("caption");
            // What belongs to the order that follows stands a little further in.
            name.setPadding(new Insets(0, 0, 0, fact.group(1).isEmpty() ? 0 : 12));
            name.setMinWidth(Region.USE_PREF_SIZE);
            GridPane.setValignment(name, VPos.TOP);
            facts.addRow(facts.getRowCount(), name, value);
        }
    }

    private static GridPane table() {
        GridPane table = new GridPane();
        table.setHgap(14);
        table.setVgap(4);
        return table;
    }

    private static Label whole(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }
}
