package demo.ui.fx.research.insight;

import com.aresstack.aitrader.application.insight.HypothesisPage;
import com.aresstack.aitrader.application.insight.Insights;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** All hypotheses with what became of them so far, and below them the reports that belong to none. A click shows one. */
final class HypothesisList extends VBox {
    static final double WIDTH = 264;
    /** Room at both sides of a row, and for the scroll bar. */
    private static final double SIDES = 34;

    private sealed interface Row {
    }

    private record Idea(HypothesisPage page) implements Row {
    }

    private record Heading(String title) implements Row {
    }

    private record Single(HypothesisPage.Sheet sheet) implements Row {
    }

    private final Consumer<String> choose;
    private final ListView<Row> list = new ListView<>();
    private LocalDate today;
    private String shown = "";
    private boolean filling;

    /**
     * @param choose takes the id of the hypothesis or of the report that was clicked
     * @param add    a new hypothesis is wanted
     */
    HypothesisList(Consumer<String> choose, Runnable add) {
        this.choose = choose;
        getStyleClass().add("archive");
        setMinWidth(WIDTH);
        setPrefWidth(WIDTH);
        setMaxWidth(WIDTH);
        Button fresh = new Button("Neu", Icons.of(Icons.PLUS, 14));
        fresh.setId("hypothesis-add");
        fresh.setTooltip(tip("Neue Hypothese: eine Vermutung aufstellen, die das Programm an Kursen misst"));
        fresh.setOnAction(event -> add.run());
        HBox top = new HBox(fresh);
        top.setAlignment(Pos.CENTER_LEFT);
        top.getStyleClass().add("hypothesis-list-top");
        list.setId("hypothesis-list");
        list.setAccessibleText("Hypothesen");
        list.setCellFactory(view -> new RowCell());
        list.setPlaceholder(new EmptyState(null, "Noch keine Hypothese"));
        list.getSelectionModel().selectedItemProperty().addListener((observable, before, row) -> {
            if (!filling && row != null) selected(row);
        });
        // What the user thinks of the market.
        Confidential.mark(list);
        VBox.setVgrow(list, Priority.ALWAYS);
        getChildren().addAll(top, list);
    }

    void show(Insights.Overview overview, String chosen, LocalDate day) {
        today = day;
        List<Row> rows = new ArrayList<>();
        overview.pages().forEach(page -> rows.add(new Idea(page)));
        if (!overview.others().isEmpty()) rows.add(new Heading("Weitere Berichte"));
        overview.others().forEach(sheet -> rows.add(new Single(sheet)));
        filling = true;
        try {
            // Rows that are the same stay as they are: the list neither jumps nor flickers.
            if (!list.getItems().equals(rows)) list.getItems().setAll(rows);
        } finally {
            filling = false;
        }
        mark(chosen);
    }

    void mark(String chosen) {
        shown = chosen;
        int index = -1;
        for (int at = 0; at < list.getItems().size(); at++) if (chosen.equals(id(list.getItems().get(at)))) index = at;
        filling = true;
        try {
            if (index < 0) list.getSelectionModel().clearSelection();
            else if (list.getSelectionModel().getSelectedIndex() != index) list.getSelectionModel().clearAndSelect(index);
        } finally {
            filling = false;
        }
    }

    private void selected(Row row) {
        String id = id(row);
        // A heading is nothing to read; what is on the page stays marked.
        if (id == null) Platform.runLater(() -> mark(shown));
        else if (!id.equals(shown)) choose.accept(id);
    }

    private static String id(Row row) {
        return switch (row) {
            case Idea idea -> idea.page().hypothesis().id();
            case Single single -> single.sheet().report().id();
            case Heading heading -> null;
        };
    }

    /** What it expects and how it stands, e.g. "Fallende Kurse · 1 von 2 wie erwartet". */
    static String stand(HypothesisPage page) {
        Hypothesis hypothesis = page.hypothesis();
        String first = hypothesis.state() != Hypothesis.State.OPEN ? hypothesis.state().label()
                : hypothesis.direction() == Hypothesis.Direction.OPEN ? "ohne Richtung" : hypothesis.direction().label();
        return Character.toUpperCase(first.charAt(0)) + first.substring(1) + (page.balance().isEmpty() ? "" : " · " + page.balance());
    }

    static Tooltip tip(String text) {
        Tooltip tip = new Tooltip(text);
        tip.setWrapText(true);
        tip.setMaxWidth(380);
        return tip;
    }

    /** What the user should know before all else: that something speaks against it by their own measure, or that its time is up. Empty when nothing. */
    private static String notice(HypothesisPage page, LocalDate today) {
        if (page.hypothesis().state() != Hypothesis.State.OPEN) return "";
        return page.refuted() ? "Ein Kriterium dagegen ist eingetreten" : page.over(today) ? "Der Zeitraum ist vorbei" : "";
    }

    private final class RowCell extends ListCell<Row> {
        RowCell() {
            setPrefWidth(0);
        }

        @Override protected void updateItem(Row row, boolean empty) {
            super.updateItem(row, empty);
            getStyleClass().removeAll("archive-day", "hypothesis-done");
            setText(null);
            setGraphic(null);
            setTooltip(null);
            if (empty || row == null) return;
            switch (row) {
                case Heading heading -> {
                    getStyleClass().add("archive-day");
                    setText(heading.title());
                }
                case Idea idea -> {
                    HypothesisPage page = idea.page();
                    if (page.hypothesis().state() != Hypothesis.State.OPEN) getStyleClass().add("hypothesis-done");
                    setGraphic(lines(page.hypothesis().title(), stand(page), notice(page, today)));
                    if (!page.hypothesis().statement().isBlank()) setTooltip(tip(page.hypothesis().statement()));
                }
                case Single single -> {
                    HypothesisPage.Sheet sheet = single.sheet();
                    setGraphic(lines(sheet.subject().isEmpty() ? sheet.title() : sheet.subject(), sheet.subject().isEmpty() ? sheet.report().kind().label() : sheet.title(), ""));
                    if (!sheet.report().summary().isBlank()) setTooltip(tip(sheet.report().summary()));
                }
            }
        }

        private static Node lines(String title, String below, String notice) {
            VBox box = new VBox(2, line(title, "hypothesis-name"), line(below, "hypothesis-stand"));
            if (!notice.isEmpty()) {
                Label said = line(notice, "hypothesis-notice");
                said.setGraphic(Icons.of(Icons.ALERT, 13));
                box.getChildren().add(said);
            }
            return box;
        }

        private static Label line(String text, String style) {
            Label label = new Label(text);
            label.getStyleClass().add(style);
            label.setWrapText(true);
            // The height of a row is asked for before its width is known.
            label.setPrefWidth(WIDTH - SIDES);
            label.setMinWidth(0);
            return label;
        }
    }
}
