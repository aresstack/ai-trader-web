package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.port.Subscription;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.ConnectionController.State;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import javafx.beans.value.ChangeListener;

/** The login at the bank, offered in those places of the window that stay empty without it. */
final class BankLogin {
    private final ConnectionController bank;

    /** @param bank null in a program without a connection, which misses none */
    BankLogin(ConnectionController bank) {
        this.bank = bank;
    }

    /** Whether nothing new can be read because nobody is logged in. */
    boolean missing() {
        return bank != null && bank.state() != State.CONNECTED;
    }

    /** Says what comes with the login and offers it; while it is under way, that it is. */
    void offer(EmptyState place, String sentence) {
        switch (bank.state()) {
            case CONNECTING -> place.loading("Die Anmeldung läuft …").reason(bank.messageProperty().get()).action(null, null);
            case RECONNECTING -> place.loading("Die Verbindung wird wieder aufgebaut …").reason("").action(null, null);
            default -> place.show(Icons.PLUG, sentence).reason("").action("Anmelden", bank::connect);
        }
    }

    /** Tells whenever somebody logs in or out, or the connection is lost; on the JavaFX thread. */
    Subscription follow(Runnable changed) {
        if (bank == null) return () -> { };
        ChangeListener<State> heard = (observable, before, state) -> changed.run();
        bank.stateProperty().addListener(heard);
        return () -> bank.stateProperty().removeListener(heard);
    }
}
