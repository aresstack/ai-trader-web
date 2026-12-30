package demo.ui.fx.research.school;

import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.SearchField;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.function.Function;

/** A search field above a list in sections. Typing narrows the list and shows the best hit at once. */
final class EntryList extends VBox {
    sealed interface Row permits Section, Entry {
    }

    /** A line that names the entries below it and cannot be chosen. */
    record Section(String title) implements Row {
    }

    record Entry(String key, String title, String icon) implements Row {
    }

    interface Chosen {
        /** @param found the first hit of what is being typed, not a choice of the user's own */
        void entry(String key, boolean found);
    }

    private final SearchField search;
    private final Lines list = new Lines();
    private final Function<String, List<Row>> rows;
    private final Chosen chosen;
    private String current = "";
    private boolean showing;

    /**
     * @param rows   what the list holds for the typed text; everything for an empty one
     * @param chosen called with the key of an entry the user chose or found
     */
    EntryList(String prompt, Node empty, Function<String, List<Row>> rows, Chosen chosen) {
        this.rows = rows;
        this.chosen = chosen;
        getStyleClass().add("entries");
        search = new SearchField(prompt);
        search.setId("school-search");
        list.setAccessibleText("Einträge");
        list.setPlaceholder(empty);
        list.setCellFactory(view -> new RowCell());
        VBox.setVgrow(list, Priority.ALWAYS);
        VBox.setMargin(search, new Insets(0, 8, 0, 8));
        getChildren().addAll(search, list);
        search.textProperty().addListener((observable, before, typed) -> fill(typed));
        search.textField().addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.DOWN) list.requestFocus();
            else if (event.getCode() == KeyCode.ESCAPE && !search.getText().isEmpty()) search.setText("");
            else return;
            event.consume();
        });
        list.getSelectionModel().selectedIndexProperty().addListener((observable, before, now) -> selected(before.intValue(), now.intValue()));
        fill("");
    }

    SearchField search() {
        return search;
    }

    ListView<Row> list() {
        return list;
    }

    /** Selects an entry and brings it into view; what was typed goes when it hides the entry. */
    void choose(String key) {
        current = key == null ? "" : key;
        if (index(current) < 0 && !search.getText().isEmpty()) search.setText("");
        select();
    }

    /** Asks for the rows again; the entry chosen stays. */
    void refill() {
        fill("");
    }

    /** The key of the first entry, or null for an empty list. */
    String first() {
        for (Row row : list.getItems()) if (row instanceof Entry entry) return entry.key();
        return null;
    }

    private void fill(String typed) {
        showing = true;
        try {
            list.getSelectionModel().clearSelection();
            list.getItems().setAll(rows.apply(typed == null ? "" : typed.strip()));
        } finally {
            showing = false;
        }
        if (typed != null && !typed.isBlank()) {
            // The best hit is what was looked for, most of the time.
            for (Row row : list.getItems()) {
                if (!(row instanceof Entry entry)) continue;
                current = entry.key();
                chosen.entry(current, true);
                break;
            }
        }
        select();
    }

    private void select() {
        int index = index(current);
        showing = true;
        try {
            if (index < 0) list.getSelectionModel().clearSelection();
            else {
                list.getSelectionModel().select(index);
                list.reveal(index);
            }
        } finally {
            showing = false;
        }
    }

    private int index(String key) {
        for (int index = 0; index < list.getItems().size(); index++) {
            if (list.getItems().get(index) instanceof Entry entry && entry.key().equals(key)) return index;
        }
        return -1;
    }

    private void selected(int before, int now) {
        if (showing || now < 0 || now >= list.getItems().size()) return;
        if (list.getItems().get(now) instanceof Entry entry) {
            current = entry.key();
            chosen.entry(current, false);
            return;
        }
        // Moving with the arrow keys steps over the headings.
        int next = now >= before ? now + 1 : now - 1;
        Platform.runLater(() -> {
            if (next >= 0 && next < list.getItems().size()) list.getSelectionModel().select(next);
            else select();
        });
    }

    private static final class Lines extends ListView<Row> {
        /** Goes to the place in the list where this row can be seen, with some of those above it. */
        private int wanted = -1;

        void reveal(int index) {
            scrollTo(Math.max(0, index - 3));
            wanted = index;
            requestLayout();
        }

        /** The lines differ in height. How far down one of them lies is only known once the list has been laid out. */
        @Override protected void layoutChildren() {
            super.layoutChildren();
            if (wanted < 0) return;
            int index = wanted;
            wanted = -1;
            Platform.runLater(() -> {
                if (!inSight(index)) scrollTo(Math.max(0, index - 3));
            });
        }

        private boolean inSight(int index) {
            for (Node child : getChildrenUnmodifiable()) {
                if (child instanceof VirtualFlow<?> flow && flow.getFirstVisibleCell() != null && flow.getLastVisibleCell() != null) {
                    return index > flow.getFirstVisibleCell().getIndex() && index < flow.getLastVisibleCell().getIndex();
                }
            }
            return false;
        }
    }

    private static final class RowCell extends ListCell<Row> {
        RowCell() {
            // A long question takes a second line instead of being cut.
            setWrapText(true);
            setPrefWidth(0);
        }

        @Override protected void updateItem(Row row, boolean empty) {
            super.updateItem(row, empty);
            getStyleClass().removeAll("section");
            setGraphic(null);
            setText(null);
            setMouseTransparent(false);
            if (empty || row == null) return;
            switch (row) {
                case Section section -> {
                    getStyleClass().add("section");
                    setMouseTransparent(true);
                    setText(section.title());
                }
                case Entry entry -> {
                    setText(entry.title());
                    if (entry.icon() != null) setGraphic(Icons.of(entry.icon(), 13));
                }
            }
        }
    }
}
