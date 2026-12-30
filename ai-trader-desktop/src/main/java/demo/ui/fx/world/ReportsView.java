package demo.ui.fx.world;

import com.aresstack.aitrader.domain.world.CaseReport;
import demo.ui.fx.research.news.MarketIntelUi;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import javafx.scene.Cursor;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** The reports about an event by day, the newest first, so its course can be read; a click opens one at its publisher. */
final class ReportsView extends StackPane {
    /** One line: the heading of a day, or a report. */
    sealed interface Line {
        record Day(String text, int count) implements Line {
            @Override public String toString() {
                return text + " · " + CaseText.reports(count);
            }
        }

        record Item(CaseReport report, String time) implements Line {
            @Override public String toString() {
                return (time.isEmpty() ? "" : time + " · ") + report.headline() + (report.origin().isEmpty() ? "" : " (" + report.origin() + ")");
            }
        }
    }

    private final ListView<Line> view = new ListView<>();
    private String subject = "";

    ReportsView() {
        view.setId("world-reports");
        view.setAccessibleText("Meldungen zum Vorgang");
        view.getStyleClass().add("world-reports");
        view.setCellFactory(list -> new Cell());
        view.setPlaceholder(new EmptyState(Icons.NEWS, "Keine Meldungen."));
        view.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 1) open();
        });
        view.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) open();
        });
        setMinSize(0, 0);
        getChildren().add(view);
    }

    private void open() {
        if (view.getSelectionModel().getSelectedItem() instanceof Line.Item item) MarketIntelUi.browse(item.report().url());
    }

    static List<Line> lines(List<CaseReport> reports, Instant now, ZoneId zone) {
        LocalDate today = now.atZone(zone).toLocalDate();
        List<Line> lines = new ArrayList<>();
        LocalDate shown = null;
        for (int index = 0; index < reports.size(); index++) {
            CaseReport report = reports.get(index);
            LocalDate day = report.time() == null ? null : report.time().atZone(zone).toLocalDate();
            if (index == 0 || !Objects.equals(day, shown)) {
                shown = day;
                int count = (int) reports.stream().filter(other -> Objects.equals(day,
                        other.time() == null ? null : other.time().atZone(zone).toLocalDate())).count();
                lines.add(new Line.Day(day == null ? "Ohne Datum" : CaseText.heading(day, today), count));
            }
            lines.add(new Line.Item(report, CaseText.time(report.time(), zone)));
        }
        return lines;
    }

    /** @param about what the reports are about; another subject starts at the top again */
    void show(String about, List<CaseReport> reports, Instant now, ZoneId zone) {
        List<Line> lines = lines(reports, now, zone);
        boolean other = !about.equals(subject);
        subject = about;
        if (!lines.equals(view.getItems())) view.getItems().setAll(lines);
        if (other && !lines.isEmpty()) {
            view.getSelectionModel().clearSelection();
            view.scrollTo(0);
        }
    }

    List<Line> shown() {
        return List.copyOf(view.getItems());
    }

    private static final class Cell extends WrappingCell<Line> {
        private final Label day = new Label();
        private final Label time = new Label();
        private final Label headline = new Label();
        private final Label origin = new Label();
        private final VBox texts = new VBox(1, headline, origin);
        private final HBox report = new HBox(8, time, texts);
        private final Tooltip tip = new Tooltip();

        Cell() {
            super(new VBox());
            day.getStyleClass().add("report-day");
            time.getStyleClass().add("case-line");
            time.setMinWidth(USE_PREF_SIZE);
            headline.setWrapText(true);
            headline.getStyleClass().add("report-headline");
            origin.getStyleClass().add("report-origin");
            HBox.setHgrow(texts, Priority.ALWAYS);
            tip.setWrapText(true);
            tip.setMaxWidth(420);
            content().getChildren().addAll(day, report);
        }

        @Override void fill(Line line) {
            boolean heading = line instanceof Line.Day;
            day.setVisible(heading);
            day.setManaged(heading);
            report.setVisible(!heading);
            report.setManaged(!heading);
            if (line instanceof Line.Day value) {
                day.setText(value.toString());
                setTooltip(null);
                setCursor(Cursor.DEFAULT);
            } else if (line instanceof Line.Item item) {
                time.setText(item.time());
                headline.setText(item.report().headline());
                boolean several = item.report().carriers() > 1 && !item.report().source().isEmpty();
                origin.setText(item.report().origin() + (several ? " · auch bei " + item.report().carriedBy() : ""));
                boolean link = !item.report().url().isEmpty();
                tip.setText(link ? "Beim Herausgeber lesen: " + item.report().url() : "Diese Quelle nennt keine Adresse, unter der die Meldung steht.");
                setTooltip(tip);
                setCursor(link ? Cursor.HAND : Cursor.DEFAULT);
            }
        }
    }
}
