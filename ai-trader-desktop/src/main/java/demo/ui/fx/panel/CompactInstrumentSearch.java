package demo.ui.fx.panel;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.SelectionDefaults;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.toolwindow.Icons;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.util.Duration;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Compact instrument search of an instrument-bound panel: a field, hits in a popup, one choice.
 * The chosen instrument goes to the hosting panel only; hits can also be dragged into another one.
 */
final class CompactInstrumentSearch extends HBox {
    /** Room for a name in a title bar, and what is left of it in a narrow window. */
    private static final double TITLE_WIDTH = 150, TITLE_LEAST = 90;

    private final MarketOverview overview;
    private final Executor worker;
    private final TextField field = new TextField();
    private final ListView<Instrument> hits = new ListView<>();
    private final Label status = new Label();
    private final Popup popup = new Popup();
    private final PauseTransition typing = new PauseTransition(Duration.millis(350));
    private Consumer<Instrument> onChosen = instrument -> { };
    private long version;

    CompactInstrumentSearch(MarketOverview overview, Executor worker, String id) {
        super(6);
        this.overview = overview;
        this.worker = worker;
        getStyleClass().add("compact-instrument-search");
        setAlignment(Pos.CENTER_LEFT);
        field.setId(id);
        field.setPromptText("Instrument: Name, ISIN oder WKN");
        field.setTooltip(new Tooltip("Instrument für dieses Fenster suchen · Enter: bester Treffer"));
        field.setPrefColumnCount(18);
        HBox.setHgrow(field, Priority.ALWAYS);
        getChildren().addAll(Icons.of(Icons.SEARCH, 14), field);
        configurePopup();
        typing.setOnFinished(event -> search(false));
        field.textProperty().addListener((observable, oldValue, value) -> {
            // Any edit makes answers for the previous text obsolete, also an Enter still in flight.
            version++;
            if (value == null || value.strip().length() < 2) {
                typing.stop();
                hide();
            } else {
                typing.playFromStart();
            }
        });
        field.setOnAction(event -> {
            Instrument selected = hits.getSelectionModel().getSelectedItem();
            if (popup.isShowing() && selected != null) choose(selected);
            else search(true);
        });
        field.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            switch (event.getCode()) {
                case DOWN -> {
                    if (popup.isShowing()) {
                        hits.requestFocus();
                        hits.getSelectionModel().selectNext();
                        event.consume();
                    }
                }
                case ESCAPE -> {
                    hide();
                    field.clear();
                    event.consume();
                }
                default -> { }
            }
        });
    }

    void setOnChosen(Consumer<Instrument> handler) {
        onChosen = handler == null ? instrument -> { } : handler;
    }

    TextField field() {
        return field;
    }

    List<Instrument> hits() {
        return List.copyOf(hits.getItems());
    }

    void focus() {
        field.requestFocus();
        field.selectAll();
    }

    /** Search now; {@code takeBest} chooses an unambiguous hit at once, like Enter. */
    void search(boolean takeBest) {
        String query = field.getText() == null ? "" : field.getText().strip();
        if (query.length() < 2) return;
        typing.stop();
        long request = ++version;
        status.setText("Suche …");
        worker.execute(() -> {
            try {
                InstrumentSearchResult result = overview.findInstruments(query);
                Platform.runLater(() -> { if (request == version && query.equals(currentQuery())) show(query, result, takeBest); });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> {
                    if (request != version) return;
                    hits.getItems().clear();
                    status.setText(InstrumentText.failure(failure));
                    showPopup();
                });
            }
        });
    }

    private String currentQuery() {
        return field.getText() == null ? "" : field.getText().strip();
    }

    private void show(String query, InstrumentSearchResult result, boolean takeBest) {
        hits.getItems().setAll(result.instruments());
        Optional<Instrument> best = SelectionDefaults.instrument(result.instruments(), query);
        best.ifPresent(hits.getSelectionModel()::select);
        String hint = InstrumentText.incompleteHint(result);
        status.setText(result.instruments().isEmpty() ? "Keine Treffer"
                : result.instruments().size() + " Treffer" + (hint.isEmpty() ? "" : " · " + hint));
        if (takeBest && best.isPresent() && (result.instruments().size() == 1 || exact(best.get(), query))) {
            choose(best.get());
            return;
        }
        showPopup();
    }

    private static boolean exact(Instrument instrument, String query) {
        return query.equalsIgnoreCase(instrument.id()) || query.equalsIgnoreCase(instrument.wkn())
                || query.equalsIgnoreCase(instrument.isin()) || query.equalsIgnoreCase(instrument.symbol());
    }

    private void choose(Instrument instrument) {
        hide();
        field.clear();
        onChosen.accept(instrument);
    }

    private void configurePopup() {
        hits.setPrefHeight(220);
        hits.setPrefWidth(360);
        hits.setCellFactory(ignored -> new ListCell<>() {
            @Override protected void updateItem(Instrument item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                Label name = new Label(item.name());
                Label detail = new Label(String.join(" · ", List.of(item.type(), item.wkn(), item.venue()).stream()
                        .filter(value -> !value.isBlank()).toList()));
                detail.getStyleClass().add("caption");
                setGraphic(new VBox(1, name, detail));
            }
        });
        hits.setOnMouseClicked(event -> {
            Instrument selected = hits.getSelectionModel().getSelectedItem();
            if (event.getButton() == MouseButton.PRIMARY && selected != null && event.isStillSincePress()) choose(selected);
        });
        hits.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            Instrument selected = hits.getSelectionModel().getSelectedItem();
            switch (event.getCode()) {
                case ENTER -> {
                    if (selected != null) choose(selected);
                    event.consume();
                }
                case ESCAPE -> {
                    hide();
                    field.requestFocus();
                    event.consume();
                }
                default -> { }
            }
        });
        // A hit can go to another window too: drag it there instead of clicking it.
        InstrumentDrag.source(hits, () -> Optional.ofNullable(hits.getSelectionModel().getSelectedItem())
                .map(InstrumentTransfer::of));
        status.getStyleClass().add("caption");
        VBox content = new VBox(hits, status);
        content.getStyleClass().add("search-popup");
        popup.getContent().add(content);
        popup.setAutoHide(true);
        popup.setAutoFix(true);
    }

    private void showPopup() {
        if (getScene() == null || getScene().getWindow() == null) return;
        var bounds = localToScreen(getBoundsInLocal());
        if (bounds == null) return;
        if (!popup.isShowing()) popup.show(this, bounds.getMinX(), bounds.getMaxY() + 4);
    }

    void hide() {
        if (popup.isShowing()) popup.hide();
    }

    boolean popupShowing() {
        return popup.isShowing();
    }

    /** For a window's title bar: the field alone, low and narrow. */
    CompactInstrumentSearch inTitle() {
        getStyleClass().add("in-title");
        getChildren().setAll(field);
        field.setPromptText("Name, WKN, ISIN");
        field.setPrefWidth(TITLE_WIDTH);
        field.setMinWidth(TITLE_LEAST);
        // The press that closes the hits still does what it was meant for.
        popup.setConsumeAutoHidingEvents(false);
        return this;
    }
}
