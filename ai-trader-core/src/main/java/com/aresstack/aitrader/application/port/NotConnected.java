package com.aresstack.aitrader.application.port;

/**
 * There is no connection to the broker right now, so nobody was asked. That says nothing about the security in question:
 * whoever passes it on names this reason instead of "no price found".
 */
public class NotConnected extends IllegalStateException {
    public NotConnected() {
        super("Keine Verbindung zu comdirect: nicht angemeldet oder unterbrochen.");
    }
}
