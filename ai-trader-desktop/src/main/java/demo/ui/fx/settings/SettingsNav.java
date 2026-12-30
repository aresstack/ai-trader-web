package demo.ui.fx.settings;

import demo.ui.fx.toolwindow.Icons;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;

import java.util.List;

/**
 * The main tabs of the settings window: one below the other on the left, as in Office. A click or the arrow
 * keys go through them; exactly one is always chosen. In the setup they are its steps, and the ones that are done
 * show a check mark.
 */
final class SettingsNav extends ListView<SettingsPage> {
    /** Room for the longest title in bold. */
    static final double WIDTH = 244;
    private static final String TAB = "settings-tab-";
    private static final double ROW = 32;
    /** Room above and below the rows, see settings.css. */
    private static final double PADDING = 16;

    private final boolean steps;

    SettingsNav(List<SettingsPage> pages, boolean steps) {
        this.steps = steps;
        getStyleClass().add("settings-nav");
        setId("settings-nav");
        getItems().setAll(pages);
        setFixedCellSize(ROW);
        setCellFactory(list -> new Row());
        setMinSize(WIDTH, 0);
        setPrefSize(WIDTH, pages.size() * ROW + PADDING);
        setMaxWidth(WIDTH);
        if (steps) for (SettingsPage page : pages) page.doneProperty().addListener((observable, before, done) -> refresh());
        // Ctrl and a click would leave no page chosen.
        getSelectionModel().selectedItemProperty().addListener((observable, before, page) -> {
            if (page == null && before != null) Platform.runLater(() -> {
                if (chosen() == null) choose(before);
            });
        });
    }

    SettingsPage chosen() {
        return getSelectionModel().getSelectedItem();
    }

    void choose(SettingsPage page) {
        getSelectionModel().select(page);
        getFocusModel().focus(getSelectionModel().getSelectedIndex());
        // scrollTo moves the row to the top even when it is in sight already.
        if (!inSight(page)) scrollTo(page);
    }

    /** The next page below, or above for -1; after the last comes the first. */
    void step(int direction) {
        int count = getItems().size();
        if (count == 0) return;
        choose(getItems().get(Math.floorMod(getSelectionModel().getSelectedIndex() + direction, count)));
    }

    /** The tab of a page, once it is in sight; the whole column before. */
    Node tab(SettingsPage page) {
        Node tab = lookup("#" + TAB + page.id());
        return tab == null ? this : tab;
    }

    private boolean inSight(SettingsPage page) {
        Bounds list = localToScene(getLayoutBounds());
        for (Node node : lookupAll(".list-cell")) {
            if (!(node instanceof ListCell<?> cell) || cell.getItem() != page) continue;
            Bounds row = cell.localToScene(cell.getLayoutBounds());
            return cell.isVisible() && row.getMinY() >= list.getMinY() && row.getMaxY() <= list.getMaxY();
        }
        return false;
    }

    private final class Row extends ListCell<SettingsPage> {
        Row() {
            // The list takes its width from its widest row; with none it never scrolls sideways.
            setPrefWidth(0);
        }

        @Override protected void updateItem(SettingsPage page, boolean empty) {
            super.updateItem(page, empty);
            boolean none = empty || page == null;
            boolean done = !none && steps && page.doneProperty().get();
            setText(none ? null : page.title());
            setGraphic(none ? null : Icons.of(done ? Icons.CHECK : page.icon(), 16));
            setAccessibleHelp(done ? "eingerichtet" : null);
            setId(none ? null : TAB + page.id());
        }
    }
}
