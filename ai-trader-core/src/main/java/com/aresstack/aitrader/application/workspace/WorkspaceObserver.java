package com.aresstack.aitrader.application.workspace;

/** Receives workspace events on an arbitrary thread; projections marshal to their own thread. */
@FunctionalInterface
public interface WorkspaceObserver {
    void onEvent(WorkspaceEvent event);
}
