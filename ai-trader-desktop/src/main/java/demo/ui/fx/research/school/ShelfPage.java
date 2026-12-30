package demo.ui.fx.research.school;

import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import javafx.beans.InvalidationListener;
import javafx.beans.Observable;
import javafx.beans.property.StringProperty;
import javafx.beans.value.ChangeListener;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * A page of the school with a list to search in on the left and the entry chosen from it on the right. The entry is
 * a property of the {@link School}, so a link anywhere in the program leads to it; the line above it leads back to
 * the one before.
 */
abstract class ShelfPage extends SplitPane implements AutoCloseable {
    /** So many entries back one can go; more nobody remembers. */
    private static final int MOST_BACK = 30;
    private static final double USUAL_WIDTH = 260, LEAST_WIDTH = 170;

    final School school;
    private final StringProperty entry;
    private final EntryList list;
    private final ScrollPane scroll = new ScrollPane();
    private final Button back = new Button();
    private final Deque<String> before = new ArrayDeque<>();
    private final ChangeListener<String> turning = (observable, from, to) -> turn(from, to);
    /** The entry just shown was found by typing; the ones in between are no pages to go back to. */
    private boolean typing;
    private boolean going;
    private boolean started;

    /**
     * @param name  under which the width of the list is remembered
     * @param empty stands in the list when nothing fits what was typed
     */
    ShelfPage(School school, String name, String prompt, EmptyState empty, StringProperty entry) {
        this.school = school;
        this.entry = entry;
        list = new EntryList(prompt, empty, typed -> started ? rows(typed) : List.of(), this::chosen);
        getStyleClass().add("shelf");
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("page-scroll");
        back.getStyleClass().add("school-back");
        back.setGraphic(Icons.of(Icons.ARROW_LEFT, 13));
        back.setAccessibleText("Zurück");
        back.setOnAction(event -> back());
        back.managedProperty().bind(back.visibleProperty());
        VBox side = new VBox(back, scroll);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        side.setMinWidth(0);
        list.setMinWidth(LEAST_WIDTH);
        getItems().addAll(list, side);
        keepWidth("width." + name);
        entry.addListener(turning);
    }

    /** Called by the page once it can answer {@link #rows} and {@link #page}. */
    final void start() {
        started = true;
        list.refill();
        show();
    }

    /** What the list holds for this text; everything for an empty one. */
    abstract List<EntryList.Row> rows(String typed);

    /** The page of an entry, or null when there is none of this key. */
    abstract Node page(String key);

    /** What the user calls the entry. */
    abstract String name(String key);

    EntryList list() {
        return list;
    }

    @Override public void close() {
        entry.removeListener(turning);
    }

    private void chosen(String key, boolean found) {
        boolean first = found && !typing;
        // The page before the search is one to come back to, the hits of the letters in between are not.
        going = found && !first;
        try {
            typing = found;
            entry.set(key);
        } finally {
            going = false;
        }
    }

    private void turn(String from, String to) {
        if (!going && !from.isEmpty()) {
            before.push(from);
            while (before.size() > MOST_BACK) before.removeLast();
        }
        show();
    }

    private void back() {
        if (before.isEmpty()) return;
        going = true;
        try {
            entry.set(before.pop());
        } finally {
            going = false;
        }
        show();
    }

    private void show() {
        Node page = page(entry.get());
        if (page == null) {
            // Nothing chosen yet: the first entry, so that the window is never half empty.
            String first = list.first();
            if (first != null && !first.equals(entry.get())) {
                entry.set(first);
                return;
            }
            page = new EmptyState(Icons.BOOK, "Hier steht noch nichts.");
        }
        back.setVisible(!before.isEmpty());
        if (!before.isEmpty()) back.setText(name(before.peek()));
        VBox content = new VBox(page);
        content.getStyleClass().add("page-content");
        scroll.setContent(content);
        scroll.setVvalue(0);
        list.choose(entry.get());
    }

    /** The list keeps its width when the window grows, and the user's width after a restart. */
    private void keepWidth(String note) {
        SplitPane.setResizableWithParent(list, false);
        widthProperty().addListener(new InvalidationListener() {
            @Override public void invalidated(Observable observable) {
                // The divider can only be placed once the page has a width.
                if (getWidth() <= 0) return;
                widthProperty().removeListener(this);
                setDividerPositions(Math.min(0.5, width(school.store().noted(note, "")) / getWidth()));
            }
        });
        addEventFilter(MouseEvent.MOUSE_RELEASED, event -> {
            for (Node at = event.getTarget() instanceof Node node ? node : null; at != null && at != this; at = at.getParent()) {
                if (at.getStyleClass().contains("split-pane-divider")) school.store().note(note, Long.toString(Math.round(list.getWidth())));
            }
        });
    }

    private static double width(String text) {
        try {
            return Math.max(LEAST_WIDTH, Double.parseDouble(text));
        } catch (NumberFormatException none) {
            return USUAL_WIDTH;
        }
    }
}
