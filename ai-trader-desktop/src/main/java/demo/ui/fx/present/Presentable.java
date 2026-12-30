package demo.ui.fx.present;

import javafx.geometry.Bounds;
import javafx.scene.Node;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * What a window shows that is neither a row of a table nor a control: the patterns of a chart, the tiles of a
 * map. Tables, lists and the controls that filter them are found in every window without its help
 * ({@link PanelReader}); a window implements this only for what is painted.
 *
 * <p>All methods are called on the JavaFX thread.</p>
 */
public interface Presentable {
    /**
     * One thing an advisor can name and point at.
     *
     * @param id   stays the same while the window shows the same content
     * @param text what it is, in the user's language, as the advisor may say it
     */
    record Item(String id, String text) {
    }

    /**
     * Where a shown item is.
     *
     * @param node  the node the area belongs to
     * @param area  the area in that node's own coordinates, asked for every frame because the window may be
     *              moved, scrolled or redrawn; null from it means not in view right now
     */
    record Spot(Node node, Supplier<Bounds> area) {
    }

    /**
     * A setting the window offers somewhere a reader of its controls does not find it, e.g. in a menu or behind
     * a chip that opens a popup.
     *
     * @param name    as the user knows it, e.g. "Zeitraum"
     * @param value   the choice in effect
     * @param options what can be chosen, in the words {@code choose} takes
     * @param choose  sets it as the user would; given one of the options
     * @param where   what to point at when the user is shown where to set it, as a target of {@code view_point},
     *                e.g. "Chart-Einstellungen > Intervall"; empty when it has no place of its own
     */
    record Choice(String name, String value, List<String> options, java.util.function.Consumer<String> choose, String where) {
        public Choice(String name, String value, List<String> options, java.util.function.Consumer<String> choose) {
            this(name, value, options, choose, "");
        }
    }

    /** Settings of the window that are not controls on its surface; they come before those in what is read. */
    default List<Choice> choices() {
        return List.of();
    }

    /** In one line what the items are, e.g. "Erkannte Muster"; the heading above them. */
    String heading();

    /** What can be pointed at right now. */
    List<Item> items();

    /**
     * Everything that can be pointed at, also what {@link #items} leaves out because the list would be too
     * long to read, e.g. the hundreds of candlestick patterns of a day. A search and an id look here, so
     * whatever the window shows is found, however long the list.
     */
    default List<Item> all() {
        return items();
    }

    /**
     * Brings an item into view and marks it in the window's own way, e.g. a chart draws the lines of a pattern.
     * Nothing the user chose or saved changes. Empty when there is no such item any more.
     */
    Optional<Spot> show(String id);

    /** Ends what {@link #show} marked. */
    void release();

    /** True while the window is still fetching what it is about to show; a reader waits a moment then. */
    default boolean loading() {
        return false;
    }
}
