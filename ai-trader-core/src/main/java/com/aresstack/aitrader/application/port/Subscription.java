package com.aresstack.aitrader.application.port;

@FunctionalInterface
public interface Subscription extends AutoCloseable {
    @Override void close();
}
