package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertView;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.explorer.SuppliedColumn;
import demo.ui.fx.toolwindow.Icons;
import javafx.geometry.Point2D;
import javafx.scene.Cursor;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The column "Alarm" of the watchlist: the nearest alarm of each security, sorted by how near the price is. A click
 * into it sets one, as the traders of old were used to.
 */
final class AlertColumn implements SuppliedColumn, AutoCloseable {
    private static final String ENTRY = AlertColumn.class.getName();

    /**
     * What stands in the cell.
     *
     * @param way  how far the nearest alarm is, in percent; gone off counts as nothing left
     * @param tip  all alarms of the security, one a line
     */
    record Nearest(double way, String text, String tip, boolean fresh) implements Comparable<Nearest> {
        @Override public int compareTo(Nearest other) {
            return Double.compare(way, other.way);
        }
    }

    private final AlertDesk desk;
    private final AlertActions actions;
    private final Subscription changes;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile Map<String, Nearest> nearest = Map.of();

    AlertColumn(AlertDesk desk, AlertActions actions) {
        this.desk = desk;
        this.actions = actions;
        changes = desk.onChange(this::look);
    }

    @Override public QuoteColumn column() {
        return QuoteColumn.ALERT;
    }

    @Override public Object value(WatchlistEntry entry) {
        return entry == null ? null : nearest.get(entry.listing().instrumentId());
    }

    @Override public Subscription onChange(Runnable changed) {
        listeners.add(changed);
        return () -> listeners.remove(changed);
    }

    /** Looks at how far the alarms are now. Called every few seconds. */
    void look() {
        Map<String, List<AlertView>> all = new HashMap<>();
        // They come the nearest first.
        for (AlertView view : desk.views()) {
            boolean counts = view.state() == AlertView.State.FRESH || view.state() == AlertView.State.ARMED || view.state() == AlertView.State.WAITING;
            if (counts && view.alert().instrument() != null) all.computeIfAbsent(view.alert().instrument().id(), id -> new ArrayList<>()).add(view);
        }
        Map<String, Nearest> next = new HashMap<>();
        all.forEach((id, views) -> next.put(id, nearest(views)));
        if (next.equals(nearest)) return;
        nearest = Map.copyOf(next);
        listeners.forEach(Runnable::run);
    }

    private Nearest nearest(List<AlertView> views) {
        AlertView first = views.getFirst();
        boolean fresh = first.state() == AlertView.State.FRESH;
        String text = fresh ? "ausgelöst" : brief(first);
        if (views.size() > 1) text += " +" + (views.size() - 1);
        List<String> lines = views.stream().map(AlertColumn::line).toList();
        return new Nearest(fresh ? 0 : first.distance() == null ? Double.MAX_VALUE : first.distance().percent(), text, String.join("\n", lines), fresh);
    }

    /** Next to the price there is only room for the other one: "unter 41,50". The tooltip says the rest. */
    private String brief(AlertView view) {
        Alert alert = view.alert();
        // The mark of a knock-out alarm lies in the prices of the underlying; next to the warrant's it would mislead.
        boolean own = view.mark() != null && view.follows() != null && view.follows().instrumentId().equals(alert.instrument().id());
        if (!own) return desk.kinds().find(alert.condition().kind()).map(AlertKind::label).orElseGet(alert::text);
        PriceCondition.Side side = alert.condition() instanceof PriceCondition price ? price.side()
                : PriceCondition.towards(view.mark(), view.spot() == null ? null : view.spot().price()).side();
        return side.word() + " " + AlertText.price(view.mark());
    }

    private static String line(AlertView view) {
        String how = view.state() == AlertView.State.FRESH ? "ausgelöst" : !view.waiting().isEmpty() ? view.waiting() : view.distance() == null ? "" : view.distance().text();
        return how.isEmpty() ? view.alert().text() : view.alert().text() + ", " + how;
    }

    @Override public void show(IndexedCell<?> cell, WatchlistEntry entry, Object value) {
        if (!cell.getProperties().containsKey(ENTRY)) prepare(cell);
        cell.getProperties().put(ENTRY, entry);
        Nearest now = value instanceof Nearest one ? one : null;
        cell.setText(now == null ? "" : now.text());
        cell.setGraphic(now != null && now.fresh() ? Icons.of(Icons.BELL, 12) : null);
        cell.setTooltip(new Tooltip(now == null ? "Alarm setzen" : now.tip()));
    }

    /** The cell is used for other rows too, also for empty ones; those have no text at all. */
    private void prepare(IndexedCell<?> cell) {
        cell.setCursor(Cursor.HAND);
        cell.textProperty().addListener((observable, before, text) -> {
            if (text == null) cell.setTooltip(null);
        });
        cell.setOnMouseClicked(event -> {
            if (event.getButton() != MouseButton.PRIMARY || event.getClickCount() != 1 || !event.isStillSincePress() || cell.getText() == null) return;
            if (!(cell.getProperties().get(ENTRY) instanceof WatchlistEntry entry)) return;
            Point2D below = cell.localToScreen(0, cell.getHeight());
            actions.open(cell, below.getX(), below.getY(), InstrumentTransfer.of(entry.instrumentName(), entry.listing(), entry.isin(), entry.wkn()).instrument(),
                    entry.listing(), null);
        });
    }

    @Override public void close() {
        changes.close();
    }
}
