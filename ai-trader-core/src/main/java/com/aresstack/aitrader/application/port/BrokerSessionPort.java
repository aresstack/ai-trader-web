package com.aresstack.aitrader.application.port;

public interface BrokerSessionPort extends AutoCloseable {
    void connect();
    boolean isConnected();
    @Override void close();
}
