package demo.ui.fx.connection;

import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;

/** What a window shows instead of its content while the broker is not connected: the same words and the same button everywhere. */
public final class Offline {
    private Offline() {
    }

    public static boolean is(ConnectionController connection) {
        return connection.state() != ConnectionController.State.CONNECTED;
    }

    /** @param what the content that is missing, as the user calls it, e.g. "Umsätze" */
    public static EmptyState show(EmptyState state, ConnectionController connection, String what) {
        return switch (connection.state()) {
            case CONNECTING -> state.loading("Verbindung wird aufgebaut …").action(null, null);
            case RECONNECTING -> state.loading("Verbindung wird wiederhergestellt …").action(null, null);
            default -> state.show(Icons.PLUG, what + " gibt es, sobald du mit dem Broker verbunden bist.")
                    .action("Verbinden", connection::connect);
        };
    }
}
