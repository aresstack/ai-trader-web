package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.application.IndexAutoUpdate.Phase;
import com.aresstack.aitrader.application.IndexAutoUpdate.Status;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.VBox;

/** Stands in the window until the very first list of indexes has arrived; it comes by itself. */
final class FirstLoad extends VBox {
    private final Label text = new Label();
    private final ProgressBar bar = new ProgressBar();
    private final Button again = new Button("Erneut versuchen");

    FirstLoad(Runnable retry) {
        super(8);
        getStyleClass().add("market-first-load");
        setAlignment(Pos.CENTER);
        setPadding(new Insets(16));
        text.setId("market-first-load-text");
        text.setWrapText(true);
        text.setMaxWidth(320);
        text.setAlignment(Pos.CENTER);
        bar.setPrefWidth(220);
        again.setId("market-retry");
        again.setOnAction(event -> retry.run());
        getChildren().addAll(text, bar, again);
    }

    /** @param status null where nobody can bring the list */
    void show(Status status) {
        boolean loading = status != null && status.phase() == Phase.LOADING, failed = status != null && status.phase() == Phase.FAILED;
        text.setText(status == null ? "Die Datenerhebung für Indizes ist nicht verfügbar."
                : failed ? status.message()
                : !loading ? "Noch keine Indexdaten. Sie werden automatisch geladen."
                : status.message() + (status.total() > 0 ? "\nSchritt " + status.step() + " von " + status.total() : "")
                        + "\nDas dauert beim ersten Mal einige Minuten; danach sind die Daten sofort da.");
        bar.setVisible(loading);
        bar.setManaged(loading);
        if (loading) bar.setProgress(status.progress() < 0 ? ProgressBar.INDETERMINATE_PROGRESS : status.progress());
        again.setVisible(failed);
        again.setManaged(failed);
    }
}
