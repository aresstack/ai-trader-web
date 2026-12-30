package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.subscriptions.NewsSubscription;
import com.aresstack.aitrader.application.subscriptions.NewsSubscriptions;
import com.aresstack.aitrader.application.workspace.PanelSettings.NewsSettings;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.ui.Dialogs;
import demo.ui.fx.workspace.ActiveDesk;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.stage.Popup;
import javafx.stage.Window;

import java.util.List;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Following a topic from anywhere in the program: the entry in the right-click menu of every security, and the small
 * strip in which the topic is entered. What is followed is read and cancelled in the news window.
 */
public final class FollowActions {
    /** Place in the common menu, see {@link InstrumentActions#register}: with the watchlist, which also keeps an eye on something. */
    private static final int ORDER = 420;
    /** What the strip's shadow takes on both sides together. */
    private static final double SHADOW = 32;
    private static final double BELOW = 4;

    private final NewsSubscriptions orders;
    private final ResearchServices services;
    private Popup popup;

    FollowActions(NewsSubscriptions orders, ResearchServices services) {
        this.orders = orders;
        this.services = services;
    }

    /** @param topic what to search for to hear about a security, e.g. the everyday name of the share behind a warrant */
    void install(InstrumentActions menus, Function<Instrument, String> topic) {
        menus.register("follow", ORDER, target -> {
            MenuItem item = new MenuItem("Thema verfolgen …");
            item.setOnAction(event -> {
                Point2D at = place(item, target.owner());
                open(target.owner(), at.getX(), at.getY(), topic.apply(target.instrument()), shown());
            });
            return List.of(item);
        });
    }

    /** Where the menu of this entry stood, so that the strip opens at the same place. */
    static Point2D place(MenuItem item, Node owner) {
        ContextMenu menu = item.getParentPopup();
        if (menu != null && !Double.isNaN(menu.getAnchorX())) return new Point2D(menu.getAnchorX(), menu.getAnchorY());
        Bounds bounds = owner == null || owner.getScene() == null ? null : owner.localToScreen(owner.getBoundsInLocal());
        return bounds == null ? new Point2D(200, 200) : new Point2D(bounds.getCenterX(), bounds.getCenterY());
    }

    /** Whoever has no news window of their own gets the one of the program, with what was just ordered. */
    private FollowInput.Answer shown() {
        return new FollowInput.Answer() {
            @Override public void followed(NewsSubscription order) {
                services.find(ActiveDesk.class).map(ActiveDesk::get)
                        .ifPresent(desk -> desk.execute(new WorkspaceCommand.ShowNews(NewsSettings.following(order.origin()))));
            }

            @Override public void refused(String why) {
                Logger.getLogger(FollowActions.class.getName()).log(Level.INFO, "Thema nicht verfolgt: {0}", why);
                services.find(ActiveDesk.class).map(ActiveDesk::get).ifPresent(desk -> desk.reportFailure("Thema nicht verfolgt: " + why));
            }
        };
    }

    /**
     * Opens the strip for a new topic; it goes when the user clicks elsewhere. On the JavaFX thread.
     *
     * @param topic a proposal for what to search for, or empty
     */
    void open(Node owner, double screenX, double screenY, String topic, FollowInput.Answer answer) {
        close();
        Popup window = new Popup();
        FollowInput strip = new FollowInput(orders, topic, answer, window::hide);
        window.setAutoHide(true);
        window.setAutoFix(true);
        window.getContent().add(strip);
        window.setOnHidden(event -> strip.gone());
        popup = window;
        window.show(owner, inside(owner, screenX), screenY);
        // Only now is there a window that can have the keyboard.
        Platform.runLater(strip::focus);
    }

    /** Opens the strip below a button, its right edge below that of the button where there is room. */
    void openUnder(Node button, String topic, FollowInput.Answer answer) {
        Bounds bounds = button.localToScreen(button.getBoundsInLocal());
        if (bounds == null) return;
        open(button, bounds.getMaxX() - FollowInput.WIDTH, bounds.getMaxY() + BELOW, topic, answer);
    }

    /** Not beyond the edges of the program's window: there it would lie on the next screen or on other programs. */
    private static double inside(Node owner, double x) {
        Window around = owner.getScene() == null ? null : owner.getScene().getWindow();
        return around == null ? x : Math.max(around.getX(), Math.min(x, around.getX() + around.getWidth() - FollowInput.WIDTH - SHADOW));
    }

    void close() {
        if (popup != null) popup.hide();
        popup = null;
    }

    /** The strip on screen, or null; for tests. */
    FollowInput showing() {
        return popup != null && popup.isShowing() ? (FollowInput) popup.getContent().getFirst() : null;
    }

    /** Asks once, then cancels; true when it is gone. */
    boolean cancel(Window owner, NewsSubscription order) {
        ButtonType cancel = new ButtonType("Abbestellen", ButtonBar.ButtonData.OK_DONE), keep = new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert ask = new Alert(Alert.AlertType.CONFIRMATION, "„" + order.label() + "“ abbestellen? Die gesammelten Meldungen verschwinden.", cancel, keep);
        ask.setTitle("Abo abbestellen");
        ask.setHeaderText(null);
        if (owner != null) ask.initOwner(owner);
        Dialogs.decorate(ask);
        return ask.showAndWait().orElse(keep) == cancel && orders.unsubscribe(order.id(), NewsSubscription.USER);
    }
}
