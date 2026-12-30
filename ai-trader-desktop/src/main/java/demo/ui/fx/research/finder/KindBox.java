package demo.ui.fx.research.finder;

import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import demo.ui.fx.ui.CompactComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.VBox;

import java.util.function.Consumer;

/**
 * The choice of the kind of product. The open list says in one sentence what each kind is good for, so that nobody has
 * to know the names beforehand; what cannot gain with the present expectation is greyed out and says why.
 */
final class KindBox extends CompactComboBox<Kinds> {
    private static final double WIDTH = 430;
    private static final int ROWS = 8;
    private View view = View.RISES;
    private boolean index, filling;

    KindBox(FinderKind window, Consumer<Kinds> chosen) {
        super(Kinds::label);
        setId("finder-kinds");
        setAccessibleText("Produktart");
        setVisibleRowCount(ROWS);
        getItems().setAll(Kinds.offered(window));
        setCellFactory(list -> new Entry());
        valueProperty().addListener((observable, before, now) -> {
            if (filling || now == null || now.equals(before)) return;
            // The keyboard reaches greyed-out entries as well.
            if (now.refusal(view, index).isPresent()) show(before, view, index);
            else chosen.accept(now);
        });
    }

    /** What is chosen, and for which expectation; without telling anybody. */
    void show(Kinds kinds, View expected, boolean onIndex) {
        filling = true;
        boolean other = expected != view || onIndex != index;
        view = expected;
        index = onIndex;
        if (other) {
            // The cells of the open list are made anew, greyed out for the new expectation.
            setCellFactory(list -> new Entry());
        }
        setValue(kinds);
        filling = false;
        setTooltip(new Tooltip(tip(kinds)));
    }

    private String tip(Kinds kinds) {
        return kinds == null ? "Produktart" : kinds.refusal(view, index).orElse(kinds.purpose() + (kinds.risk().isEmpty() ? "" : "\n" + kinds.risk()));
    }

    /** The name and what it is good for. */
    private final class Entry extends ListCell<Kinds> {
        private final Label name = new Label(), purpose = new Label();
        private final VBox lines = new VBox(1, name, purpose);

        Entry() {
            getStyleClass().add("kind-entry");
            purpose.getStyleClass().add("caption");
            purpose.setWrapText(true);
            purpose.setMaxWidth(WIDTH);
            purpose.setPrefWidth(WIDTH);
            purpose.setMinHeight(USE_PREF_SIZE);
        }

        @Override protected void updateItem(Kinds kinds, boolean empty) {
            super.updateItem(kinds, empty);
            if (empty || kinds == null) {
                setGraphic(null);
                setTooltip(null);
                setDisable(false);
                return;
            }
            var refusal = kinds.refusal(view, index);
            name.setText(kinds.label());
            // A greyed-out entry gets no mouse and so no tooltip: the reason stands in the entry itself.
            purpose.setText(refusal.orElse(kinds.purpose()));
            setGraphic(lines);
            setDisable(refusal.isPresent());
            setTooltip(refusal.isPresent() || kinds.risk().isEmpty() ? null : new Tooltip(kinds.risk()));
        }
    }
}
