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
    /** Ticks every second so the session timer runs; frozen values come from the controller's instants. */
    private final javafx.animation.Timeline clock = new javafx.animation.Timeline(
            new javafx.animation.KeyFrame(javafx.util.Duration.seconds(1), event -> update()));

    public ConnectionIndicator(ConnectionController connection) {
        this.connection = connection;
        setFocusTraversable(false);
        setGraphic(dot);
        setTooltip(tooltip);
        setStyle("-fx-background-color: transparent; -fx-padding: 1 4; -fx-cursor: hand;");
        setOnAction(event -> activate());
        connection.stateProperty().addListener((observable, old, next) -> update());
        connection.messageProperty().addListener((observable, old, next) -> update());
        clock.setCycleCount(javafx.animation.Timeline.INDEFINITE);
        clock.play();
        update();
    }

    /** Elapsed session time: running while connected, frozen at the moment of the drop. */
    private String timer() {
        java.time.Instant since = connection.connectedSinceProperty().get();
        if (since == null) return "";
        java.time.Instant until = connection.disconnectedAtProperty().get();
        long seconds = java.time.Duration.between(since, until == null ? java.time.Instant.now() : until).getSeconds();
        return String.format(java.util.Locale.ROOT, " · %02d:%02d:%02d", seconds / 3600, (seconds % 3600) / 60, seconds % 60);
    }

    private void activate() {
        if (connection.state() == ConnectionController.State.DISCONNECTED) {
            connection.connect();
        } else if (connection.state() == ConnectionController.State.CONNECTED
                || connection.state() == ConnectionController.State.RECONNECTING) {
            ContextMenu menu = new ContextMenu();
            MenuItem disconnect = new MenuItem(connection.state() == ConnectionController.State.RECONNECTING
                    ? "Wiederverbindung abbrechen" : "Verbindung trennen");
            disconnect.setOnAction(event -> connection.disconnect());
            menu.getItems().add(disconnect);
            menu.show(this, Side.TOP, 0, 0);
        }
    }

    private void update() {
        switch (connection.state()) {
            case DISCONNECTED -> {
                dot.setFill(Color.GRAY);
                setText(connection.connectedSinceProperty().get() == null ? "Nicht verbunden" : "Getrennt" + timer());
            }
            case CONNECTING -> { dot.setFill(Color.DARKORANGE); setText("Anmeldung läuft …"); }
            case CONNECTED -> { dot.setFill(Color.FORESTGREEN); setText("Verbunden" + timer()); }
            case RECONNECTING -> { dot.setFill(Color.GOLDENROD); setText("Wiederverbindung …" + timer()); }
            case DISCONNECTING -> { dot.setFill(Color.DARKORANGE); setText("Verbindung wird getrennt …"); }
        }
        setDisable(connection.state() == ConnectionController.State.CONNECTING
                || connection.state() == ConnectionController.State.DISCONNECTING);
        String detail = connection.messageProperty().get();
        boolean dropped = connection.state() == ConnectionController.State.DISCONNECTED
                && connection.connectedSinceProperty().get() != null;
        int interruptions = connection.interruptionsProperty().get();
        tooltip.setText((detail.isBlank() ? "Brokerverbindung verwalten" : detail)
                + (interruptions > 0 && connection.state() != ConnectionController.State.DISCONNECTED
                        ? "\nUnterbrechungen in dieser Anmeldung: " + interruptions : "")
                + (dropped ? "\nZum erneuten Anmelden klicken. Die Zeit ist die Dauer der letzten Sitzung." : ""));
    }
}
