package com.aresstack.aitrader.application.workspace;

import java.util.Objects;

/**
 * Outcome of a command with the state after it was applied.
 *
 * @param reference identifier created by the command, e.g. a new panel id; may be null
 */
public record CommandResult(boolean ok, String message, WorkspaceState state, String reference) {
    public CommandResult {
        Objects.requireNonNull(state, "state");
        message = message == null ? "" : message;
    }

    public static CommandResult ok(WorkspaceState state) {
        return new CommandResult(true, "", state, null);
    }

    public static CommandResult ok(WorkspaceState state, String reference) {
        return new CommandResult(true, "", state, reference);
    }

    public static CommandResult failed(WorkspaceState state, String message) {
        return new CommandResult(false, message, state, null);
    }
}
