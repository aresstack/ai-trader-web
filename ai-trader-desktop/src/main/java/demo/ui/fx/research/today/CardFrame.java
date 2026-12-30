package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.today.TodayOverview;
import com.aresstack.aitrader.application.today.TodayText;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.css.PseudoClass;
import javafx.geometry.Side;
import javafx.scene.AccessibleRole;
import javafx.scene.Cursor;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;

import java.time.LocalDate;
import java.util.List;

/**
 * The frame of a card: its title, which leads to the window with the whole of it, a sign while its content is on its
 * way, since when it stands if it is not fresh, and a menu that appears with the mouse. What is in it is up to the
 * subclass, which lays it out below {@link PageFit#TITLE}.
 */
abstract class CardFrame extends Region {
    private static final PseudoClass LEADS = PseudoClass.getPseudoClass("leads");
    private static final PseudoClass NAMED = PseudoClass.getPseudoClass("named");
    private static final PseudoClass MOVING = PseudoClass.getPseudoClass("moving");
    private static final double BUSY = 13;

    /** What the page does for its cards. */
    interface Host extends Lead.Host {
        /** The title was clicked. */
        void open(CardFrame card);

        boolean opens(CardFrame card);

        /** What the menu of the card offers now. */
        List<MenuItem> offers(CardFrame card);

        /** The title is held and moved, or let go. */
        void held(CardFrame card, MouseEvent event);
    }

    private final Host host;
    private final Label title = new Label();
    private final Label since = new Label();
    private final ProgressIndicator busy = new ProgressIndicator();
    private final IconButton more = new IconButton(Icons.MORE, "Karte verschieben oder ausblenden");
    private final Tooltip meaning = new Tooltip();
    private final Tooltip reason = new Tooltip();
    private TodayOverview.Shown shown;

    CardFrame(Host host, String style) {
        this.host = host;
        getStyleClass().addAll("today-card", style);
        title.getStyleClass().add("card-title");
        title.setMinSize(0, 0);
        title.setAccessibleRole(AccessibleRole.BUTTON);
        meaning.setWrapText(true);
        meaning.setMaxWidth(420);
        title.setTooltip(meaning);
        since.getStyleClass().add("since");
        since.setMinSize(0, 0);
        reason.setWrapText(true);
        reason.setMaxWidth(420);
        busy.setMinSize(BUSY, BUSY);
        busy.setPrefSize(BUSY, BUSY);
        busy.setMaxSize(BUSY, BUSY);
        busy.setMouseTransparent(true);
        more.getStyleClass().add("card-more");
        ContextMenu menu = new ContextMenu();
        // Without an entry the menu would not open and so never be filled.
        menu.getItems().add(new MenuItem("…"));
        menu.setOnShowing(event -> menu.getItems().setAll(host.offers(this)));
        AdvisorMay.open(more, () -> host.offers(this)).setOnAction(event -> menu.show(more, Side.BOTTOM, 0, 0));
        getChildren().addAll(title, since, busy, more);

        title.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.isStillSincePress()) host.open(this);
        });
        title.setOnKeyPressed(event -> {
            if (event.getCode() != KeyCode.ENTER && event.getCode() != KeyCode.SPACE) return;
            host.open(this);
            event.consume();
        });
        title.addEventHandler(MouseEvent.MOUSE_PRESSED, event -> host.held(this, event));
        title.addEventHandler(MouseEvent.MOUSE_DRAGGED, event -> host.held(this, event));
        title.addEventHandler(MouseEvent.MOUSE_RELEASED, event -> host.held(this, event));
        setOnContextMenuRequested(event -> {
            menu.show(this, event.getScreenX(), event.getScreenY());
            event.consume();
        });
    }

    final String key() {
        return shown.key();
    }

    final TodayOverview.Shown shown() {
        return shown;
    }

    /**
     * @param online without a connection the page says once for all since when everything stands
     * @param today  the day of the page
     */
    final void show(TodayOverview.Shown next, boolean online, LocalDate today) {
        boolean changed = shown == null || !shown.content().equals(next.content()) || shown.loading() != next.loading();
        shown = next;
        title.setText(next.title());
        meaning.setText(next.meaning().isBlank() ? next.title() : next.meaning());
        boolean leads = host.opens(this);
        title.pseudoClassStateChanged(LEADS, leads);
        title.setCursor(leads ? Cursor.HAND : null);
        title.setFocusTraversable(leads);
        boolean stale = online && next.old() && next.at() != null;
        since.setText(stale ? "Stand " + TodayText.moment(next.at(), today) : "");
        since.setVisible(stale);
        reason.setText(next.problem());
        since.setTooltip(stale && !next.problem().isBlank() ? reason : null);
        busy.setVisible(next.loading());
        if (changed) update(next);
        requestLayout();
    }

    abstract void update(TodayOverview.Shown shown);

    /** Named by an advisor. */
    final void name(boolean named) {
        pseudoClassStateChanged(NAMED, named);
    }

    final void moving(boolean held) {
        pseudoClassStateChanged(MOVING, held);
    }

    @Override protected void layoutChildren() {
        double right = getWidth() - 4;
        double middle = PageFit.TITLE / 2 + 1;
        more.resizeRelocate(right - more.prefWidth(-1), snapPositionY(middle - more.prefHeight(-1) / 2), more.prefWidth(-1), more.prefHeight(-1));
        right -= more.prefWidth(-1) + 2;
        if (busy.isVisible()) {
            busy.resizeRelocate(right - BUSY, snapPositionY(middle - BUSY / 2), BUSY, BUSY);
            right -= BUSY + 6;
        }
        double width = Math.min(Math.ceil(title.prefWidth(-1)), Math.max(0, right - PageFit.SIDE));
        double tall = Math.ceil(title.prefHeight(-1));
        double top = snapPositionY(middle - tall / 2);
        title.resizeRelocate(PageFit.SIDE, top, width, tall);
        double from = PageFit.SIDE + width + 8;
        double small = Math.ceil(since.prefHeight(-1));
        since.resizeRelocate(from, top + tall - small, Math.max(0, right - from), small);
    }
}
