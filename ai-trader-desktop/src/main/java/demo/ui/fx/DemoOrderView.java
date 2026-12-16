package demo.ui.fx;

import javafx.geometry.Insets;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/** Keeps unverified order submission controls out of the production UI. */
public final class DemoOrderView extends VBox {
    public DemoOrderView() {
        setSpacing(10);
        setPadding(new Insets(12));
        getChildren().addAll(new Label("Ordervorbereitung"),
                new Label("Die bestätigten Orderdatenverträge reichen derzeit für die Anzeige einer unverbindlichen Ordervorbereitung nicht aus."),
                new Label("Es wurde keine Order übermittelt."));
    }
}
