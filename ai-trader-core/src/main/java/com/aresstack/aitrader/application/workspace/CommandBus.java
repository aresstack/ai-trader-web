package com.aresstack.aitrader.application.workspace;

import java.util.concurrent.CompletableFuture;

/** Entry point for every client; never blocks the caller and never requires a UI thread. */
public interface CommandBus {
    CompletableFuture<CommandResult> execute(WorkspaceCommand command);
}
