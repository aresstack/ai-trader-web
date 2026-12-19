package com.aresstack.aitrader.application.port;

public interface BrokerSessionPort extends AutoCloseable {
    /** Regular login; may need the user (browser, photoTAN). */
    void connect();
    boolean isConnected();
    default String disconnectDetail() { return ""; }

    /** Classified cause of the last disconnect; {@link DisconnectReason#NONE} while connected. */
    default DisconnectReason disconnectReason() { return DisconnectReason.NONE; }

    /**
     * Open a new transport with the existing login after a transport failure, without user
     * interaction. Never replays requests or orders; consumers subscribe again themselves.
     *
     * @return true when the session is connected again
     */
    default boolean resume() { return false; }

    /** Close the session and every background job that belongs to it. Keeps the disconnect reason. */
    @Override void close();
}
