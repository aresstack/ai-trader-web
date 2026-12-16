package demo.ui.fx.header;

import javafx.geometry.Insets;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;

public final class FxStatusBar extends HBox {

    private final Label depotLabel = new Label("Depot: -");
    private final Label depotValueLabel = new Label("Wert: -");

    public FxStatusBar(demo.ui.fx.connection.ConnectionController connection) {
        setSpacing(12);
        setPadding(new Insets(4, 8, 4, 8));
        var spacer = new javafx.scene.layout.Region();
        HBox.setHgrow(spacer, javafx.scene.layout.Priority.ALWAYS);
        getChildren().addAll(depotLabel, depotValueLabel, spacer,
                new demo.ui.fx.connection.ConnectionIndicator(connection));
    }

    public void setDepot(String depotId) {
        depotLabel.setText("Depot: " + (depotId == null ? "-" : depotId));
    }

    public void setDepotwertEur(String valueText) {
        depotValueLabel.setText("Wert: " + (valueText == null ? "-" : valueText));
    }
}
