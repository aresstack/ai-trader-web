package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.pullback.PullbackText;
import com.aresstack.aitrader.domain.pullback.SimilarCases;
import javafx.geometry.HPos;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;

/**
 * What followed similar falls after 5, 20 and 60 trading days: how often the price stood higher, by how much on
 * average, and the worst case, always beside what the same stocks usually did in that time.
 */
final class AfterBox extends VBox {
    private final Label few = PullbackUi.wrapped("");
    private final GridPane grid = new GridPane();
    private final Label basis = PullbackUi.wrapped("", "caption");
    private final Label recovery = PullbackUi.wrapped("");
    private SimilarCases shown;
    private String product = "";
    private boolean filled;

    AfterBox() {
        super(4);
        setId("pullback-after");
        grid.getStyleClass().add("after-grid");
        grid.setHgap(14);
        grid.setVgap(3);
        ColumnConstraints names = new ColumnConstraints();
        names.setMinWidth(GridPane.USE_PREF_SIZE);
        grid.getColumnConstraints().add(names);
        for (int i = 0; i < SimilarCases.HORIZONS.size(); i++) {
            ColumnConstraints column = new ColumnConstraints();
            column.setHalignment(HPos.RIGHT);
            column.setHgrow(Priority.ALWAYS);
            grid.getColumnConstraints().add(column);
        }
        recovery.setId("pullback-recovery");
        getChildren().addAll(PullbackUi.title("Danach meist"), few, grid, basis, recovery);
    }

    /** @param product what the user trades, as the subject of a sentence; empty for shares */
    void show(SimilarCases cases, String product) {
        PullbackUi.show(this, cases != null);
        if (cases == null || filled && cases.equals(shown) && product.equals(this.product)) return;
        shown = cases;
        this.product = product;
        filled = true;
        boolean enough = cases.enough();
        few.setText(enough ? "" : "Zu wenige Fälle: " + (cases.count() == 0 ? "Einen ähnlichen Rückgang gab es" : cases.count() == 1 ? "Nur 1 ähnlichen Rückgang gab es" : "Nur " + cases.count() + " ähnliche Rückgänge gab es")
                + (cases.count() == 0 ? " bisher nicht." : ", das sagt noch nichts."));
        PullbackUi.show(few, !enough);
        PullbackUi.show(grid, enough);
        grid.getChildren().clear();
        if (enough) fill(cases);
        basis.setText(enough ? cases.count() + " ähnliche Rückgänge" + (cases.stocks() > 1 ? " bei " + cases.stocks() + " Aktien" : "") + (cases.from() == null ? "" : ", " + PullbackText.month(cases.from()) + " bis " + PullbackText.month(cases.to())) : "");
        PullbackUi.show(basis, enough);
        String compared = cases.basis().isEmpty() ? "" : "Verglichen: " + cases.basis() + ".";
        PullbackUi.tip(basis, compared + "\nGekauft wird zum ersten Kurs nach dem Rückgang.");
        PullbackUi.tip(few, compared);
        recovery.setText(PullbackText.recovery(cases, product));
        PullbackUi.show(recovery, !recovery.getText().isEmpty());
    }

    private void fill(SimilarCases cases) {
        List<SimilarCases.Outcome> outcomes = SimilarCases.HORIZONS.stream().map(sessions -> cases.after(sessions).filter(outcome -> outcome.count() >= SimilarCases.ENOUGH).orElse(null)).toList();
        name(1, "Kurs höher", "In so vielen Fällen stand der Kurs dann höher als beim Kauf");
        name(2, "Im Mittel", "Durchschnitt aller Fälle");
        name(3, "Schlechtester Fall", "So viel hätte der ungünstigste Fall verloren");
        for (int i = 0; i < outcomes.size(); i++) {
            int column = i + 1;
            SimilarCases.Outcome outcome = outcomes.get(i);
            grid.add(PullbackUi.tip(PullbackUi.whole("nach " + SimilarCases.HORIZONS.get(i) + " Tagen", "caption"), "Handelstage; 20 sind etwa ein Monat, 60 etwa drei"), column, 0);
            if (outcome == null) {
                grid.add(PullbackUi.tip(PullbackUi.whole("zu wenige", "caption"), "Zu wenige der Fälle liegen schon so lange zurück."), column, 1);
                continue;
            }
            grid.add(pair(PullbackText.share(outcome.higher()), null, PullbackText.share(outcome.usualHigher())), column, 1);
            grid.add(pair(PullbackText.percent(outcome.mean()), outcome.mean(), PullbackText.percent(outcome.usualMean())), column, 2);
            Label worst = PullbackUi.whole(PullbackText.percent(outcome.worst()), "figure");
            PullbackUi.colour(worst, outcome.worst());
            grid.add(worst, column, 3);
        }
    }

    private void name(int row, String text, String meaning) {
        grid.add(PullbackUi.tip(PullbackUi.whole(text, "muted"), meaning), 0, row);
    }

    private static VBox pair(String value, Double move, String usual) {
        Label figure = PullbackUi.whole(value, "figure", "strong");
        if (move != null) PullbackUi.colour(figure, move);
        VBox pair = new VBox(-1, figure, PullbackUi.tip(PullbackUi.whole("sonst " + usual, "caption"), "Was dieselben Aktien in einem beliebigen Zeitraum dieser Länge taten"));
        pair.setAlignment(Pos.TOP_RIGHT);
        return pair;
    }
}
