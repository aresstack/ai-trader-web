package com.aresstack.aitrader.adapter.avatar;

/** This computer cannot draw the figure; the message is for the log, the user sees the still picture. */
public final class AvatarUnavailableException extends RuntimeException {
    public AvatarUnavailableException(String message) {
        super(message);
    }
}
