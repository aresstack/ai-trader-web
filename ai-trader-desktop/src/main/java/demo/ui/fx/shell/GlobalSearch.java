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
import javafx.beans.InvalidationListener;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.css.PseudoClass;
import javafx.event.EventHandler;
import javafx.event.EventTarget;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.stage.PopupWindow;
import javafx.util.Duration;

import java.util.List;
import java.util.Optional;

/**
 * The search in the title bar. At rest it takes a small place in the bar; while it is in use it grows out of
 * that place to the left, over whatever is there, so nothing in the bar ever moves for it. Its use begins with
 * a press on it or Ctrl+K and ends with a press anywhere else, an opened hit or Escape. The user drags both
 * widths at the left edge, see {@link SearchFieldWidth}.
 *
 * <p>Result first: Enter selects the best hit and opens the chart; Shift+Enter prepares an
 * order; Alt+Enter adds to the watchlist; Escape collapses. No modal dialogs.
 */
public final class GlobalSearch extends Region {
    private static final PseudoClass FOCUSED = PseudoClass.getPseudoClass("contains-focus");
    private static final Duration GROWING = Duration.millis(140);
    /** The strip over the left edge that takes the drag. */
    private static final double GRIP = 8;
    private static final double HITS_WIDTH = 420;

    private final DesktopContext context;
    private final FxPerspectives perspectives;
    private final SearchFieldWidth widths;
    /** The visible field; its right edge is the right edge of this region, its left edge may lie outside of it. */
    private final HBox box = new HBox(6);
    private final Region grip = new Region();
    private final javafx.scene.control.TextField field = new javafx.scene.control.TextField();
    private final ListView<Instrument> hits = new ListView<>();
    private final Label status = new Label();
    private final VBox content = new VBox(hits, status);
    private final Popup popup = new Popup();
    /** How far the field has grown: 0 at rest, 1 in use. */
    private final DoubleProperty growth = new SimpleDoubleProperty();
    private final Timeline growing = new Timeline();
    private boolean wide;
    private boolean buttonDown;
    /** The most the bar allows at rest and in use. */
    private double widestResting = Double.MAX_VALUE, widestGrown = Double.MAX_VALUE;
    private double dragX, dragWidth;
    private long version;

    public GlobalSearch(DesktopContext context, FxPerspectives perspectives) {
        this(context, perspectives, SearchFieldWidth.get());
    }

    GlobalSearch(DesktopContext context, FxPerspectives perspectives, SearchFieldWidth widths) {
        this.context = context;
        this.perspectives = perspectives;
        this.widths = widths;
        box.getStyleClass().add("global-search");
        box.setAlignment(Pos.CENTER_LEFT);
        field.setId("global-search");
        field.setPromptText("Suchen  Strg+K");
        field.setTooltip(new Tooltip("Name, Symbol, ISIN oder WKN · Enter: Chart · Umschalt+Enter: Order · Alt+Enter: Watchlist"));
        // JavaFX hands the focus on by itself: when the program starts, when the focused window closes, when the
        // perspective changes. The search takes it only from a press on it or from its shortcut.
        field.setFocusTraversable(false);
        HBox.setHgrow(field, Priority.ALWAYS);
        box.getChildren().addAll(Icons.of(Icons.SEARCH, 14), field);
        getChildren().addAll(box, grip);
        configureGrip();
        configurePopup();
        growth.addListener(observable -> requestLayout());
        // The search lives as long as the title bar; the subscription may stay for the session.
        widths.onChange(() -> {
            follow();
            requestLayout();
        });
        watchUse();
        field.focusedProperty().addListener((observable, was, focused) -> {
            box.pseudoClassStateChanged(FOCUSED, focused);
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

    /**
     * What the bar can spare, set by the bar whenever it is laid out.
     *
     * @param resting the widest place in the bar the search may take
     * @param grown   how far it may reach to the left from its right edge while it is in use
     */
    void allow(double resting, double grown) {
        if (resting == widestResting && grown == widestGrown) return;
        widestResting = resting;
        widestGrown = grown;
        requestLayout();
    }

    /** The place the search takes in the bar: the width the user chose, as far as the bar can spare it. */
    double restingWidth() {
        return Math.min(widths.resting(), widestResting);
    }

    /** The width the field shows right now, measured from its right edge. */
    double shownWidth() {
        double resting = restingWidth();
        return resting + growth.get() * (grownWidth() - resting);
    }

    private double grownWidth() {
        return Math.max(restingWidth(), Math.min(widths.grown(), widestGrown));
    }

    @Override protected double computePrefWidth(double height) {
        return restingWidth();
    }

    @Override protected double computePrefHeight(double width) {
        return box.prefHeight(-1);
    }

    @Override protected void layoutChildren() {
        double left = snapPositionX(getWidth() - shownWidth());
        box.resizeRelocate(left, 0, getWidth() - left, getHeight());
        grip.resizeRelocate(left - GRIP / 2, 0, GRIP, getHeight());
    }

    /**
     * The scene's focus owner tells whether the search is in use. The field's own focused flag does not: it goes
     * off and on with the window, and coming back from another program must not move anything.
     */
    private void watchUse() {
        // Growing waits until the button is up again: text must not slide away under a mouse that is just
        // setting the cursor or selecting in it.
        box.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> buttonDown = true);
        box.setOnMousePressed(event -> field.requestFocus());
        box.addEventFilter(MouseEvent.MOUSE_RELEASED, event -> {
            buttonDown = false;
            follow();
        });
        InvalidationListener owner = observable -> follow();
        EventHandler<MouseEvent> press = event -> {
            // Not everything one can press takes the focus, the bar itself or an empty area do not.
            if (inUse() && !within(event.getTarget())) leave();
        };
        sceneProperty().addListener((observable, before, scene) -> {
            if (before != null) {
                before.focusOwnerProperty().removeListener(owner);
                before.removeEventFilter(MouseEvent.MOUSE_PRESSED, press);
            }
            if (scene != null) {
                scene.focusOwnerProperty().addListener(owner);
                scene.addEventFilter(MouseEvent.MOUSE_PRESSED, press);
            }
        });
    }

    private boolean inUse() {
        return getScene() != null && getScene().getFocusOwner() == field;
    }

    private boolean within(EventTarget target) {
        Node node = target instanceof Node hit ? hit : null;
        while (node != null && node != this) node = node.getParent();
        return node != null;
    }

    private void leave() {
        getParent().requestFocus();
    }

    /** Grows or shrinks the field to what its use and the setting ask for. */
    private void follow() {
        boolean asked = inUse() && widths.grows();
        if (asked == wide || asked && buttonDown) return;
        wide = asked;
        growing.stop();
        growing.getKeyFrames().setAll(new KeyFrame(GROWING, new KeyValue(growth, wide ? 1 : 0)));
        growing.playFromStart();
    }

    private void configureGrip() {
        grip.setCursor(Cursor.H_RESIZE);
        Tooltip.install(grip, new Tooltip("Ziehen: Breite des Suchfelds · Doppelklick: Standardbreite"));
        // The strip keeps its events: below it the bar moves the window and its edge resizes it.
        grip.setOnMousePressed(event -> {
            dragX = event.getScreenX();
            dragWidth = shownWidth();
            event.consume();
        });
        grip.setOnMouseDragged(event -> {
            if (event.isPrimaryButtonDown()) change(dragWidth + dragX - event.getScreenX());
            event.consume();
        });
        grip.setOnMouseReleased(event -> {
            widths.remember();
            event.consume();
        });
        grip.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2 && event.isStillSincePress()) {
                change(wide ? SearchFieldWidth.DEFAULT_GROWN : SearchFieldWidth.DEFAULT_RESTING);
                widths.remember();
            }
            event.consume();
        });
    }

    /** Takes a width from the user's hand: while the field is grown that of its use, otherwise its place in the bar. */
    private void change(double width) {
        if (wide) widths.setGrown(Math.max(restingWidth(), Math.min(width, widestGrown)));
        else widths.setResting(Math.max(SearchFieldWidth.LEAST, Math.min(width, widestResting)));
    }

    private void configurePopup() {
        hits.setPrefHeight(240);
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
        content.getStyleClass().add("search-popup");
        popup.getContent().add(content);
        popup.setAutoHide(true);
        popup.setAutoFix(true);
        // The press that closes the hits also reaches what was pressed, and with it ends the use of the search.
        popup.setConsumeAutoHidingEvents(false);
        popup.setAnchorLocation(PopupWindow.AnchorLocation.CONTENT_TOP_RIGHT);
    }

    private void keyPressed(KeyEvent event) {
        Instrument selected = hits.getSelectionModel().getSelectedItem();
        switch (event.getCode()) {
            case ESCAPE -> {
                hide();
                field.clear();
                leave();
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
        if (getScene() == null || popup.isShowing()) return;
        // Under the field and flush with its right edge, the one that stays in place.
        content.setPrefWidth(Math.max(HITS_WIDTH, shownWidth()));
        Bounds place = localToScreen(getLayoutBounds());
        popup.show(this, place.getMaxX(), place.getMaxY() + 4);
    }

    private void hide() {
        if (popup.isShowing()) popup.hide();
    }

    private enum Action { CHART, ORDER, WATCHLIST }

    private void open(Instrument instrument, Action action) {
        hide();
        field.clear();
        leave();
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
}
