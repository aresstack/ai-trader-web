package demo.ui.fx.research.company;

import javafx.css.PseudoClass;
import javafx.geometry.Orientation;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Rows below each other, of which one at a time shows its details right below itself. A click anywhere on a row opens
 * and closes it. With the keyboard up and down choose a row, Enter and space turn it, right opens it, left and Escape
 * close it. Rows are known by their key: with new values or in another order the open one stays open.
 */
class FoldList<T> extends Region {
    private static final PseudoClass OPEN = PseudoClass.getPseudoClass("open"), CHOSEN = PseudoClass.getPseudoClass("chosen");

    /** How the rows look. */
    interface Look<T> {
        /** What a row is recognised by when new values arrive. */
        Object key(T item);

        /** A line with the values of this row. */
        Region line(T item);

        /** Puts new values into the line of the same row. */
        void fill(Region line, T item);

        /** False for a heading between the rows, or for a row that has nothing more to say. */
        default boolean opens(T item) {
            return true;
        }

        /** Style class of a row that does not open. */
        default String style(T item) {
            return "heading";
        }

        /** What stands below the row from the moment it is opened. */
        Region details(T item);

        /** New values for what stands below the open row; by default it stays as it was opened. */
        default void refill(Region details, T item) {
        }

        /** Shares the width out among the columns, just before the lines are laid out. */
        default void fit(double width, List<Region> lines) {
        }
    }

    private final class Row extends Region {
        private final Object key;
        private final Region line;
        private T item;
        private Region details;

        Row(Object key, T item) {
            this.key = key;
            this.item = item;
            line = look.line(item);
            getStyleClass().add("fold-row");
            getChildren().add(line);
            if (!look.opens(item)) {
                getStyleClass().add(look.style(item));
                return;
            }
            setAccessibleRole(AccessibleRole.TITLED_PANE);
            line.getStyleClass().add("fold-line");
            line.setOnMouseClicked(event -> {
                if (event.getButton() != MouseButton.PRIMARY || !event.isStillSincePress()) return;
                FoldList.this.requestFocus();
                choose(this);
                turn(this);
                event.consume();
            });
        }

        double margins() {
            return snappedLeftInset() + snappedRightInset() + line.snappedLeftInset() + line.snappedRightInset();
        }

        void details(Region next) {
            if (details != null) getChildren().remove(details);
            details = next;
            if (next != null) {
                next.getStyleClass().add("fold-details");
                getChildren().add(next);
            }
            pseudoClassStateChanged(OPEN, next != null);
            requestLayout();
        }

        @Override public Orientation getContentBias() {
            return Orientation.HORIZONTAL;
        }

        @Override protected double computePrefHeight(double width) {
            double inner = width < 0 ? -1 : Math.max(0, width - snappedLeftInset() - snappedRightInset());
            return snappedTopInset() + snapSizeY(line.prefHeight(inner)) + (details == null ? 0 : snapSizeY(details.prefHeight(inner))) + snappedBottomInset();
        }

        @Override protected double computeMinHeight(double width) {
            return computePrefHeight(width);
        }

        @Override protected double computeMinWidth(double height) {
            return 0;
        }

        @Override protected void layoutChildren() {
            double left = snappedLeftInset(), top = snappedTopInset(), wide = getWidth() - left - snappedRightInset();
            double first = snapSizeY(line.prefHeight(wide));
            line.resizeRelocate(left, top, wide, first);
            if (details != null) details.resizeRelocate(left, top + first, wide, Math.max(0, getHeight() - top - first - snappedBottomInset()));
        }
    }

    private final Look<T> look;
    private final Map<Object, Row> known = new HashMap<>();
    private List<Row> rows = List.of();
    private Row open, chosen;
    private Runnable opened = () -> { };

    FoldList(Look<T> look) {
        this.look = look;
        getStyleClass().add("fold-list");
        setFocusTraversable(true);
        // Also from within the details, e.g. while a part of a text is marked there, whose field would keep the key to itself.
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() != KeyCode.ESCAPE || open == null) return;
            close();
            requestFocus();
            event.consume();
        });
        addEventHandler(KeyEvent.KEY_PRESSED, this::key);
    }

    /** Told whenever another row, or none, is open. */
    void onOpened(Runnable run) {
        opened = run;
    }

    void show(List<T> items) {
        List<Row> next = new ArrayList<>(items.size());
        Map<Object, Row> kept = new HashMap<>();
        for (T item : items) {
            Object key = look.key(item);
            if (kept.containsKey(key)) continue;
            Row row = known.get(key);
            if (row == null) {
                row = new Row(key, item);
            } else if (!Objects.equals(row.item, item)) {
                row.item = item;
                look.fill(row.line, item);
                if (row.details != null) look.refill(row.details, item);
            }
            kept.put(key, row);
            next.add(row);
        }
        known.clear();
        known.putAll(kept);
        if (!next.equals(rows)) {
            rows = List.copyOf(next);
            getChildren().setAll(rows);
        }
        if (chosen != null && !kept.containsKey(chosen.key)) choose(null);
        if (open != null && !kept.containsKey(open.key)) {
            open = null;
            opened.run();
        }
        requestLayout();
    }

    List<T> items() {
        return rows.stream().map(row -> row.item).toList();
    }

    Optional<T> open() {
        return Optional.ofNullable(open).map(row -> row.item);
    }

    /** The line on top, to point at what stands in it; empty without rows. */
    Optional<Region> first() {
        return rows.stream().findFirst().map(row -> row.line);
    }

    /** Opens the row with this key and rolls it into view; nothing happens when there is no such row. */
    void open(Object key) {
        Row row = known.get(key);
        if (row == null || !look.opens(row.item)) return;
        choose(row);
        if (open != row) turn(row);
        else reveal(row);
    }

    void close() {
        if (open != null) turn(open);
    }

    /** Rolls the row with this key into view, opened if it opens, and gives its node; empty when there is no such row. */
    Optional<Node> point(Object key) {
        Row row = known.get(key);
        if (row == null) return Optional.empty();
        if (look.opens(row.item)) open(key);
        else reveal(row);
        return Optional.of(row);
    }

    /** Its content has grown, e.g. because a text has arrived: it is rolled into view once more. */
    void grown() {
        if (open != null) reveal(open);
    }

    private void turn(Row row) {
        boolean shut = open == row;
        if (open != null) open.details(null);
        open = shut ? null : row;
        if (!shut) {
            row.details(look.details(row.item));
            reveal(row);
        }
        opened.run();
    }

    private void choose(Row row) {
        if (chosen == row) return;
        if (chosen != null) chosen.pseudoClassStateChanged(CHOSEN, false);
        chosen = row;
        if (row != null) row.pseudoClassStateChanged(CHOSEN, true);
    }

    private void key(KeyEvent event) {
        if (event.isShortcutDown() || event.isAltDown() || event.getTarget() != this) return;
        boolean done = switch (event.getCode()) {
            case UP -> step(-1);
            case DOWN -> step(1);
            case ENTER, SPACE -> with(true, true);
            case RIGHT -> with(true, false);
            case LEFT -> with(false, true);
            default -> false;
        };
        if (done) event.consume();
    }

    /** Opens the chosen row if it is shut, shuts it if it is open. */
    private boolean with(boolean opening, boolean shutting) {
        if (chosen == null || !(open == chosen ? shutting : opening)) return false;
        turn(chosen);
        return true;
    }

    private boolean step(int by) {
        List<Row> choice = rows.stream().filter(row -> look.opens(row.item)).toList();
        if (choice.isEmpty()) return false;
        int at = chosen == null ? (by > 0 ? -1 : choice.size()) : choice.indexOf(chosen);
        int next = Math.max(0, Math.min(choice.size() - 1, at + by));
        choose(choice.get(next));
        reveal(choice.get(next));
        return true;
    }

    /** Rolls as little as needed to see the row whole. */
    private void reveal(Row row) {
        if (row.getParent() == this) TabContent.reveal(row);
    }

    // ── Layout ────────────────────────────────────────────────

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override protected double computePrefHeight(double width) {
        double inner = (width < 0 ? getWidth() : width) - snappedLeftInset() - snappedRightInset(), height = snappedTopInset() + snappedBottomInset();
        for (Row row : rows) height += snapSizeY(row.prefHeight(inner));
        return height;
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected double computePrefWidth(double height) {
        return 300;
    }

    @Override protected void layoutChildren() {
        double x = snappedLeftInset(), y = snappedTopInset(), wide = getWidth() - x - snappedRightInset();
        // The columns share what the margins of a line leave.
        double margins = rows.stream().filter(row -> row.line instanceof Line).findFirst().map(Row::margins).orElse(0.0);
        look.fit(wide - margins, rows.stream().map(row -> row.line).toList());
        for (Row row : rows) {
            double height = snapSizeY(row.prefHeight(wide));
            row.resizeRelocate(x, y, wide, height);
            // The columns may have moved without the line having another size.
            row.line.requestLayout();
            y += height;
        }
    }
}
