package demo.ui.fx.watchlist;

import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.search.InstrumentFinder;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.workspace.DesktopContext;
import javafx.beans.value.ChangeListener;
import javafx.css.PseudoClass;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.stage.Popup;
import javafx.stage.PopupWindow;
import javafx.stage.Screen;

/**
 * The empty row at the end of a list of the user. A click turns it into a search by name, symbol, WKN or ISIN; Enter puts the first
 * hit on the list, and the next value can be typed at once. It stands right below the last row, and at the lower edge where there
 * are more rows than room, so nobody has to look for it.
 */
final class WatchAdder extends HBox {
    private static final PseudoClass EDGE = PseudoClass.getPseudoClass("edge");

    /** The window around it. */
    interface Owner {
        /**
         * @param group the group the row was opened for; null for behind everything else
         * @param done  to be told when the value stands there or could not be added
         */
        void add(Instrument found, String group, Runnable done);

        /** The user is done here: the keys go back to the rows. */
        void left();
    }

    private static final String PROMPT = "Wert hinzufügen …";
    private static final double HEIGHT = 26;
    /** The hits need this much room below the row; without it they open above. In a side column they are wider than the list. */
    private static final double HITS = 340, NARROWEST = 420, WIDEST = 520;

    private final Owner owner;
    private final TextField field = new TextField();
    /** The group the next value goes to, when the user has asked for one. */
    private final Label into = new Label();
    private final InstrumentFinder finder;
    private final Runnable follow = this::stand;
    /** The rows it stands below. */
    private WatchFlow rows;
    private String group;
    /** Values that are on their way to the list; the last one is named meanwhile. */
    private int coming;

    WatchAdder(DesktopContext context, Owner owner) {
        this.owner = owner;
        getStyleClass().add("watch-adder");
        setAlignment(Pos.CENTER_LEFT);
        prefHeightProperty().bind(ThemeManager.get().row(HEIGHT, 22));
        setMinHeight(Region.USE_PREF_SIZE);
        setMaxHeight(Region.USE_PREF_SIZE);
        field.setId("watchlist-add");
        field.setPromptText(PROMPT);
        field.setAccessibleText("Wert hinzufügen");
        field.setTooltip(new Tooltip("Wert hinzufügen · Name, Kürzel, WKN oder ISIN eintippen, Enter nimmt den ersten Treffer"));
        into.getStyleClass().add("adder-group");
        into.setMinWidth(0);
        into.managedProperty().bind(into.visibleProperty());
        into.setVisible(false);
        HBox.setHgrow(field, Priority.ALWAYS);
        getChildren().addAll(Icons.of(Icons.PLUS, 12), into, field);
        finder = new InstrumentFinder(field, context.overview(), context.worker(), this::place, (found, shift, alt) -> chosen(found));
        finder.setOnCancelled(owner::left);
        // The whole row is the field, its picture as well.
        addEventHandler(MouseEvent.MOUSE_PRESSED, event -> field.requestFocus());
        field.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() != KeyCode.UP || finder.isShowing() || !field.getText().isEmpty()) return;
            owner.left();
            event.consume();
        });
        ChangeListener<Node> focus = (observable, before, now) -> {
            if (before == field && now != field) rest();
        };
        sceneProperty().addListener((observable, before, now) -> {
            follow(before, now);
            if (before != null) before.focusOwnerProperty().removeListener(focus);
            if (now != null) now.focusOwnerProperty().addListener(focus);
        });
    }

    /** @param view the list or table it belongs to */
    void below(Parent view) {
        rows = new WatchFlow(view);
    }

    /** Ready to type into; for whoever does not use the mouse, and for a group that shall get a member. */
    void open(String group) {
        into(group);
        field.requestFocus();
    }

    private void into(String name) {
        group = name;
        into.setText(name == null ? "" : name.isEmpty() ? WatchRow.UNGROUPED : name);
        into.setVisible(name != null);
    }

    /** What was begun here ends as soon as the user turns to something else in the window. */
    private void rest() {
        field.clear();
        into(null);
    }

    private void chosen(Instrument found) {
        coming++;
        field.setPromptText("„" + found.name() + "“ kommt dazu …");
        owner.add(found, group, () -> {
            if (--coming == 0) field.setPromptText(PROMPT);
        });
    }

    private void place(Popup popup, Region content) {
        Bounds row = localToScreen(getLayoutBounds());
        if (row == null) return;
        Rectangle2D screen = Screen.getScreensForRectangle(row.getMinX(), row.getMinY(), 1, 1).stream().findFirst().orElse(Screen.getPrimary()).getVisualBounds();
        double below = screen.getMaxY() - row.getMaxY(), above = row.getMinY() - screen.getMinY();
        boolean upwards = below < HITS && above > below;
        content.setPrefWidth(Math.clamp(getWidth(), NARROWEST, WIDEST));
        popup.setAnchorLocation(upwards ? PopupWindow.AnchorLocation.CONTENT_BOTTOM_LEFT : PopupWindow.AnchorLocation.CONTENT_TOP_LEFT);
        popup.show(this, row.getMinX(), upwards ? row.getMinY() - 3 : row.getMaxY() + 3);
    }

    // ── Where it stands ────────────────────────────────────────

    /** The rows only know where they are once they are laid out, so the last word is spoken after that. */
    private void follow(Scene before, Scene now) {
        if (before != null) before.removePostLayoutPulseListener(follow);
        if (now != null) now.addPostLayoutPulseListener(follow);
    }

    private void stand() {
        if (rows == null || !isVisible() || getParent() == null) return;
        double y = Math.round(rows.end(getParent()));
        if (y != getTranslateY()) setTranslateY(y);
        // At the lower edge a line parts it from the rows that go on below it.
        pseudoClassStateChanged(EDGE, y > 0 && y >= Math.round(rows.bottom(getParent())));
    }
}
