package demo.ui.fx.watchlist;

import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.StyleSwitch;
import javafx.collections.ListChangeListener;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.SelectionMode;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** The watchlist for the side column: two lines per value, groups that fold. */
final class WatchLines implements WatchView {
    private final ListView<WatchRow> list = new ListView<>();
    private final WatchLayout layout;
    private final WatchActions actions;
    /** The folded groups as they are drawn; a head is only drawn again when it folds or its number changes. */
    private Set<String> folded = Set.of();
    private boolean following;

    WatchLines(WatchLayout layout, WatchActions actions) {
        this.layout = layout;
        this.actions = actions;
        list.setId("watchlist-lines");
        list.getStyleClass().add("watch-lines");
        // The window says over the list why it is empty.
        list.setPlaceholder(new Label());
        list.setCellFactory(ignored -> new Cell());
        list.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        list.getSelectionModel().getSelectedItems().addListener((ListChangeListener<WatchRow>) change -> {
            if (following) return;
            actions.marked();
            List<WatchRow> marked = marked();
            if (list.isFocused() && marked.size() == 1) actions.chosen(marked.getFirst());
        });
        list.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.DELETE) actions.remove();
            if (event.getCode() == KeyCode.ENTER) single().ifPresent(actions::opened);
        });
        AdvisorMay.pick(list, () -> single().ifPresent(actions::chosen));
        InstrumentDrag.source(list, event -> WatchFlow.pressed(event).flatMap(actions::taken));
    }

    @Override public Node node() {
        return list;
    }

    @Override public void show(List<WatchSection> sections) {
        List<WatchRow> rows = new ArrayList<>();
        Set<String> folding = Set.copyOf(layout.now().collapsedGroups());
        for (WatchSection section : sections) {
            WatchRow head = section.head();
            if (head != null) {
                boolean shut = section.folds() && folding.contains(head.group());
                // The same head as before keeps its cell, so nothing blinks when only a price has changed.
                boolean unchanged = shut == folded.contains(head.group());
                rows.add(!unchanged ? head : list.getItems().stream().filter(row -> row.isHead() && row.headline().equals(head.headline())
                        && row.group().equals(head.group())).findFirst().orElse(head));
                if (shut) continue;
            }
            rows.addAll(section.rows());
        }
        folded = folding;
        if (rows.equals(list.getItems())) return;
        List<WatchRow> marked = marked();
        boolean top = atTop(list);
        following = true;
        try {
            list.getSelectionModel().clearSelection();
            list.getItems().setAll(rows);
        } finally {
            following = false;
        }
        if (!marked.isEmpty()) mark(marked, false);
        // More rows than before would otherwise begin somewhere in the first one.
        if (top) toTop();
    }

    /** Whether a list or table shows its first row in full. */
    static boolean atTop(Node flow) {
        return flow.lookupAll(".scroll-bar").stream().filter(ScrollBar.class::isInstance).map(ScrollBar.class::cast)
                .filter(bar -> bar.getOrientation() == Orientation.VERTICAL && bar.isVisible()).allMatch(bar -> bar.getValue() <= bar.getMin());
    }

    @Override public List<WatchRow> marked() {
        return list.getSelectionModel().getSelectedItems().stream().filter(Objects::nonNull).filter(row -> !row.isHead()).toList();
    }

    private Optional<WatchRow> single() {
        List<WatchRow> marked = marked();
        return marked.size() == 1 ? Optional.of(marked.getFirst()) : Optional.empty();
    }

    @Override public void toTop() {
        if (!list.getItems().isEmpty()) list.scrollTo(0);
    }

    @Override public void mark(Collection<WatchRow> rows, boolean intoView) {
        following = true;
        try {
            list.getSelectionModel().clearSelection();
            int first = -1;
            for (WatchRow row : rows) {
                int index = list.getItems().indexOf(row);
                if (index < 0) continue;
                list.getSelectionModel().select(index);
                if (first < 0) first = index;
            }
            if (intoView && first >= 0 && !onScreen(first)) list.scrollTo(Math.max(0, first - 1));
        } finally {
            following = false;
        }
    }

    private boolean onScreen(int index) {
        for (Node node : list.lookupAll(".list-cell")) {
            if (node instanceof ListCell<?> cell && !cell.isEmpty() && cell.getIndex() == index) {
                var place = list.sceneToLocal(cell.localToScene(cell.getBoundsInLocal()));
                return place.getMinY() >= -1 && place.getMaxY() <= list.getHeight() + 1;
            }
        }
        return false;
    }

    @Override public boolean showsLines() {
        return true;
    }

    private final class Cell extends ListCell<WatchRow> {
        private final WatchLine line = new WatchLine(actions);
        private final Label head = new Label();

        private Cell() {
            head.getStyleClass().add("watch-head");
            // As wide as the list, never wider: there is nothing to scroll sideways.
            setPrefWidth(0);
            line.prefWidthProperty().bind(widthProperty());
            // The head of a group is no value: a click folds it and leaves the marked rows alone.
            addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
                if (isEmpty() || getItem() == null || !getItem().isHead()) return;
                event.consume();
                if (event.getButton() == MouseButton.PRIMARY && !WatchSection.isUrgent(getItem())) {
                    actions.folded(getItem(), !layout.now().collapsedGroups().contains(getItem().group()));
                }
            });
            setOnMouseClicked(event -> {
                if (event.getButton() != MouseButton.PRIMARY || isEmpty() || getItem() == null || getItem().isHead()) return;
                if (event.isControlDown() || event.isShiftDown() || event.isShortcutDown()) return;
                if (event.getClickCount() == 2) actions.opened(getItem());
                else if (event.getClickCount() == 1) actions.chosen(getItem());
            });
            setOnContextMenuRequested(event -> {
                if (isEmpty() || getItem() == null) return;
                if (!getItem().isHead() && !isSelected()) list.getSelectionModel().clearAndSelect(getIndex());
                actions.menu(getItem(), this, event.getScreenX(), event.getScreenY());
                event.consume();
            });
            setOnMouseEntered(event -> actions.hovered(isEmpty() ? null : getItem(), this));
            setOnMouseExited(event -> actions.hovered(null, this));
            RowMark.beforeTheCard(this, () -> isEmpty() ? null : getItem(), actions);
        }

        @Override protected void updateItem(WatchRow row, boolean empty) {
            super.updateItem(row, empty);
            setText(null);
            boolean group = !empty && row != null && row.isHead();
            StyleSwitch.set(this, "quote-group", group);
            StyleSwitch.set(this, "urgent-group", group && WatchSection.isUrgent(row));
            if (empty || row == null) {
                line.show(null);
                setGraphic(null);
                return;
            }
            if (row.isHead()) {
                line.show(null);
                head.setText(row.headline());
                head.setGraphic(WatchSection.isUrgent(row) ? null : Icons.of(folded.contains(row.group()) ? "M9 6 L15 12 L9 18" : Icons.CHEVRON_DOWN, 11));
                setGraphic(head);
                return;
            }
            line.show(row);
            setGraphic(line);
            actions.onScreen(row);
        }
    }
}
