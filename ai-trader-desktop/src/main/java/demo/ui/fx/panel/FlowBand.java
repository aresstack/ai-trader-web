package demo.ui.fx.panel;

import com.aresstack.aitrader.application.timesales.TradeFlow;
import com.aresstack.aitrader.application.timesales.TradeText;
import com.aresstack.aitrader.domain.TimeAndSalesWindow;
import demo.ui.fx.ui.TrimRow;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.time.ZoneId;

/** What the last minutes come to: how many pieces for how much, whether that is unusual, and below it who was in a hurry. */
final class FlowBand extends VBox {
    private final Label span = new Label(), pieces = new Label(), worth = new Label(), pace = new Label();
    private final Tooltip told = new Tooltip();
    private final BalanceBar balance = new BalanceBar("Käufer", "Verkäufer");

    FlowBand() {
        getStyleClass().add("flow-band");
        span.getStyleClass().add("caption");
        pieces.setId("flow-pieces");
        pieces.getStyleClass().add("flow-pieces");
        worth.getStyleClass().add("flow-worth");
        pace.setId("flow-pace");
        pace.getStyleClass().add("flow-pace");
        span.setId("flow-span");
        worth.setId("flow-worth");
        told.setWrapText(true);
        told.setMaxWidth(360);
        for (Label label : new Label[] {span, pieces, worth, pace}) {
            label.setMinWidth(USE_PREF_SIZE);
            label.setTooltip(told);
        }
        // The last one leaves first where it gets narrow.
        TrimRow row = new TrimRow(7);
        row.setAlignment(Pos.BASELINE_LEFT);
        row.getStyleClass().add("flow-row");
        row.getChildren().addAll(span, pieces, worth, pace);
        getChildren().addAll(row, balance);
    }

    void show(TradeFlow flow, TimeAndSalesWindow window, String currency, Instant now, ZoneId zone) {
        span.setText(TradeText.span(flow, window, now, zone));
        pieces.setText(TradeText.pieces(flow.pieces()));
        worth.setText(TradeText.worth(flow.value(), currency));
        String more = TradeText.pace(flow).orElse("");
        if (!more.equals(pace.getText())) pace.setText(more);
        told.setText(TradeText.told(flow, window, currency, now, zone));
        if (flow.buyers().isEmpty()) balance.clear();
        else balance.show(flow.buyers().getAsDouble(), "Wer es eilig hatte: Käufer zahlen den Briefkurs, Verkäufer nehmen den Geldkurs. "
                + "Geschätzt aus den Kursen der einzelnen Umsätze.");
    }
}
