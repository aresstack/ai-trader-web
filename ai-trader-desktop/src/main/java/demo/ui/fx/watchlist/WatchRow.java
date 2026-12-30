package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.watchlist.StarLists;
import com.aresstack.aitrader.application.watchlist.Watched;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.explorer.SuppliedColumn;
import demo.ui.fx.theme.PriceMovement;
import demo.ui.fx.ui.StyleSwitch;
import javafx.animation.PauseTransition;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.css.Styleable;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * One value of the shown list with everything known about it, or the head of a group. Every view draws the same row, so
 * switching between lines, table and tiles neither loses a price nor asks for one again. Lives on the FX thread.
 */
public final class WatchRow {
    /** What one cell of the table shows, and for a moment that its price has just come. */
    public record Cell(Object raw, Light light) {
    }

    /** How a price shows that it has just come: in the colour of its direction, grey when it is the same once more. */
    public enum Light {
        OUT, UP, DOWN, SAME;

        /** Whether a price lights up is the user's choice for the whole program. */
        static Light of(MarketDataSnapshot.Quote before, MarketDataSnapshot.Quote now, PriceMovement.Glow glow) {
            if (before == null || now == null) return OUT;
            int direction = Integer.signum(now.price().compareTo(before.price()));
            boolean made = direction != 0 || !Objects.equals(before.time(), now.time());
            if (!made || !glow.lights(direction)) return OUT;
            return direction > 0 ? UP : direction < 0 ? DOWN : SAME;
        }

        /** Lights a price up in its style, or puts it out. */
        void on(Styleable price) {
            String style = switch (this) {
                case OUT -> null;
                case UP -> "tick-up";
                case DOWN -> "tick-down";
                case SAME -> "tick-same";
            };
            StyleSwitch.choose(price, style, "tick-up", "tick-down", "tick-same");
        }
    }

    /**
     * The small line as it is drawn, see {@link demo.ui.fx.ui.Sparkline}.
     *
     * @param reference the price it is measured against; null for its own beginning
     */
    public record Course(List<Double> places, List<BigDecimal> prices, BigDecimal reference) {
    }

    /**
     * The star of a row speaks of the same lists as every star of the program.
     *
     * @param tip what a click does and where the value stands
     */
    record Star(StarLists.Look look, String tip) {
    }

    /** The head of the entries without a group, once the list has groups at all. */
    public static final String UNGROUPED = "Ohne Gruppe";
    private static final Duration LIT = Duration.seconds(1);
    /** The prices that light up when they come. */
    private static final Map<QuoteColumn, Function<MarketDataSnapshot, Optional<MarketDataSnapshot.Quote>>> PRICES = Map.of(
            QuoteColumn.LAST, MarketDataSnapshot::last, QuoteColumn.BID, MarketDataSnapshot::bid, QuoteColumn.ASK, MarketDataSnapshot::ask);

    private final String group;
    private final int count;
    private final Map<QuoteColumn, SuppliedColumn> supplied;
    private final Map<QuoteColumn, ReadOnlyObjectWrapper<Cell>> cells = new EnumMap<>(QuoteColumn.class);
    private final ReadOnlyObjectWrapper<Watched> value = new ReadOnlyObjectWrapper<>();
    private final ReadOnlyObjectWrapper<Course> course = new ReadOnlyObjectWrapper<>();
    private final ReadOnlyObjectWrapper<Star> star = new ReadOnlyObjectWrapper<>();
    private final ReadOnlyObjectWrapper<Light> light = new ReadOnlyObjectWrapper<>(Light.OUT);
    private final PauseTransition calm = new PauseTransition(LIT);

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

    /** Whether both stand for the same line of the list: the heads are made anew whenever the rows are put in order. */
    boolean same(WatchRow other) {
        return this == other || other != null && isHead() && other.isHead() && group.equals(other.group);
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

    /** How the price shows for a moment that it has just come. */
    ReadOnlyObjectProperty<Light> lightProperty() {
        return light.getReadOnlyProperty();
    }

    /** What the row shows in one column; only columns somebody has asked for are kept up to date. */
    ReadOnlyObjectWrapper<Cell> cell(QuoteColumn column) {
        return cells.computeIfAbsent(column, key -> new ReadOnlyObjectWrapper<>(isHead() ? null : new Cell(raw(key), Light.OUT)));
    }

    /** The value a column sorts by. */
    Object raw(QuoteColumn column) {
        if (isHead()) return null;
        SuppliedColumn supplier = supplied.get(column);
        return supplier == null ? column.value(value.get()) : supplier.value(entry());
    }

    /** Something new is known: a price, a date, a hint, or the entry itself was changed. */
    void show(Watched next) {
        Watched before = value.get();
        value.set(next);
        Light last = light(before, next, QuoteColumn.LAST);
        boolean lit = last != Light.OUT;
        if (lit) light.set(last);
        for (Map.Entry<QuoteColumn, ReadOnlyObjectWrapper<Cell>> each : cells.entrySet()) {
            Cell shown = each.getValue().get();
            Object raw = raw(each.getKey());
            Light now = light(before, next, each.getKey());
            // A hint that arrives right after a price must not put the light of that price out.
            if (now == Light.OUT && shown != null && Objects.equals(shown.raw(), raw)) continue;
            lit |= now != Light.OUT;
            each.getValue().set(new Cell(raw, now));
        }
        if (lit) calm.playFromStart();
    }

    private static Light light(Watched before, Watched next, QuoteColumn column) {
        Function<MarketDataSnapshot, Optional<MarketDataSnapshot.Quote>> price = PRICES.get(column);
        // The first real price behind a remembered one is no move of the market.
        if (price == null || before == null || before.remembered() || before.price() == null || next.price() == null) return Light.OUT;
        return Light.of(price.apply(before.price()).orElse(null), price.apply(next.price()).orElse(null), PriceMovement.get().glow());
    }

    void draw(Course next) {
        if (!Objects.equals(course.get(), next)) course.set(next);
    }

    /** Something that comes neither with the price nor from here has changed, e.g. the next alarm. */
    void supplyAnew() {
        for (QuoteColumn column : supplied.keySet()) {
            ReadOnlyObjectWrapper<Cell> shown = cells.get(column);
            Cell next = new Cell(raw(column), Light.OUT);
            if (shown != null && !next.equals(shown.get())) shown.set(next);
        }
    }

    private void calmDown() {
        light.set(Light.OUT);
        for (ReadOnlyObjectWrapper<Cell> property : cells.values()) {
            Cell cell = property.get();
            if (cell != null && cell.light() != Light.OUT) property.set(new Cell(cell.raw(), Light.OUT));
        }
    }

    void retire() {
        calm.stop();
    }

    @Override public String toString() {
        return isHead() ? headline() : entry().instrumentName();
    }
}
