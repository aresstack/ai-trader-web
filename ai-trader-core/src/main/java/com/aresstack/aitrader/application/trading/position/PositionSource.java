package com.aresstack.aitrader.application.trading.position;

import com.aresstack.aitrader.application.port.Subscription;

import java.util.List;

/** An account, or several of one kind, that positions of the user lie in. */
public interface PositionSource {
    /** The positions as they stand now. May block. */
    List<OwnPosition> read();

    /** Whether the account can be read at all; only then no position means that nothing is held. Never waits. */
    boolean known();

    /** Called on any thread whenever the positions or their prices may have changed. */
    Subscription onChange(Runnable listener);
}
