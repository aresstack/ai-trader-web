package com.aresstack.aitrader.application.evidence;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Keeps the signals found per share and the finished measurement, so that after a restart the
 * results are there at once and only shares with new prices are worked through again.
 *
 * <p>Blocking; call from a worker thread. Implementations can be used by several threads.
 */
public interface EvidenceStore extends AutoCloseable {
    /** The fingerprint of the prices each share was worked through with, by its key; only shares done by these rules. */
    Map<String, Long> stamps(String rules);

    /** Stores a share, in place of what was known about it before. */
    void save(String rules, ShareSignals share);

    /** Hands out every share worked through by these rules, one after the other. */
    void read(String rules, Consumer<ShareSignals> reader);

    /** One share by its key; empty when it was not worked through by these rules. */
    Optional<ShareSignals> share(String rules, String key);

    /** Forgets the shares with these keys, and everything that was found by other rules. */
    void forget(String rules, Set<String> keys);

    /** Stores a finished measurement in place of the one before. */
    void publish(EvidenceResults results);

    /** The last finished measurement, by whatever rules. */
    Optional<EvidenceResults> results();

    @Override void close();
}
