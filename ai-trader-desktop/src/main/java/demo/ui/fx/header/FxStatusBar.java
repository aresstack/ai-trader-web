package demo.ui.fx.header;

import javafx.geometry.Insets;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;

public final class FxStatusBar extends HBox {

    private final Label depotLabel = new Label("Depot: -");
    private final Label depotValueLabel = new Label("Wert: -");

    public FxStatusBar() {
        setSpacing(12);
        setPadding(new Insets(4, 8, 4, 8));
        getChildren().addAll(depotLabel, depotValueLabel);
    }

    public void setDepot(String depotId) {
        depotLabel.setText("Depot: " + (depotId == null ? "-" : depotId));
    }

    public void setDepotwertEur(String valueText) {
        depotValueLabel.setText("Wert: " + (valueText == null ? "-" : valueText));
    }
}
