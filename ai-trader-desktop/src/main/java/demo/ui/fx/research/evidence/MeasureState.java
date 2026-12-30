package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceStatus;
import com.aresstack.aitrader.application.evidence.EvidenceText;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.Ui;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;

/** What the measurement is doing at the moment, with the button that stops it or lets it go on. Empty while it rests. */
final class MeasureState extends HBox {
    /** A handful of shares with new prices is no progress worth counting; from here on it is. */
    private static final int COUNTED = 20;

    private final Label progress = new Label();
    private final IconButton hold = new IconButton(Icons.PAUSE, "");

    MeasureState(Evidence evidence) {
        super(8);
        setAlignment(Pos.CENTER_LEFT);
        progress.getStyleClass().add("muted");
        progress.setId("evidence-progress");
        hold.setId("evidence-hold");
        hold.setOnAction(event -> {
            if (evidence.status().state() == EvidenceStatus.State.PAUSED) evidence.resume();
            else evidence.pause();
        });
        getChildren().addAll(progress, hold);
        show(evidence.status());
    }

    void show(EvidenceStatus status) {
        boolean stopped = status.state() == EvidenceStatus.State.PAUSED, measuring = status.state() == EvidenceStatus.State.MEASURING;
        boolean renewed = measuring && !status.message().isEmpty();
        progress.setText(stopped ? "angehalten" : !measuring ? "" : status.total() >= COUNTED
                ? EvidenceText.number(status.done()) + " von " + EvidenceText.number(status.total()) + " durchsucht" : renewed ? "wird neu gemessen" : "wird ergänzt");
        progress.setTooltip(status.message().isEmpty() ? null : tip(status.message()));
        hold.setIcon(stopped ? Icons.PLAY : Icons.PAUSE);
        hold.setTooltipText(stopped ? "Messung fortsetzen" : "Messung anhalten. Beim nächsten Start geht sie von selbst weiter.");
        setVisible(stopped || measuring);
        setManaged(stopped || measuring);
    }

    /** A tooltip that wraps; a figure and its unit stay on one line. */
    static Tooltip tip(String text) {
        Tooltip tip = new Tooltip(Ui.unitsKept(text));
        tip.setWrapText(true);
        tip.setMaxWidth(380);
        return tip;
    }
}
