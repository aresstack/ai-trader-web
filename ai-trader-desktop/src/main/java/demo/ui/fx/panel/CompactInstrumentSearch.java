package demo.ui.fx.panel;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.search.InstrumentFinder;
import demo.ui.fx.toolwindow.Icons;
import javafx.geometry.Pos;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.stage.Popup;

import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Compact instrument search of an instrument-bound panel: a field, hits in a popup, one choice.
 * The chosen instrument goes to the hosting panel only; hits can also be dragged into another one.
 */
final class CompactInstrumentSearch extends HBox {
    private static final double HITS_WIDTH = 360;
    /** Room for a name in a title bar, and what is left of it in a narrow window: enough for the prompt. */
    private static final double TITLE_WIDTH = 150, TITLE_LEAST = 110;

    private final TextField field = new TextField();
    private final InstrumentFinder finder;
    private Consumer<Instrument> onChosen = instrument -> { };

    CompactInstrumentSearch(MarketOverview overview, Executor worker, String id) {
        super(6);
        getStyleClass().add("compact-instrument-search");
        setAlignment(Pos.CENTER_LEFT);
        field.setId(id);
        field.setPromptText("Instrument: Name, ISIN oder WKN");
        field.setTooltip(new Tooltip("Instrument für dieses Fenster suchen · Enter: bester Treffer"));
        field.setPrefColumnCount(18);
        HBox.setHgrow(field, Priority.ALWAYS);
        getChildren().addAll(Icons.of(Icons.SEARCH, 14), field);
        finder = new InstrumentFinder(field, overview, worker, this::place, (instrument, shift, alt) -> onChosen.accept(instrument));
    }

    void setOnChosen(Consumer<Instrument> handler) {
        onChosen = handler == null ? instrument -> { } : handler;
    }

    TextField field() {
        return field;
    }

    InstrumentFinder finder() {
        return finder;
    }

    void focus() {
        field.requestFocus();
        field.selectAll();
    }

    private void place(Popup popup, Region content) {
        var bounds = localToScreen(getBoundsInLocal());
        if (bounds == null) return;
        content.setPrefWidth(HITS_WIDTH);
        popup.show(this, bounds.getMinX(), bounds.getMaxY() + 4);
    }

    void hide() {
        finder.hide();
    }

    /** For a window's title bar: the field alone, low and narrow. */
    CompactInstrumentSearch inTitle() {
        getStyleClass().add("in-title");
        getChildren().setAll(field);
        field.setPromptText("Name, WKN, ISIN");
        field.setPrefWidth(TITLE_WIDTH);
        field.setMinWidth(TITLE_LEAST);
        return this;
    }
}
