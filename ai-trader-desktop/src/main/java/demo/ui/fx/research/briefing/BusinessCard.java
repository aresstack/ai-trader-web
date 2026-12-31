package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingCard;
import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.BusinessTrend;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.workspace.PanelKind;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** Whether the business does well: revenue, profit, margin and debt of the last years as small columns. */
final class BusinessCard extends Card {
    private final GridPane grid = new GridPane();
    private final Label lately = Bits.wrapped("", "small");
    private BusinessTrend shown;

    BusinessCard(PageActions page) {
        super(BriefingCard.BUSINESS, page);
        grid.setHgap(12);
        grid.setVgap(9);
        ColumnConstraints name = new ColumnConstraints(), bars = new ColumnConstraints(), value = new ColumnConstraints();
        bars.setHgrow(Priority.ALWAYS);
        bars.setMinWidth(50);
        value.setHgrow(Priority.SOMETIMES);
        grid.getColumnConstraints().setAll(name, bars, value);
        content(grid, lately);
        details(PanelKind.COMPANY, "Unternehmen mit allen Zahlen");
    }

    @Override BriefingFacts.Part<?>[] parts() {
        return new BriefingFacts.Part<?>[]{BriefingFacts.COMPANY};
    }

    @Override double usualHeight() {
        return 245;
    }

    @Override Answer fill(StockBriefing briefing) {
        BusinessTrend trend = briefing.business();
        if (trend.isEmpty()) return Answer.none("Keine Geschäftszahlen bekannt", briefing.facts().fact(BriefingFacts.COMPANY).problem());
        if (!trend.equals(shown)) {
            shown = trend;
            grid.getChildren().clear();
            int line = 0;
            for (BusinessTrend.Row row : trend.rows()) add(row, line++);
            lately.setText(BriefingText.unbroken(trend.lately().text()));
            lately.setTooltip(trend.lately().isEmpty() ? null : Bits.tooltip(trend.lately().numbers()));
            Bits.show(lately, !trend.lately().isEmpty());
        }
        BusinessTrend.Row first = trend.rows().getFirst();
        String from = first.bars().getFirst().time(), to = first.last().time();
        return Answer.of(trend.answer(), (trend.quarters() ? (from.equals(to) ? to : from + " und " + to) + ", einen Jahresbericht gibt es noch nicht."
                : "Geschäftsjahre " + from + " bis " + to + ".") + " Die Zahlen stehen an den Balken.");
    }

    private void add(BusinessTrend.Row row, int line) {
        Label name = Bits.tip(Bits.whole(row.kind().label(), "row-name"), row.kind().explanation());
        YearBars bars = new YearBars();
        bars.show(row);
        VBox value = new VBox(Bits.whole(row.value(), "figure-strong"));
        value.setAlignment(Pos.CENTER_LEFT);
        if (!row.word().isBlank()) value.getChildren().add(Bits.whole(row.word(), "small"));
        Bits.tip(value, row.last().time() + ": " + row.value() + (row.change().isEmpty() ? "" : "\n" + row.change()));
        grid.addRow(line, name, bars, value);
    }
}
