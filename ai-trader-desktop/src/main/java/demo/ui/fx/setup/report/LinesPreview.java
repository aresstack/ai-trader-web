package demo.ui.fx.setup.report;

import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableBooleanValue;
import javafx.beans.value.ObservableValue;
import javafx.collections.ObservableList;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SelectionMode;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.stream.Collectors;

/**
 * A text as it goes into the file, line by line. What stands for something personal is marked in colour; lines that are to
 * stay out altogether are selected and taken away with the delete key.
 */
final class LinesPreview extends StackPane {
    private static final double ROW = 18;
    private static final KeyCombination COPY = KeyCombination.valueOf("Shortcut+C");

    /** A line without what is personal, once with the names of securities and once without. */
    record Line(String open, String veiled) {
        static Line of(String said, PersonalData data) {
            return new Line(data.clean(said, false), data.clean(said, true));
        }

        String text(boolean withoutSecurities) {
            return withoutSecurities ? veiled : open;
        }
    }

    private final ListView<Line> list;
    private final ObservableBooleanValue withoutSecurities;

    /** @param lines what goes into the file; changed here when the user takes lines away */
    LinesPreview(ObservableList<Line> lines, ObservableBooleanValue withoutSecurities) {
        this.withoutSecurities = withoutSecurities;
        list = new ListView<>(lines);
        list.getStyleClass().add("report-lines");
        list.setFixedCellSize(ROW);
        list.setCellFactory(view -> new Row());
        list.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        MenuItem copy = new MenuItem("Kopieren"), remove = new MenuItem("Weglassen");
        copy.setOnAction(event -> copy());
        remove.setOnAction(event -> remove());
        ContextMenu menu = new ContextMenu(copy, remove);
        menu.setOnShowing(event -> menu.getItems().forEach(item -> item.setDisable(list.getSelectionModel().isEmpty())));
        list.setContextMenu(menu);
        list.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.DELETE) remove();
            else if (COPY.match(event)) copy();
            else return;
            event.consume();
        });
        withoutSecurities.addListener((observable, before, now) -> list.refresh());
        getChildren().add(list);
    }

    /** Opens at the last line: what happened last stands there. */
    void toEnd() {
        // Before it has a size the list does not know how many lines there are to be seen.
        list.heightProperty().addListener(new ChangeListener<>() {
            @Override public void changed(ObservableValue<? extends Number> height, Number before, Number now) {
                if (now.doubleValue() < ROW) return;
                height.removeListener(this);
                Platform.runLater(() -> list.scrollTo(list.getItems().size() - 1));
            }
        });
    }

    private void remove() {
        List<Line> chosen = List.copyOf(list.getSelectionModel().getSelectedItems());
        if (chosen.isEmpty()) return;
        List<Integer> places = list.getSelectionModel().getSelectedIndices().stream().sorted().toList();
        list.getSelectionModel().clearSelection();
        List<Line> rest = new ArrayList<>(list.getItems());
        for (int i = places.size() - 1; i >= 0; i--) rest.remove((int) places.get(i));
        list.getItems().setAll(rest);
    }

    private void copy() {
        ClipboardContent content = new ClipboardContent();
        content.putString(list.getSelectionModel().getSelectedItems().stream().map(line -> line.text(withoutSecurities.get()))
                .collect(Collectors.joining(System.lineSeparator())));
        Clipboard.getSystemClipboard().setContent(content);
    }

    private final class Row extends ListCell<Line> {
        private final TextFlow words = new TextFlow();

        private Row() {
            setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        }

        @Override protected void updateItem(Line line, boolean empty) {
            super.updateItem(line, empty);
            if (empty || line == null) {
                setGraphic(null);
                return;
            }
            words.getChildren().setAll(pieces(line.text(withoutSecurities.get())));
            setGraphic(words);
        }
    }

    private static List<Text> pieces(String line) {
        List<Text> pieces = new ArrayList<>();
        Matcher standIn = PersonalData.STAND_IN.matcher(line);
        int from = 0;
        while (standIn.find()) {
            if (standIn.start() > from) pieces.add(new Text(line.substring(from, standIn.start())));
            Text marked = new Text(standIn.group());
            marked.getStyleClass().add("stand-in");
            pieces.add(marked);
            from = standIn.end();
        }
        if (from < line.length()) pieces.add(new Text(line.substring(from)));
        return pieces;
    }
}
