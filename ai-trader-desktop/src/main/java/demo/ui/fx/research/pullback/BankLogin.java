package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.port.Subscription;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.ui.EmptyState;

/** The login at the bank, offered in those places of the window that stay empty without it. */
final class BankLogin {
    private final ConnectionController bank;

    /** @param bank null in a program without a connection, which misses none */
    BankLogin(ConnectionController bank) {
        this.bank = bank;
    }

    /** Whether nothing new can be read because nobody is logged in. */
    boolean missing() {
        return Offline.is(bank);
    }

    /** Says what comes with the login and offers it; while it is under way, that it is. */
    void offer(EmptyState place, String sentence) {
        Offline.say(place, bank, sentence);
    }

    /** Tells whenever somebody logs in or out, or the connection is lost; on the JavaFX thread. */
    Subscription follow(Runnable changed) {
        return Offline.follow(bank, changed);
    }
}
