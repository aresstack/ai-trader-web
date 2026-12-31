package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.analysis.alerts.DrawingCondition;
import com.aresstack.aitrader.analysis.alerts.DrawnLines;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingScope;
import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertLists;
import com.aresstack.aitrader.application.alerts.AlertRequest;
import com.aresstack.aitrader.application.alerts.AlertView;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.stage.Popup;
import javafx.stage.Window;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Setting an alarm from anywhere in the program: the entries in the right-click menu of every security, and the small
 * strip in which an alarm is entered or changed. Any window that wants to offer an alarm calls {@link #open}.
 */
public final class AlertActions {
    /** Place in the common menu, see {@link InstrumentActions#register}. */
    private static final int ORDER = 200;
    /** What the strip's shadow takes on both sides together. */
    private static final double SHADOW = 32;

    private final AlertDesk desk;
    private final AlertSupplies supplies;
    private final DesktopContext context;
    private final AlertLines lines;
    private final Clock clock;
    private Popup popup;
    private AlertInput input;

    AlertActions(AlertDesk desk, AlertSupplies supplies, DesktopContext context, AlertLines lines, Clock clock) {
        this.desk = desk;
        this.supplies = supplies;
        this.context = context;
        this.lines = lines;
        this.clock = clock;
    }

    void install(InstrumentActions menus) {
        menus.register("alarm", ORDER, this::items);
    }

    private List<MenuItem> items(InstrumentActions.Target target) {
        List<MenuItem> items = new ArrayList<>();
        if (target.price() != null) {
            List<Alert> there = at(target);
            for (Alert alert : there) {
                items.add(item("Alarm " + alert.text() + " ändern …", target, (x, y) -> change(target.owner(), x, y, alert)));
                items.add(item("Alarm " + alert.text() + " löschen", target, (x, y) -> desk.remove(alert.id())));
            }
            if (!there.isEmpty()) return items;
            // Two clicks and it is set. From which side the price comes does not matter to whoever points at one.
            items.add(item("Alarm bei " + AlertText.price(target.price(), currency(target)), target, (x, y) -> desk.add(AlertRequest.of(target.instrument(),
                    target.listing(), new PriceCondition(PriceCondition.Side.REACHED, target.price(), false)))));
        }
        items.add(item("Alarm …", target, (x, y) -> open(target.owner(), x, y, target.instrument(), target.listing(), target.price())));
        AlertOccasion.of(target.from()).ifPresent(occasion -> items.add(on(target.instrument(), occasion)));
        return items;
    }

    /**
     * The entry for what a window is all about, e.g. "Alarm bei Insiderkauf" where the reports of a share are listed: one
     * click and it counts, a tick says that it does, another click takes it away. The common menu has it by itself where
     * {@link InstrumentActions.Target#from()} is such a window; this is for any other place.
     */
    public MenuItem on(Instrument instrument, AlertOccasion occasion) {
        AlertCondition condition = occasion.condition();
        AlertKind kind = desk.kinds().find(condition.kind()).orElseThrow();
        Optional<String> not = kind.unavailable(instrument, null);
        List<Alert> there = desk.alerts(instrument).stream().filter(alert -> alert.condition().equals(condition)).toList();
        boolean counts = there.stream().anyMatch(alert -> !alert.proposed());
        CheckMenuItem item = new CheckMenuItem(occasion.label() + not.map(why -> " (" + why + ")").orElse(""));
        item.setDisable(not.isPresent());
        item.setSelected(counts);
        item.setOnAction(event -> {
            if (counts) there.forEach(alert -> desk.remove(alert.id()));
            else if (!there.isEmpty()) desk.arm(there.getFirst().id());
            else desk.add(AlertRequest.of(instrument, null, condition).repeating(kind.repeats()));
        });
        return item;
    }

    /** The alarms whose line was clicked on; the chart then names the very price of the line. */
    private List<Alert> at(InstrumentActions.Target target) {
        return desk.views().stream().filter(view -> view.alert().on() && view.mark() != null && view.mark().compareTo(target.price()) == 0
                && view.follows() != null && view.follows().instrumentId().equals(target.instrument().id())
                && view.state() != AlertView.State.PROPOSED).map(AlertView::alert).toList();
    }

    private static String currency(InstrumentActions.Target target) {
        return target.listing() != null && !target.listing().currency().isBlank() ? target.listing().currency() : target.instrument().currency();
    }

    private interface At {
        void run(double screenX, double screenY);
    }

    /** An entry that knows where its menu stood, so that the strip opens at the same place. */
    private static MenuItem item(String text, InstrumentActions.Target target, At action) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(event -> {
            ContextMenu menu = item.getParentPopup();
            Point2D at = menu == null || Double.isNaN(menu.getAnchorX()) ? null : new Point2D(menu.getAnchorX(), menu.getAnchorY());
            if (at == null) at = middle(target.owner());
            action.run(at.getX(), at.getY());
        });
        return item;
    }

    private static Point2D middle(Node owner) {
        Bounds bounds = owner == null || owner.getScene() == null ? null : owner.localToScreen(owner.getBoundsInLocal());
        return bounds == null ? new Point2D(200, 200) : new Point2D(bounds.getCenterX(), bounds.getCenterY());
    }

    /**
     * Opens the strip for a new alarm. On the JavaFX thread.
     *
     * @param owner      the node it belongs to; it goes when the user clicks elsewhere
     * @param instrument the security, or null when the user is to choose one
     * @param listing    the venue whose price counts, or null for the usual one
     * @param price      a price the user has pointed at, or null for a sensible one
     */
    public void open(Node owner, double screenX, double screenY, Instrument instrument, Listing listing, BigDecimal price) {
        open(owner, screenX, screenY, strip -> strip.create(instrument, listing, price));
    }

    /**
     * Opens the strip for an alarm on every security of a list, each for itself. On the JavaFX thread.
     *
     * @param list the id of a watchlist, or {@link com.aresstack.aitrader.application.alerts.sources.OwnLists#DEPOT}
     */
    public void openList(Node owner, double screenX, double screenY, String list) {
        AlertLists.Listed whole = desk.lists().find(list).orElseThrow(() -> new IllegalArgumentException("Diese Liste gibt es nicht."));
        open(owner, screenX, screenY, strip -> strip.create(whole));
    }

    /** Whether a price can come to this drawing; a note or a circle has no line for it. */
    public static boolean touchable(Drawing drawing) {
        return DrawnLines.touchable(drawing);
    }

    /**
     * Opens the strip for an alarm on a line the user has drawn into the chart. On the JavaFX thread.
     *
     * @param price  where on the drawing the user pointed, so that the nearest of its lines is taken; or null
     * @param period the candles the chart shows: between them the line runs straight, in every chart a little differently
     */
    public void onDrawing(Node owner, double screenX, double screenY, Instrument instrument, Listing listing, Drawing drawing, BigDecimal price, AggregationPeriod period) {
        List<DrawnLines.Line> lines = DrawnLines.of(DrawingScope.of(listing), drawing);
        if (lines.isEmpty()) throw new IllegalArgumentException("Diese Zeichnung hat keine Linie, die ein Kurs berühren kann.");
        DrawnLines.Line line = price == null ? lines.getFirst() : DrawnLines.nearest(lines, price);
        Map<String, String> settings = new HashMap<>(Map.of("line", line.reference()));
        if (period != AggregationPeriod.ONE_DAY) settings.put("bars", "intraday");
        open(owner, screenX, screenY, strip -> strip.create(instrument, listing, DrawingCondition.KIND, settings));
    }

    /** Opens the strip with an alarm that is there, to change it. On the JavaFX thread. */
    public void change(Node owner, double screenX, double screenY, Alert alert) {
        open(owner, screenX, screenY, strip -> strip.change(alert));
    }

    private void open(Node owner, double x, double y, Consumer<AlertInput> fill) {
        close();
        AlertInput strip = new AlertInput(desk, supplies, context, lines, clock);
        Popup window = new Popup();
        window.setAutoHide(true);
        window.setAutoFix(true);
        window.getContent().add(strip);
        window.setOnHidden(event -> strip.closed());
        strip.onClose(window::hide);
        fill.accept(strip);
        popup = window;
        input = strip;
        window.show(owner, inside(owner, x), y);
        // Only now is there a window that can have the keyboard.
        Platform.runLater(strip::focus);
    }

    /** Not beyond the right edge of the program's window: there it would lie on the next screen or on other programs. */
    private static double inside(Node owner, double x) {
        Window around = owner.getScene() == null ? null : owner.getScene().getWindow();
        return around == null ? x : Math.max(around.getX(), Math.min(x, around.getX() + around.getWidth() - AlertInput.WIDTH - SHADOW));
    }

    void close() {
        if (popup != null) popup.hide();
        popup = null;
        input = null;
    }

    /** The strip on screen, or null. */
    AlertInput showing() {
        return popup != null && popup.isShowing() ? input : null;
    }
}
