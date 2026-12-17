package com.aresstack.aitrader.application.workspace;

/** Broker session control supplied by the composition root; the login flow stays outside the core. */
public interface ConnectionActions {
    void connect();

    void disconnect();

    static ConnectionActions unavailable() {
        return new ConnectionActions() {
            @Override public void connect() {
                throw new IllegalStateException("Keine Brokerverbindung konfiguriert.");
            }
            @Override public void disconnect() { }
        };
    }
}
