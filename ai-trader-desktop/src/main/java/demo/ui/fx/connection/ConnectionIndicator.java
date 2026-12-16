package demo.ui.fx.connection;

import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;

public final class ConnectionIndicator extends Button {
    private final ConnectionController connection;
    private final Circle dot = new Circle(4);
    private final Tooltip tooltip = new Tooltip();

    public ConnectionIndicator(ConnectionController connection) {
        this.connection = connection;
        setFocusTraversable(false);
        setGraphic(dot);
        setTooltip(tooltip);
        setStyle("-fx-background-color: transparent; -fx-padding: 1 4; -fx-cursor: hand;");
        setOnAction(event -> activate());
        connection.stateProperty().addListener((observable, old, next) -> update());
        connection.messageProperty().addListener((observable, old, next) -> update());
        update();
    }

    private void activate() {
        if (connection.state() == ConnectionController.State.DISCONNECTED) {
            connection.connect();
        } else if (connection.state() == ConnectionController.State.CONNECTED) {
            ContextMenu menu = new ContextMenu();
            MenuItem disconnect = new MenuItem("Verbindung trennen");
            disconnect.setOnAction(event -> connection.disconnect());
            menu.getItems().add(disconnect);
            menu.show(this, Side.TOP, 0, 0);
        }
    }

    private void update() {
        switch (connection.state()) {
            case DISCONNECTED -> { dot.setFill(Color.GRAY); setText("Nicht verbunden"); }
            case CONNECTING -> { dot.setFill(Color.DARKORANGE); setText("Anmeldung läuft …"); }
            case CONNECTED -> { dot.setFill(Color.FORESTGREEN); setText("comdirect verbunden"); }
            case DISCONNECTING -> { dot.setFill(Color.DARKORANGE); setText("Verbindung wird getrennt …"); }
        }
        setDisable(connection.state() == ConnectionController.State.CONNECTING
                || connection.state() == ConnectionController.State.DISCONNECTING);
        String detail = connection.messageProperty().get();
        tooltip.setText(detail.isBlank() ? "Brokerverbindung verwalten" : detail);
        if (!detail.isBlank() && connection.state() == ConnectionController.State.DISCONNECTED) {
            setText("Nicht verbunden – erneut anmelden");
        }
    }
}
