package demo.ui.fx.shell;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.SelectionDefaults;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.util.Duration;

import java.util.List;
import java.util.Optional;

/**
 * Compact title-bar search that grows on focus or Ctrl+K and shows hits in a popup.
 *
 * <p>Result first: Enter selects the best hit and opens the chart; Shift+Enter prepares an
 * order; Alt+Enter adds to the watchlist; Escape collapses. No modal dialogs.
 */
public final class GlobalSearch extends HBox {
    private static final double COLLAPSED = 180;
    private static final double EXPANDED = 420;

    private final DesktopContext context;
    private final FxPerspectives perspectives;
    private final javafx.scene.control.TextField field = new javafx.scene.control.TextField();
    private final ListView<Instrument> hits = new ListView<>();
    private final Label status = new Label();
    private final Popup popup = new Popup();
    private long version;

    public GlobalSearch(DesktopContext context, FxPerspectives perspectives) {
        super(6);
        this.context = context;
        this.perspectives = perspectives;
        getStyleClass().add("global-search");
        setAlignment(Pos.CENTER_LEFT);
        setPrefWidth(COLLAPSED);
        setMinWidth(COLLAPSED);
        field.setId("global-search");
        field.setPromptText("Suchen  Strg+K");
        field.setTooltip(new Tooltip("Name, Symbol, ISIN oder WKN · Enter: Chart · Umschalt+Enter: Order · Alt+Enter: Watchlist"));
        HBox.setHgrow(field, Priority.ALWAYS);
        getChildren().addAll(Icons.of(Icons.SEARCH, 14), field);
        configurePopup();
        field.focusedProperty().addListener((observable, was, focused) -> {
            animate(focused ? EXPANDED : COLLAPSED);
            if (!focused && !hits.isFocused()) hide();
        });
        field.textProperty().addListener((observable, oldValue, value) -> {
            if (value == null || value.strip().length() < 2) hide();
        });
        field.setOnAction(event -> search(field.getText(), true));
        field.addEventFilter(KeyEvent.KEY_PRESSED, this::keyPressed);
    }

    /** Show the current key binding in the prompt, e.g. "Suchen  Strg+K"; follows rebinding. */
    public void showShortcut(javafx.beans.value.ObservableStringValue binding) {
        field.promptTextProperty().bind(javafx.beans.binding.Bindings.createStringBinding(
                () -> binding.get().isEmpty() ? "Suchen" : "Suchen  " + binding.get(), binding));
    }

    /** Focus and expand, e.g. from the Ctrl+K accelerator. */
    public void activate() {
        field.requestFocus();
        field.selectAll();
    }

    private void configurePopup() {
        hits.setPrefHeight(240);
        hits.setPrefWidth(EXPANDED);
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
            if (event.getClickCount() >= 1 && event.isStillSincePress() && hits.getSelectionModel().getSelectedItem() != null) {
                open(hits.getSelectionModel().getSelectedItem(), Action.CHART);
            }
        });
        hits.addEventFilter(KeyEvent.KEY_PRESSED, this::keyPressed);
        // A hit can also be dragged into a particular window instead of opening a new chart.
        demo.ui.fx.dnd.InstrumentDrag.source(hits, () -> Optional.ofNullable(hits.getSelectionModel().getSelectedItem())
                .map(demo.ui.fx.dnd.InstrumentTransfer::of));
        status.getStyleClass().add("caption");
        VBox content = new VBox(hits, status);
        content.getStyleClass().add("search-popup");
        popup.getContent().add(content);
        popup.setAutoHide(true);
        popup.setAutoFix(true);
    }

    private void keyPressed(KeyEvent event) {
        Instrument selected = hits.getSelectionModel().getSelectedItem();
        switch (event.getCode()) {
            case ESCAPE -> {
                hide();
                field.clear();
                getParent().requestFocus();
                event.consume();
            }
            case DOWN -> {
                if (popup.isShowing()) {
                    hits.requestFocus();
                    if (selected == null) hits.getSelectionModel().selectFirst();
                    else hits.getSelectionModel().selectNext();
                    event.consume();
                }
            }
            case UP -> {
                if (popup.isShowing()) {
                    hits.getSelectionModel().selectPrevious();
                    event.consume();
                }
            }
            case ENTER -> {
                if (popup.isShowing() && selected != null) {
                    open(selected, event.isShiftDown() ? Action.ORDER : event.isAltDown() ? Action.WATCHLIST : Action.CHART);
                    event.consume();
                } else if (!popup.isShowing()) {
                    search(field.getText(), true);
                    event.consume();
                }
            }
            default -> { }
        }
    }

    private void search(String text, boolean openBest) {
        String query = text == null ? "" : text.strip();
        if (query.length() < 2) return;
        long request = ++version;
        status.setText("Suche …");
        context.worker().execute(() -> {
            try {
                InstrumentSearchResult result = context.overview().findInstruments(query);
                Platform.runLater(() -> { if (request == version) show(query, result, openBest); });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> { if (request == version) { status.setText(InstrumentText.failure(failure)); showPopup(); } });
            }
        });
    }

    private void show(String query, InstrumentSearchResult result, boolean openBest) {
        hits.getItems().setAll(result.instruments());
        Optional<Instrument> best = SelectionDefaults.instrument(result.instruments(), query);
        best.ifPresent(hits.getSelectionModel()::select);
        String hint = InstrumentText.incompleteHint(result);
        status.setText(result.instruments().isEmpty() ? "Keine Treffer"
                : result.instruments().size() + " Treffer" + (hint.isEmpty() ? "" : " · " + hint));
        // Result first: an unambiguous hit opens the chart immediately.
        if (openBest && best.isPresent() && (result.instruments().size() == 1 || exact(best.get(), query))) {
            open(best.get(), Action.CHART);
            return;
        }
        showPopup();
    }

    private static boolean exact(Instrument instrument, String query) {
        return query.equalsIgnoreCase(instrument.id()) || query.equalsIgnoreCase(instrument.wkn())
                || query.equalsIgnoreCase(instrument.isin()) || query.equalsIgnoreCase(instrument.symbol());
    }

    private void showPopup() {
        if (getScene() == null) return;
        var bounds = localToScreen(getBoundsInLocal());
        if (!popup.isShowing()) popup.show(this, bounds.getMinX(), bounds.getMaxY() + 4);
    }

    private void hide() {
        if (popup.isShowing()) popup.hide();
    }

    private enum Action { CHART, ORDER, WATCHLIST }

    private void open(Instrument instrument, Action action) {
        hide();
        field.clear();
        getParent().requestFocus();
        var workspace = perspectives.active();
        switch (action) {
            // A new, independent chart window; charts and other windows already open keep their instrument.
            case CHART -> workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, instrument, null));
            case ORDER -> {
                // The order ticket follows group A.
                workspace.execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, instrument));
                workspace.execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
            }
            case WATCHLIST -> context.worker().execute(() -> {
                try {
                    List<Listing> listings = context.overview().listings(instrument);
                    context.listingPreference().choose(instrument, listings).ifPresentOrElse(
                            listing -> workspace.execute(new WorkspaceCommand.AddToWatchlist(null, instrument.name(), listing,
                                    instrument.isin(), instrument.wkn())),
                            () -> workspace.reportFailure("Kein Handelsplatz für " + instrument.name() + "."));
                } catch (RuntimeException failure) {
                    workspace.reportFailure(InstrumentText.failure(failure));
                }
            });
        }
    }

    private void animate(double width) {
        Timeline timeline = new Timeline(new KeyFrame(Duration.millis(140),
                new KeyValue(prefWidthProperty(), width), new KeyValue(minWidthProperty(), Math.min(width, COLLAPSED))));
        timeline.play();
    }
}
