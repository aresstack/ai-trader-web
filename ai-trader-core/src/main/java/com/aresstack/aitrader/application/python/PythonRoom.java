package com.aresstack.aitrader.application.python;

import java.util.Optional;

/**
 * A closed room in which Python calculates. What a script can reach is what {@link PythonData} hands in, nothing
 * else: no files, no network, no other programs, and only so much time and memory. How that is done, and with
 * which Python, is the implementation's business; the program knows this interface alone.
 */
public interface PythonRoom extends AutoCloseable {
    /** Gets the room ready in the background, so that the first script does not wait. Harmless to call often. */
    void warmUp();

    /**
     * Runs a script and waits for its end; scripts run one after the other. Whatever goes wrong, in the script or
     * in the room, stands in the report; this method does not throw for it.
     */
    PythonReport run(PythonScript script);

    /** Ends the script that is running; without one, nothing happens. */
    void stop();

    /** Why Python cannot run on this computer, in the user's words; empty when it can. */
    Optional<String> obstacle();

    /** Ends what runs and gives everything back. */
    @Override void close();
}
