package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingCard;
import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.briefing.Valuation;
import com.aresstack.aitrader.application.workspace.PanelKind;
import javafx.geometry.VPos;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;

/** Whether the share is dear or cheap, in words: against its own last years and against similar companies. */
final class ValuationCard extends Card {
    private final GridPane grid = new GridPane();
    private List<Valuation.Measure> shown = List.of();

    ValuationCard(PageActions page) {
        super(BriefingCard.VALUATION, page);
        grid.setHgap(12);
        grid.setVgap(9);
        content(grid);
        details(PanelKind.FUNDAMENTAL_CHART, "Kennzahlen über die Jahre");
    }

    @Override BriefingFacts.Part<?>[] parts() {
        return new BriefingFacts.Part<?>[]{BriefingFacts.COMPANY, BriefingFacts.PRICES};
    }

    @Override double usualHeight() {
        return 195;
    }

    @Override Answer fill(StockBriefing briefing) {
        Valuation valuation = briefing.valuation();
        if (valuation.measures().isEmpty()) {
            return Answer.none("Keine Geschäftszahlen bekannt", briefing.facts().fact(BriefingFacts.COMPANY).problem());
        }
        show(valuation.measures());
        return Answer.of(valuation.text(), valuation.measures().stream().map(Valuation.Measure::details).collect(Collectors.joining("\n\n")));
    }

    private void show(List<Valuation.Measure> measures) {
        if (measures.equals(shown)) return;
        shown = List.copyOf(measures);
        boolean past = measures.stream().anyMatch(measure -> measure.usual() != null);
        boolean peers = measures.stream().anyMatch(measure -> measure.peers() != null);
        grid.getChildren().clear();
        grid.getColumnConstraints().setAll(fixed(), growing());
        int row = 0;
        if (past || peers) {
            int column = 1;
            if (past) grid.add(Bits.tip(Bits.text("gegenüber früher", "column-head"), "Verglichen mit dem, was die Aktie in den letzten Jahren üblicherweise kostete"), column++, row);
            if (peers) grid.add(Bits.tip(Bits.text("gegenüber ähnlichen", "column-head"), "Verglichen mit ähnlichen Firmen derselben Branche"), column, row);
            if (past && peers) grid.getColumnConstraints().add(growing());
            row++;
        }
        for (Valuation.Measure measure : measures) {
            Label name = Bits.whole(name(measure.kind()), "row-name");
            Bits.tip(name, measure.kind().figure().explanation());
            GridPane.setValignment(name, VPos.TOP);
            grid.add(name, 0, row);
            int column = 1;
            if (!past && !peers) grid.add(Bits.text(measure.number()), column, row);
            if (past) grid.add(cell(measure, measure.againstPast(), measure.usual()), column++, row);
            if (peers) grid.add(cell(measure, measure.againstPeers(), measure.peers()), column, row);
            row++;
        }
    }

    private static String name(Valuation.Kind kind) {
        return switch (kind) {
            case EARNINGS -> "Gewinn";
            case SALES -> "Umsatz";
            case DIVIDEND -> "Dividende";
        };
    }

    /** The comparison as a word with the distance as a mark below it; without one the number itself. */
    private static VBox cell(Valuation.Measure measure, Valuation.Level level, BigDecimal other) {
        boolean dividend = measure.kind() == Valuation.Kind.DIVIDEND;
        String word = switch (level) {
            case CHEAPER -> dividend ? "höher" : "günstiger";
            case DEARER -> dividend ? "niedriger" : "teurer";
            case USUAL -> dividend ? "etwa gleich hoch" : "etwa gleich";
            case UNKNOWN -> dividend && measure.now().signum() == 0 ? "zahlt keine" : measure.number();
        };
        VBox cell = new VBox(3, Bits.text(word, level == Valuation.Level.UNKNOWN ? "row-name" : "row-word"));
        if (level != Valuation.Level.UNKNOWN && other != null && other.signum() > 0) {
            LevelBar bar = new LevelBar();
            bar.show(measure.now().doubleValue() / other.doubleValue());
            bar.setMaxWidth(120);
            cell.getChildren().add(bar);
        }
        return Bits.tip(cell, measure.details());
    }

    private static ColumnConstraints fixed() {
        return new ColumnConstraints();
    }

    private static ColumnConstraints growing() {
        ColumnConstraints column = new ColumnConstraints();
        column.setHgrow(Priority.ALWAYS);
        column.setPercentWidth(-1);
        column.setMinWidth(60);
        column.setPrefWidth(110);
        column.setFillWidth(true);
        return column;
    }
}
