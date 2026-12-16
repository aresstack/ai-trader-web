package com.aresstack.aitrader.application.port;

public interface BrokerSessionPort extends AutoCloseable {
    void connect();
    boolean isConnected();
    default String disconnectDetail() { return ""; }
    @Override void close();
}
