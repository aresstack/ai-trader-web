package demo.ui.fx.research.finder;

import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.VBox;

/** An entry of a list one chooses from that says below its name in one sentence what it is good for. */
abstract class ExplainedEntry<T> extends ListCell<T> {
    private static final double WIDTH = 430;

    /**
     * @param purpose  the sentence below the name
     * @param tip      what to watch out for, as a tooltip; empty for none
     * @param possible false greys the entry out
     */
    record Explained(String name, String purpose, String tip, boolean possible) {
    }

    private final Label name = new Label(), purpose = new Label();
    private final VBox lines = new VBox(1, name, purpose);

    ExplainedEntry() {
        getStyleClass().add("kind-entry");
        purpose.getStyleClass().add("caption");
        purpose.setWrapText(true);
        purpose.setMaxWidth(WIDTH);
        purpose.setPrefWidth(WIDTH);
        purpose.setMinHeight(USE_PREF_SIZE);
    }

    abstract Explained explain(T item);

    @Override protected void updateItem(T item, boolean empty) {
        super.updateItem(item, empty);
        if (empty || item == null) {
            setGraphic(null);
            setTooltip(null);
            setDisable(false);
            return;
        }
        Explained explained = explain(item);
        name.setText(explained.name());
        purpose.setText(explained.purpose());
        purpose.setVisible(!explained.purpose().isEmpty());
        purpose.setManaged(purpose.isVisible());
        setGraphic(lines);
        setDisable(!explained.possible());
        setTooltip(!explained.possible() || explained.tip().isEmpty() ? null : new Tooltip(explained.tip()));
    }
}
