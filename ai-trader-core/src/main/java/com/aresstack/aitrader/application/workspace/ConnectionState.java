package com.aresstack.aitrader.application.workspace;

/** Broker session state as seen by the workspace; runtime only, never persisted. */
public enum ConnectionState {
    DISCONNECTED, CONNECTING, CONNECTED, DISCONNECTING
}
