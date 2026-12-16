package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;

public final class DemoOrderView extends VBox {
    public DemoOrderView(MarketOverview overview) {
        setSpacing(10);
        setPadding(new Insets(12));
        ComboBox<String> side = new ComboBox<>();
        side.getItems().addAll("Kauf", "Verkauf");
        side.getSelectionModel().selectFirst();
        Spinner<Integer> quantity = new Spinner<>(1, 100000, 1);
        ComboBox<String> type = new ComboBox<>();
        type.getItems().addAll("Market", "Limit");
        type.getSelectionModel().selectFirst();
        TextField limit = new TextField();
        limit.setPromptText("Limitpreis");
        limit.disableProperty().bind(type.valueProperty().isEqualTo("Market"));
        Button review = new Button("Vorschau");
        Label result = new Label("Simulation – keine Orderübermittlung.");
        review.setOnAction(event -> result.setText("Demo-Vorschau: " + side.getValue()
                + " " + quantity.getValue() + " Stück, " + type.getValue()
                + ". Keine Order gesendet."));
        getChildren().addAll(new Label("Ordermaske (Klickdummy)"), DesktopViews.instrumentPicker(overview),
                side, quantity, type, limit, review, result);
    }
}
