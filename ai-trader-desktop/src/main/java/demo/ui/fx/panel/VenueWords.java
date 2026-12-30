package demo.ui.fx.panel;

import com.aresstack.aitrader.application.exchanges.VenueNow;
import demo.ui.fx.toolwindow.Icons;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/**
 * What there is to say about a venue that has no book and no list of trades to show: whether somebody quotes right now and until
 * when, and that the prices lie further apart while the home exchange is closed. A window adds its own lines below.
 */
final class VenueWords extends VBox {
    private final Label words = new Label(), hint = new Label();
    private final HBox hints = new HBox(5, Icons.of(Icons.INFO, 13), hint);

    /** @param name of the window, for the ids of the lines */
    VenueWords(String name) {
        super(6);
        getStyleClass().add("venue-words");
        setAlignment(Pos.CENTER);
        setMinSize(0, 0);
        words.setId(name + "-words");
        words.getStyleClass().add("venue-words-first");
        hint.setId(name + "-hint");
        hints.getStyleClass().add("venue-words-hint");
        hints.setAlignment(Pos.CENTER);
        hints.managedProperty().bind(hints.visibleProperty());
        add(words);
        getChildren().add(hints);
        wrap(hint);
        show(null);
    }

    /** A line of the window's own; one without a text takes no room. */
    void add(Label line) {
        wrap(line);
        line.managedProperty().bind(line.textProperty().isNotEmpty());
        line.visibleProperty().bind(line.managedProperty());
        getChildren().add(line);
    }

    private static void wrap(Label line) {
        line.setWrapText(true);
        line.setAlignment(Pos.CENTER);
        line.setMaxWidth(460);
        line.setMinHeight(USE_PREF_SIZE);
    }

    /** The line about wider gaps, for a window that places it on its own; it leaves this block then. */
    Node hint() {
        return hints;
    }

    /** @param now null while nothing is known */
    void show(VenueNow now) {
        words.setText(now == null ? "" : now.words());
        hint.setText(now == null ? "" : now.hint());
        hints.setVisible(!hint.getText().isEmpty());
    }
}
