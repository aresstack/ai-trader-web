package demo.ui.fx.shell;

import com.aresstack.aitrader.application.search.ProgramEntry;
import com.aresstack.aitrader.application.search.ProgramSearch;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.search.InstrumentFinder;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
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
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.stage.Popup;
import javafx.stage.PopupWindow;
import javafx.util.Duration;

import java.util.List;

/**
 * The search in the title bar. At rest it takes a small place in the bar; while it is in use it grows out of
 * that place to the left, over whatever is there, so nothing in the bar ever moves for it. Its use begins with
 * a press on it or Ctrl+K and ends with a press anywhere else, an opened hit or Escape. The user drags both
 * widths at the left edge, see {@link SearchFieldWidth}.
 *
 * <p>Result first: Enter opens the chart of the selected hit, which is the best one at first; Shift+Enter prepares an
 * order; Alt+Enter adds to the watchlist; Escape collapses. No modal dialogs. How hits are found and listed is the
 * same as in the windows, see {@link InstrumentFinder}. Only here it also finds what the program itself has to offer:
 * windows, commands, settings and whatever features make known to {@link ProgramSearch}.
 */
public final class GlobalSearch extends Region {
    private static final PseudoClass FOCUSED = PseudoClass.getPseudoClass("contains-focus");
    private static final Duration GROWING = Duration.millis(140);
    /** The strip over the left edge that takes the drag. */
    private static final double GRIP = 8;
    /** All tabs above the hits side by side. */
    private static final double HITS_WIDTH = 480;

    private final DesktopContext context;
    private final FxPerspectives perspectives;
    private final SearchFieldWidth widths;
    /** The visible field; its right edge is the right edge of this region, its left edge may lie outside of it. */
    private final HBox box = new HBox(6);
    private final Region grip = new Region();
    private final javafx.scene.control.TextField field = new javafx.scene.control.TextField();
    private final InstrumentFinder finder;
    /** How far the field has grown: 0 at rest, 1 in use. */
    private final DoubleProperty growth = new SimpleDoubleProperty();
    private final Timeline growing = new Timeline();
    private boolean wide;
    private boolean buttonDown;
    /** The most the bar allows at rest and in use. */
    private double widestResting = Double.MAX_VALUE, widestGrown = Double.MAX_VALUE;
    private double dragX, dragWidth;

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
        // The lessons point at the field by the first words of this.
        field.setTooltip(new Tooltip("Name, Symbol, ISIN oder WKN · Enter: Chart · Umschalt+Enter: Order · Alt+Enter: Watchlist\n"
                + "Findet auch Fenster, Befehle, Einstellungen, Anleitungen und Fachbegriffe."));
        // JavaFX hands the focus on by itself: when the program starts, when the focused window closes, when the
        // perspective changes. The search takes it only from a press on it or from its shortcut.
        field.setFocusTraversable(false);
        HBox.setHgrow(field, Priority.ALWAYS);
        box.getChildren().addAll(Icons.of(Icons.SEARCH, 14), field);
        getChildren().addAll(box, grip);
        configureGrip();
        finder = new InstrumentFinder(field, context.overview(), context.worker(), this::place, this::open);
        finder.setOnCancelled(this::leave);
        context.research().find(ProgramSearch.class).ifPresent(program -> finder.alsoFind(program, this::open));
        growth.addListener(observable -> requestLayout());
        // The search lives as long as the title bar; the subscription may stay for the session.
        widths.onChange(() -> {
            follow();
            requestLayout();
        });
        watchUse();
        field.focusedProperty().addListener((observable, was, focused) -> box.pseudoClassStateChanged(FOCUSED, focused));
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

    /** Under the field and flush with its right edge, the one that stays in place. */
    private void place(Popup popup, Region hits) {
        Bounds bounds = localToScreen(getLayoutBounds());
        hits.setPrefWidth(Math.max(HITS_WIDTH, shownWidth()));
        popup.setAnchorLocation(PopupWindow.AnchorLocation.CONTENT_TOP_RIGHT);
        popup.show(this, bounds.getMaxX(), bounds.getMaxY() + 4);
    }

    private void open(ProgramEntry entry) {
        leave();
        entry.open();
    }

    private void open(Instrument instrument, boolean shift, boolean alt) {
        leave();
        var workspace = perspectives.active();
        if (shift) {
            // The order ticket follows group A.
            workspace.execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, instrument));
            workspace.execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
        } else if (alt) {
            context.worker().execute(() -> {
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
        } else {
            // A new, independent chart window; charts and other windows already open keep their instrument.
            workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, instrument, null));
        }
    }
}
