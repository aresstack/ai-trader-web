package com.aresstack.aitrader.application.port;

/**
 * Why a broker session ended. The distinction decides what may happen next: only a transport
 * failure may be resumed automatically with the existing login; an expired login or a session the
 * server ended needs a regular login that the user approves. Nothing here ever repeats an order.
 */
public enum DisconnectReason {
    /** Still connected, or never connected. */
    NONE("Keine Trennung"),
    /** The user disconnected on purpose. */
    USER_REQUESTED("Vom Benutzer getrennt"),
    /** Network or WebSocket failure, including an unanswered heartbeat; the login may still be valid. */
    TRANSPORT_ERROR("Transportfehler"),
    /** The broker no longer accepts the login (handshake rejected, redirect to the login page). */
    AUTHENTICATION_EXPIRED("Anmeldung abgelaufen"),
    /** The server ended the session deliberately; it is not circumvented by an automatic reconnect. */
    SERVER_CLOSED("Vom Server beendet");

    private final String text;

    DisconnectReason(String text) {
        this.text = text;
    }

    /** Short German label for status line and diagnostics. */
    public String text() {
        return text;
    }

    /** True when the existing login may be reused for a new transport without asking the user. */
    public boolean resumable() {
        return this == TRANSPORT_ERROR;
    }
}
