package com.aresstack.aitrader.application.backup;

/** A state could not be made, read or brought back; the message is meant for the user. */
public final class BackupException extends RuntimeException {
    public BackupException(String message, Throwable cause) {
        super(message, cause);
    }

    public BackupException(String message) {
        super(message);
    }
}
