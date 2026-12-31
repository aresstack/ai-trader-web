package demo.ui.fx.world;

import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import javafx.animation.AnimationTimer;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.function.Consumer;

/**
 * The events, one line each, the most reported first. New reports change the lines in place: nothing disappears, the
 * chosen event stays chosen and the list stays where it was scrolled to.
 */
final class CaseList extends StackPane {
    private final ListView<CaseRow> view = new ListView<>();
    private final EmptyState empty = new EmptyState(Icons.GLOBE, "");
    private String key = "";
    private boolean quiet, revealing;

    /**
     * @param chosen the user, or an advisor, has chosen another line
     * @param opened its page is wanted: the user has clicked the line or pressed Enter on it, also when it was chosen
     *               before, or an advisor has chosen it
     */
    CaseList(Consumer<CaseRow> chosen, Consumer<CaseRow> opened) {
        view.setId("world-cases");
        view.setAccessibleText("Vorgänge");
        view.getStyleClass().add("world-cases");
        view.setCellFactory(list -> new Cell());
        view.setPlaceholder(empty);
        view.getSelectionModel().selectedItemProperty().addListener((observable, before, row) -> {
            if (quiet || row == null) return;
            // The same event with new reports is no new choice.
            boolean other = !row.key().equals(key);
            key = row.key();
            if (!other) return;
            chosen.accept(row);
            // Whoever moves through the lines with the arrow keys keeps the list; an advisor's choice is meant to be read.
            if (!view.isFocused()) opened.accept(row);
        });
        view.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY) open(opened);
        });
        view.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) open(opened);
        });
        setMinSize(0, 0);
        getStyleClass().add("world-list");
        getChildren().add(view);
    }

    private void open(Consumer<CaseRow> opened) {
        CaseRow row = view.getSelectionModel().getSelectedItem();
        if (row != null) opened.accept(row);
    }

    /** What stands in place of the lines while there are none. */
    EmptyState empty() {
        return empty;
    }

    List<CaseRow> rows() {
        return List.copyOf(view.getItems());
    }

    /** The chosen line, or null. */
    CaseRow selected() {
        return view.getItems().stream().filter(row -> row.key().equals(key)).findFirst().orElse(null);
    }

    void show(List<CaseRow> rows) {
        quiet = true;
        try {
            var items = view.getItems();
            if (sameKeys(items, rows)) {
                for (int index = 0; index < rows.size(); index++) if (!rows.get(index).equals(items.get(index))) items.set(index, rows.get(index));
            } else {
                items.setAll(rows);
            }
            mark();
        } finally {
            quiet = false;
        }
    }

    private static boolean sameKeys(List<CaseRow> one, List<CaseRow> other) {
        if (one.size() != other.size()) return false;
        for (int index = 0; index < one.size(); index++) if (!one.get(index).key().equals(other.get(index).key())) return false;
        return true;
    }

    /** Chooses a line without telling anybody; an unknown key leaves none chosen. */
    void select(String wanted) {
        key = wanted == null ? "" : wanted;
        quiet = true;
        try {
            mark();
        } finally {
            quiet = false;
        }
    }

    private void mark() {
        for (int index = 0; index < view.getItems().size(); index++) {
            if (!view.getItems().get(index).key().equals(key)) continue;
            if (view.getSelectionModel().getSelectedIndex() != index) view.getSelectionModel().clearAndSelect(index);
            return;
        }
        view.getSelectionModel().clearSelection();
    }

    /** Brings the chosen line into sight, and the one above it as well, so that it is seen where it stands. A list that shows it stays as it is. */
    void reveal() {
        bring(1);
        if (revealing) return;
        revealing = true;
        // How high a line is shows only once it has been laid out at the list's width; until then the list guesses where it is.
        afterLayout(() -> {
            bring(1);
            afterLayout(() -> {
                revealing = false;
                bring(0);
            });
        });
    }

    private static void afterLayout(Runnable run) {
        new AnimationTimer() {
            private int frames;

            @Override public void handle(long now) {
                if (++frames < 3) return;
                stop();
                run.run();
            }
        }.start();
    }

    private void bring(int above) {
        for (int index = 0; index < view.getItems().size(); index++) {
            if (view.getItems().get(index).key().equals(key) && !whole(index)) view.scrollTo(Math.max(0, index - above));
        }
    }

    /** Whether a line can be seen from top to bottom. */
    private boolean whole(int index) {
        for (Node node : view.lookupAll(".list-cell")) {
            if (!(node instanceof ListCell<?> cell) || cell.isEmpty() || cell.getIndex() != index || !cell.isVisible()) continue;
            Bounds place = view.sceneToLocal(cell.localToScene(cell.getLayoutBounds()));
            return place.getMinY() > -1 && place.getMaxY() < view.getHeight() + 1;
        }
        return false;
    }

    /** For tests: whether the chosen line can be seen whole. */
    boolean revealed() {
        CaseRow row = selected();
        return row != null && whole(view.getItems().indexOf(row));
    }

    private static final class Cell extends WrappingCell<CaseRow> {
        private final Label title = new Label();
        private final Label direction = new Label();
        private final Label state = new Label();
        private final Label chip = new Label();
        private final Tooltip tip = new Tooltip();

        Cell() {
            super(new VBox(2));
            title.getStyleClass().add("case-title");
            title.setWrapText(true);
            direction.getStyleClass().add("case-line");
            direction.setWrapText(true);
            state.getStyleClass().add("case-line");
            chip.getStyleClass().add("case-chip");
            chip.setTooltip(tip);
            FlowPane foot = new FlowPane(8, 3, state, chip);
            foot.setMinHeight(USE_PREF_SIZE);
            content().getChildren().addAll(title, direction, foot);
        }

        @Override void fill(CaseRow row) {
            title.setText(row.title());
            List<String> lines = row.lines();
            direction.setText(lines.size() > 1 ? lines.get(0) : "");
            shown(direction, lines.size() > 1);
            state.setText(lines.get(lines.size() - 1));
            boolean fresh = row instanceof CaseRow.Event event && event.fresh();
            if (fresh != state.getStyleClass().contains("fresh")) {
                if (fresh) state.getStyleClass().add("fresh");
                else state.getStyleClass().remove("fresh");
            }
            chip.setText(row.chip());
            tip.setText(row.chipTip());
            shown(chip, !row.chip().isEmpty());
            boolean apart = !(row instanceof CaseRow.Event);
            if (apart != getStyleClass().contains("apart")) {
                if (apart) getStyleClass().add("apart");
                else getStyleClass().remove("apart");
            }
        }

        private static void shown(Label label, boolean wanted) {
            label.setVisible(wanted);
            label.setManaged(wanted);
        }
    }
}
