package demo.ui.fx.connection;

import com.aresstack.aitrader.application.port.Subscription;
import demo.ui.fx.connection.ConnectionController.State;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import javafx.beans.value.ChangeListener;

/**
 * What a window shows instead of its content while nobody is logged in: the same words and the same button everywhere.
 * While the login is under way it says so instead of offering it a second time.
 */
public final class Offline {
    /** What the button is called, also where it stands outside of an {@link EmptyState}. */
    public static final String LOGIN = "Anmelden";
    /** For something the user can only do logged in, where he has just tried it. */
    public static final String NEEDED = "Dafür musst du angemeldet sein.";
    /** For a window that knows already what it is going to show. */
    public static final String LATER = "Wird geladen, sobald du angemeldet bist.";

    private Offline() {
    }

    /** @param connection null in a program without one, which misses none */
    public static boolean is(ConnectionController connection) {
        return connection != null && connection.state() != State.CONNECTED;
    }

    /** @param what the content that is missing, as the user calls it, e.g. "Umsätze" */
    public static EmptyState show(EmptyState state, ConnectionController connection, String what) {
        return say(state, connection, after(what));
    }

    /** The same with a sentence of the window's own about what comes with the login. */
    public static EmptyState say(EmptyState state, ConnectionController connection, String sentence) {
        return switch (connection.state()) {
            case CONNECTING -> state.loading("Die Anmeldung läuft …").reason(connection.messageProperty().get()).action(null, null);
            case RECONNECTING -> state.loading("Die Verbindung wird wieder aufgebaut …").reason("").action(null, null);
            default -> state.show(Icons.PLUG, sentence).reason("").action(LOGIN, connection::connect);
        };
    }

    /** The sentence of {@link #show} alone, for a place without room for more. */
    public static String after(String what) {
        return what + " gibt es, sobald du angemeldet bist.";
    }

    /** Tells whenever somebody logs in or out, or the connection is lost; on the JavaFX thread. */
    public static Subscription follow(ConnectionController connection, Runnable changed) {
        if (connection == null) return () -> { };
        ChangeListener<State> heard = (observable, before, state) -> changed.run();
        connection.stateProperty().addListener(heard);
        return () -> connection.stateProperty().removeListener(heard);
    }
}
