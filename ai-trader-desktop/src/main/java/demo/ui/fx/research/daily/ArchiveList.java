package demo.ui.fx.research.daily;

import com.aresstack.aitrader.application.daily.ArchiveRows;
import com.aresstack.aitrader.application.daily.ArchiveSearch;
import com.aresstack.aitrader.application.daily.DailyText;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.SearchField;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/** Every report there is, by day, with a search above it. A click on one shows it. */
final class ArchiveList extends VBox {
    /** What the list asks of the window around it. JavaFX thread. */
    interface Host {
        /** Something else is to be looked for. */
        void look(String typed);

        /** @param found the sentence the search has found in it; null without one */
        void open(DailyReport report, DailyReport.Passage found);

        void write(DailyKind kind);
    }

    static final double WIDTH = 236;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMAN);
    private static final double ICON = 15;
    /** So much of a found sentence is read before the word that was looked for, at the most. */
    private static final int BEFORE = 60;

    private final Host host;
    private final SearchField search = new SearchField("Berichte durchsuchen");
    private final ListView<ArchiveRows.Row> list = new ListView<>();
    private final EmptyState empty = new EmptyState(null, "");
    /** Somebody who types is not asked for every letter. */
    private final PauseTransition typing = new PauseTransition(Duration.millis(180));
    private List<String> words = List.of();
    private DailyReport shown;
    private boolean filling;

    ArchiveList(Host host, Runnable settings) {
        this.host = host;
        getStyleClass().add("archive");
        setMinWidth(WIDTH);
        setPrefWidth(WIDTH);
        setMaxWidth(WIDTH);
        search.setId("daily-search");
        search.textField().setAccessibleText("Berichte durchsuchen");
        search.textField().setTooltip(tip("Wörter, ein Tag oder ein Bericht: „Zölle letzte Woche“, „29.12.“, „Abendbericht vom Freitag“"));
        typing.setOnFinished(event -> host.look(search.getText()));
        search.textProperty().addListener((observable, before, typed) -> {
            if (typed == null || typed.isBlank()) {
                typing.stop();
                host.look("");
            } else typing.playFromStart();
        });
        search.textField().addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.DOWN) list.requestFocus();
            else if (event.getCode() == KeyCode.ESCAPE && !search.getText().isEmpty()) search.setText("");
            else return;
            event.consume();
        });
        IconButton gear = AdvisorMay.press(new IconButton(Icons.GEAR, "Uhrzeiten, und ob Berichte von selbst kommen"));
        gear.setId("daily-settings");
        gear.setOnAction(event -> settings.run());
        HBox.setHgrow(search, Priority.ALWAYS);
        HBox top = new HBox(4, search, gear);
        top.setAlignment(Pos.CENTER_LEFT);
        top.getStyleClass().add("archive-top");
        list.setId("daily-list");
        list.setAccessibleText("Berichte");
        list.setCellFactory(view -> new RowCell());
        list.setPlaceholder(empty);
        list.getSelectionModel().selectedIndexProperty().addListener((observable, before, now) -> {
            if (!filling) selected(before.intValue(), now.intValue());
        });
        VBox.setVgrow(list, Priority.ALWAYS);
        getChildren().addAll(top, list);
    }

    String typed() {
        return search.getText();
    }

    /** @param search what the rows were found with */
    void show(List<ArchiveRows.Row> rows, ArchiveSearch search) {
        words = search.query(1).words();
        filling = true;
        try {
            // Rows that are the same stay as they are: the list neither jumps nor flickers.
            if (!list.getItems().equals(rows)) list.getItems().setAll(rows);
        } finally {
            filling = false;
        }
        empty.show(null, search.everything() ? "Noch kein Bericht" : "Nichts gefunden");
        mark(shown);
    }

    /** Marks the report that is being shown; another version of the same day counts as the same one. */
    void mark(DailyReport report) {
        shown = report;
        int index = -1;
        for (int at = 0; report != null && at < list.getItems().size(); at++) {
            if (list.getItems().get(at) instanceof ArchiveRows.Filed filed && filed.report().kind() == report.kind() && filed.report().day().equals(report.day())) index = at;
        }
        filling = true;
        try {
            if (index < 0) list.getSelectionModel().clearSelection();
            else if (list.getSelectionModel().getSelectedIndex() != index) list.getSelectionModel().clearAndSelect(index);
        } finally {
            filling = false;
        }
    }

    private void selected(int before, int now) {
        if (now < 0 || now >= list.getItems().size()) return;
        switch (list.getItems().get(now)) {
            case ArchiveRows.Filed filed -> {
                shown = filed.report();
                host.open(filed.report(), filed.found());
            }
            case ArchiveRows.Ahead ahead when ahead.possible() -> {
                back();
                host.write(ahead.kind());
            }
            // A heading or a report of later is passed over, in the direction the user came from.
            default -> {
                int step = before > now ? -1 : 1, next = now + step;
                while (next >= 0 && next < list.getItems().size() && !(list.getItems().get(next) instanceof ArchiveRows.Filed)) next += step;
                int target = next;
                if (before >= 0 && target >= 0 && target < list.getItems().size()) Platform.runLater(() -> list.getSelectionModel().clearAndSelect(target));
                else back();
            }
        }
    }

    /** The report on the page stays the marked one. */
    private void back() {
        Platform.runLater(() -> mark(shown));
    }

    private static Tooltip tip(String text) {
        Tooltip tip = new Tooltip(text);
        tip.setWrapText(true);
        tip.setMaxWidth(340);
        return tip;
    }

    /** The part of a long sentence in which the first of the words stands. */
    static String around(String sentence, List<String> words) {
        String small = sentence.toLowerCase(Locale.GERMAN);
        int at = words.stream().mapToInt(small::indexOf).filter(found -> found >= 0).min().orElse(0);
        if (at <= BEFORE) return sentence;
        int from = sentence.lastIndexOf(' ', at - BEFORE / 2);
        return from < 0 ? sentence : "…" + sentence.substring(from + 1);
    }

    private final class RowCell extends ListCell<ArchiveRows.Row> {
        RowCell() {
            setPrefWidth(0);
        }

        @Override protected void updateItem(ArchiveRows.Row row, boolean empty) {
            super.updateItem(row, empty);
            getStyleClass().removeAll("archive-day", "archive-later", "archive-wanted");
            setText(null);
            setGraphic(null);
            setTooltip(null);
            setDisable(false);
            if (empty || row == null) return;
            switch (row) {
                case ArchiveRows.Day day -> {
                    getStyleClass().add("archive-day");
                    setText(day.title());
                }
                case ArchiveRows.Filed filed -> {
                    DailyReport report = filed.report();
                    setGraphic(line(report.kind(), TIME.format(report.createdAt().atZone(DailyDesks.ZONE)), filed.found()));
                    if (!report.parts().isEmpty()) setTooltip(tip(DailyText.plain(report.parts().getFirst().sentences().getFirst().text())));
                }
                case ArchiveRows.Ahead ahead -> {
                    getStyleClass().add(ahead.possible() ? "archive-wanted" : "archive-later");
                    setGraphic(line(ahead.kind(), ahead.when(), null));
                    setTooltip(tip(ahead.reason()));
                }
            }
        }

        private Node line(DailyKind kind, String time, DailyReport.Passage found) {
            Label name = new Label(kind.title(), Icons.of(DailyIcons.of(kind), ICON));
            name.setGraphicTextGap(8);
            name.setMinWidth(0);
            name.getStyleClass().add("archive-name");
            Label at = new Label(time);
            at.setMinWidth(Region.USE_PREF_SIZE);
            at.getStyleClass().add("archive-time");
            Region between = new Region();
            HBox.setHgrow(between, Priority.ALWAYS);
            HBox head = new HBox(6, name, between, at);
            head.setAlignment(Pos.CENTER_LEFT);
            if (found == null) return head;
            Label sentence = new Label(around(DailyText.plain(found.sentence()), words));
            sentence.setWrapText(true);
            // The height of a row is asked for before its width is known.
            sentence.setPrefWidth(WIDTH - 38);
            sentence.setMaxHeight(50);
            sentence.getStyleClass().add("archive-found");
            return new VBox(2, head, sentence);
        }
    }
}
