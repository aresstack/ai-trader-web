package demo.ui.fx.connection;

import javafx.scene.Node;

/**
 * Marks data shown from before a connection loss while the session is being resumed. The style
 * class dims the values (see aitrader.css); the views keep the values instead of clearing them so
 * the user still sees the last known state, and replace them on the next CONNECTED.
 */
public final class StaleData {
    public static final String STYLE_CLASS = "stale";
    public static final String NOTICE = "Verbindung wird wiederhergestellt · angezeigte Daten veraltet";

    private StaleData() { }

    public static void mark(Node node, boolean stale) {
        if (node == null) return;
        node.getStyleClass().remove(STYLE_CLASS);
        if (stale) node.getStyleClass().add(STYLE_CLASS);
    }
}
