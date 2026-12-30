package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.watchlist.Watched;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.explorer.SuppliedColumn;
import javafx.animation.PauseTransition;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One value of the shown list with everything known about it, or the head of a group. Every view draws the same row, so
 * switching between lines, table and tiles neither loses a price nor asks for one again. Lives on the FX thread.
 */
public final class WatchRow {
    /** What one cell of the table shows, and for a moment the direction of the last price. */
    public record Cell(Object raw, int tick) {
    }

    /**
     * The small line as it is drawn, see {@link demo.ui.fx.ui.Sparkline}.
     *
     * @param reference the price it is measured against; null for its own beginning
     */
    public record Course(List<Double> places, List<BigDecimal> prices, BigDecimal reference) {
    }

    /**
     * The star of a row speaks of the list every star of the program speaks of, the user's first one.
     *
     * @param list its name
     * @param on   whether the value stands on it
     */
    record Star(String list, boolean on) {
        String label() {
            return on ? "Aus „" + list + "“ entfernen" : "Zu „" + list + "“ hinzufügen";
        }
    }

    /** The head of the entries without a group, once the list has groups at all. */
    public static final String UNGROUPED = "Ohne Gruppe";
    private static final Duration TICK = Duration.millis(700);
    private static final Set<QuoteColumn> TICKING = Set.of(QuoteColumn.LAST, QuoteColumn.BID, QuoteColumn.ASK);

    private final String group;
    private final int count;
    private final Map<QuoteColumn, SuppliedColumn> supplied;
    private final Map<QuoteColumn, ReadOnlyObjectWrapper<Cell>> cells = new EnumMap<>(QuoteColumn.class);
    private final ReadOnlyObjectWrapper<Watched> value = new ReadOnlyObjectWrapper<>();
    private final ReadOnlyObjectWrapper<Course> course = new ReadOnlyObjectWrapper<>();
    private final ReadOnlyObjectWrapper<Star> star = new ReadOnlyObjectWrapper<>();
    private final ReadOnlyIntegerWrapper tick = new ReadOnlyIntegerWrapper();
    private final PauseTransition calm = new PauseTransition(TICK);

    WatchRow(Watched value, Map<QuoteColumn, SuppliedColumn> supplied) {
        this(null, 0, supplied);
        this.value.set(value);
        calm.setOnFinished(event -> calmDown());
    }

    private WatchRow(String group, int count, Map<QuoteColumn, SuppliedColumn> supplied) {
        this.group = group;
        this.count = count;
        this.supplied = supplied;
    }

    static WatchRow head(String group, int count) {
        return new WatchRow(group, count, Map.of());
    }

    public boolean isHead() {
        return group != null;
    }

    /** The group this row is the head of; empty for the entries without one. */
    public String group() {
        return group;
    }

    /** What stands in the head of a group, e.g. "DAX (2)". */
    public String headline() {
        return (group.isEmpty() ? UNGROUPED : group) + " (" + count + ")";
    }

    public WatchlistEntry entry() {
        return value.get().entry();
    }

    public ListingId listingId() {
        return entry().listing().id();
    }

    public Watched value() {
        return value.get();
    }

    ReadOnlyObjectProperty<Watched> valueProperty() {
        return value.getReadOnlyProperty();
    }

    /** The small line; null while its prices are read. */
    ReadOnlyObjectProperty<Course> courseProperty() {
        return course.getReadOnlyProperty();
    }

    /** Null where a row has no star, because its list is one of the user's own. */
    ReadOnlyObjectProperty<Star> starProperty() {
        return star.getReadOnlyProperty();
    }

    void star(Star next) {
        star.set(next);
    }

    /** 1 or -1 for a moment after the price has risen or fallen, else 0. */
    ReadOnlyIntegerProperty tickProperty() {
        return tick.getReadOnlyProperty();
    }

    /** What the row shows in one column; only columns somebody has asked for are kept up to date. */
    ReadOnlyObjectWrapper<Cell> cell(QuoteColumn column) {
        return cells.computeIfAbsent(column, key -> new ReadOnlyObjectWrapper<>(isHead() ? null : new Cell(raw(key), 0)));
    }

    /** The value a column sorts by. */
    Object raw(QuoteColumn column) {
        if (isHead()) return null;
        SuppliedColumn supplier = supplied.get(column);
        return supplier == null ? column.value(value.get()) : supplier.value(entry());
    }

    /** Something new is known: a price, a date, a hint, or the entry itself was changed. */
    void show(Watched next) {
        // The first real price behind a remembered one is no move of the market.
        boolean first = value.get() == null || value.get().remembered();
        int moved = first ? 0 : direction(value.get(), next);
        value.set(next);
        if (moved != 0) tick.set(moved);
        boolean ticked = moved != 0;
        for (Map.Entry<QuoteColumn, ReadOnlyObjectWrapper<Cell>> each : cells.entrySet()) {
            QuoteColumn column = each.getKey();
            Cell shown = each.getValue().get();
            Object raw = raw(column);
            Object before = shown == null ? null : shown.raw();
            int step = !first && TICKING.contains(column) && before != null && raw != null ? Integer.signum(QuoteColumn.compare(raw, before)) : 0;
            // A hint that arrives right after a price must not put the light of that price out.
            if (step == 0 && shown != null && java.util.Objects.equals(before, raw)) continue;
            ticked |= step != 0;
            each.getValue().set(new Cell(raw, step));
        }
        if (ticked) calm.playFromStart();
    }

    private static int direction(Watched before, Watched next) {
        if (before == null || before.price() == next.price()) return 0;
        BigDecimal old = before.last().orElse(null);
        BigDecimal now = next.last().orElse(null);
        return old == null || now == null ? 0 : now.compareTo(old);
    }

    void draw(Course next) {
        if (!java.util.Objects.equals(course.get(), next)) course.set(next);
    }

    /** Something that comes neither with the price nor from here has changed, e.g. the next alarm. */
    void supplyAnew() {
        for (QuoteColumn column : supplied.keySet()) {
            ReadOnlyObjectWrapper<Cell> shown = cells.get(column);
            Cell next = new Cell(raw(column), 0);
            if (shown != null && !next.equals(shown.get())) shown.set(next);
        }
    }

    private void calmDown() {
        tick.set(0);
        for (ReadOnlyObjectWrapper<Cell> property : cells.values()) {
            Cell cell = property.get();
            if (cell != null && cell.tick() != 0) property.set(new Cell(cell.raw(), 0));
        }
    }

    void retire() {
        calm.stop();
    }

    @Override public String toString() {
        return isHead() ? headline() : entry().instrumentName();
    }
}
