package com.aresstack.aitrader.application.trading.position;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.trading.InstrumentRef;

import java.util.List;
import java.util.function.Predicate;

/** An account, or several of one kind, that positions of the user lie in. */
public interface PositionSource {
    /** The positions as they stand now. May block. */
    List<OwnPosition> read();

    /** Only those in certain securities, so that nobody is asked about the others. May block. */
    default List<OwnPosition> read(Predicate<InstrumentRef> wanted) {
        return read().stream().filter(position -> wanted.test(InstrumentRef.of(position.instrument()))).toList();
    }

    /** Whether the account can be read at all; only then no position means that nothing is held. Never waits. */
    boolean known();

    /** Called on any thread whenever the positions or their prices may have changed. */
    Subscription onChange(Runnable listener);
}
