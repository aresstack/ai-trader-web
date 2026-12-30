package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.pullback.PullbackText;
import com.aresstack.aitrader.domain.pullback.PullbackMark;
import com.aresstack.aitrader.domain.pullback.PullbackReview;
import demo.ui.fx.ui.TableColumns;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.input.MouseButton;

import java.text.Collator;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Function;

/** What became of the falls the user watched or dismissed, each next to what the market did in that time. */
final class ReviewTable {
    /** What one can do with a row. */
    interface Acts {
        void open(PullbackMark mark);

        ContextMenu menu(PullbackMark mark);
    }

    private static final double ROW = 40, REASON = 220;

    private final TableView<PullbackReview> table = new TableView<>();
    private final TableColumns columns;
    private final Acts acts;

    ReviewTable(Acts acts) {
        this.acts = acts;
        table.setId("pullback-reviews");
        table.getStyleClass().add("pullback-table");
        table.setFixedCellSize(ROW);
        table.setRowFactory(ignored -> row());
        TableColumn<PullbackReview, PullbackReview> name = column("Name", Comparator.comparing((PullbackReview review) -> review.mark().name(), Collator.getInstance(Locale.GERMAN)), false,
                (lines, review) -> lines.show(review.mark().name(), review.mark().kind().label() + " am " + PullbackText.date(review.mark().markedDay())), "stock-name", review -> "");
        TableColumn<PullbackReview, PullbackReview> since = column("Seither", Comparator.comparingDouble(PullbackReview::percent).reversed(), true, (lines, review) -> {
            lines.show(PullbackText.percent(review.percent()), "nach " + sessions(review));
            PullbackUi.colour(lines.first, review.percent());
        }, "move", review -> review.due() ? "Gemessen am " + PullbackText.date(review.day()) + ", " + PullbackReview.AFTER + " Handelstage nach dem Markieren"
                : "Kurs vom " + PullbackText.date(review.day()) + ". Beurteilt wird nach " + PullbackReview.AFTER + " Handelstagen.");
        TableColumn<PullbackReview, PullbackReview> market = column("Markt", Comparator.comparingDouble((PullbackReview review) -> review.market() == null ? 0 : review.market()).reversed(), true, (lines, review) -> {
            lines.show(review.market() == null ? "–" : PullbackText.percent(review.market()), "");
            PullbackUi.colour(lines.first, review.market());
        }, "figure", review -> review.market() == null ? "Der Kurs des Marktes aus dieser Zeit ist nicht bekannt" : "Was der ganze Markt in derselben Zeit tat");
        TableColumn<PullbackReview, PullbackReview> then = column("Rückgang", Comparator.comparingDouble(review -> review.mark().percent()), true, (lines, review) -> {
            lines.show(PullbackText.percent(review.mark().percent()), review.mark().span().phrase());
            PullbackUi.colour(lines.first, review.mark().percent());
        }, "figure", review -> "");
        TableColumn<PullbackReview, PullbackReview> reason = column("Grund", Comparator.comparing(review -> review.mark().reason()), false,
                (lines, review) -> lines.show(review.mark().reason(), review.mark().verdict()), "figure", review -> review.mark().reason() + "\n" + review.mark().verdict());
        columns = TableColumns.of(table, "pullback-reviews").always(name, since).fills(reason, REASON).optional(market, then).numbers(since, market, then)
                .explain(since, "Was aus dem Kurs wurde, nachdem du den Rücksetzer markiert hast").explain(reason, "Was das Programm damals als Grund und als Einschätzung gezeigt hat").install();
        PullbackUi.measureAgain(table);
    }

    private TableRow<PullbackReview> row() {
        TableRow<PullbackReview> row = new TableRow<>();
        row.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2 && row.getItem() != null) acts.open(row.getItem().mark());
        });
        row.setOnContextMenuRequested(event -> {
            if (row.getItem() == null) return;
            acts.menu(row.getItem().mark()).show(row, event.getScreenX(), event.getScreenY());
            event.consume();
        });
        return row;
    }

    private TableColumn<PullbackReview, PullbackReview> column(String title, Comparator<PullbackReview> order, boolean right, BiConsumer<TwoLines, PullbackReview> fill, String style,
                                                              Function<PullbackReview, String> tip) {
        TableColumn<PullbackReview, PullbackReview> column = new TableColumn<>(title);
        column.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue()));
        column.setComparator(order);
        column.setCellFactory(ignored -> new TableCell<>() {
            private final TwoLines lines = new TwoLines(right);

            {
                lines.writes(style.equals("move") ? PullbackTable.BOLD : PullbackTable.READ).first.getStyleClass().add(style);
                if (!right && !style.equals("stock-name")) lines.asksAtMost(REASON);
                setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
            }

            @Override protected void updateItem(PullbackReview review, boolean empty) {
                super.updateItem(review, empty);
                boolean filled = !empty && review != null;
                if (filled) fill.accept(lines, review);
                setGraphic(filled ? lines : null);
                PullbackUi.tip(this, filled ? tip.apply(review).strip() : "");
            }

            @Override protected void layoutChildren() {
                super.layoutChildren();
                double left = snappedLeftInset(), top = snappedTopInset();
                if (getGraphic() == lines) lines.resizeRelocate(left, top, Math.max(0, getWidth() - left - snappedRightInset()), Math.max(0, getHeight() - top - snappedBottomInset()));
            }
        });
        table.getColumns().add(column);
        return column;
    }

    private static String sessions(PullbackReview review) {
        int sessions = Math.min(review.sessions(), PullbackReview.AFTER);
        return sessions + (sessions == 1 ? " Tag" : " Tagen");
    }

    TableView<PullbackReview> view() {
        return table;
    }

    TableColumns columns() {
        return columns;
    }

    void show(List<PullbackReview> reviews) {
        PullbackReview selected = table.getSelectionModel().getSelectedItem();
        List<PullbackReview> rows = table.getComparator() == null ? reviews : reviews.stream().sorted(table.getComparator()).toList();
        if (!rows.equals(table.getItems())) table.getItems().setAll(rows);
        if (selected != null) table.getItems().stream().filter(review -> review.mark().equals(selected.mark())).findFirst().ifPresent(table.getSelectionModel()::select);
        columns.refresh();
    }

    /** What the user decided about; having looked at a fall is no decision. */
    static List<PullbackReview> decided(List<PullbackReview> reviews) {
        return reviews.stream().filter(review -> review.mark().kind() != PullbackMark.Kind.SEEN).toList();
    }

    /** "Nach 20 Tagen 6 beobachtet: im Mittel +4,1 % · 9 verworfen: im Mittel −1,2 %"; empty while none is old enough. */
    static String summary(List<PullbackReview> reviews) {
        List<String> parts = new ArrayList<>();
        for (PullbackMark.Kind kind : List.of(PullbackMark.Kind.WATCHED, PullbackMark.Kind.DISMISSED)) {
            List<PullbackReview> due = reviews.stream().filter(review -> review.due() && review.mark().kind() == kind).toList();
            if (due.isEmpty()) continue;
            double mean = due.stream().mapToDouble(PullbackReview::percent).average().orElse(0);
            parts.add(due.size() + " " + kind.label() + ": " + (due.size() > 1 ? "im Mittel " : "") + PullbackText.percent(mean));
        }
        return parts.isEmpty() ? "" : "Nach " + PullbackReview.AFTER + " Tagen " + String.join(" · ", parts);
    }

    /** How many are old enough to judge and came in since the user last looked. */
    static long fresh(List<PullbackReview> reviews, LocalDate reviewed) {
        return decided(reviews).stream().filter(PullbackReview::due).filter(review -> reviewed == null || review.day().isAfter(reviewed)).count();
    }
}
