package demo.ui.fx.research.journal;

import com.aresstack.aitrader.domain.journal.JournalFigures;
import com.aresstack.aitrader.domain.journal.JournalReview;
import com.aresstack.aitrader.domain.journal.JournalText;
import demo.ui.fx.ui.TableColumns;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;

import java.util.List;
import java.util.function.Function;

/** What the trades have in common and how they did, a line for each group. */
final class GroupTable extends TableView<JournalReview.Group> {
    private final TableColumn<JournalReview.Group, String> name = new TableColumn<>("Grund");

    GroupTable() {
        setId("journal-groups");
        name.setId("group");
        name.setPrefWidth(170);
        name.setCellValueFactory(cell -> new SimpleObjectProperty<>(cell.getValue().name()));
        TableColumn<JournalReview.Group, Double> count = column("Geschäfte", "count", figures -> (double) figures.count(), value -> String.valueOf(value.intValue()), false);
        TableColumn<JournalReview.Group, Double> total = column("Ergebnis", "total", JournalFigures::total, JournalText::signed, true);
        TableColumn<JournalReview.Group, Double> hits = column("Mit Gewinn", "hits", JournalFigures::hitRate, value -> Math.round(value) + " %", false);
        TableColumn<JournalReview.Group, Double> mean = column("Je Geschäft", "mean", JournalFigures::mean, JournalText::signed, true);
        TableColumn<JournalReview.Group, Double> gain = column("Mittlerer Gewinn", "gain", figures -> figures.gains() == 0 ? null : figures.meanGain(), JournalText::euros, false);
        TableColumn<JournalReview.Group, Double> loss = column("Mittlerer Verlust", "loss", figures -> figures.losses() == 0 ? null : figures.meanLoss(), JournalText::euros, false);
        TableColumn<JournalReview.Group, Double> risk = column("Je Risiko", "risk", JournalFigures::perRisk, JournalText::decimal, true);
        getColumns().addAll(List.of(name, count, total, hits, mean, gain, loss, risk));
        TableColumns.of(this, "journal-groups").always(name, total).scrolls().fills(name).optional(count, hits, mean, gain, loss, risk)
                .numbers(count, total, hits, mean, gain, loss, risk)
                .explain(count, "So viele abgeschlossene Geschäfte gehören dazu. Bei weniger als " + JournalFigures.FEW + " ist die Zeile blass: Das kann reiner Zufall sein.")
                .explain(risk, "Ergebnis im Verhältnis zu dem, was der geplante Stopp gekostet hätte.").install();
    }

    void show(JournalReview.Aspect aspect, List<JournalReview.Group> groups) {
        name.setText(aspect.label());
        getItems().setAll(groups);
        sort();
    }

    private static TableColumn<JournalReview.Group, Double> column(String title, String id, Function<JournalFigures, Double> value, Function<Double, String> words, boolean coloured) {
        TableColumn<JournalReview.Group, Double> column = new TableColumn<>(title);
        column.setId(id);
        column.setPrefWidth(92);
        column.setCellValueFactory(cell -> new SimpleObjectProperty<>(value.apply(cell.getValue().figures())));
        column.setCellFactory(cells -> new TableCell<>() {
            @Override protected void updateItem(Double item, boolean empty) {
                super.updateItem(item, empty);
                JournalReview.Group group = empty || getTableRow() == null ? null : getTableRow().getItem();
                setText(empty ? null : item == null ? "–" : words.apply(item));
                if (coloured) JournalUi.colour(this, empty ? null : item);
                setOpacity(group != null && group.figures().count() < JournalFigures.FEW ? 0.6 : 1);
            }
        });
        return column;
    }
}
