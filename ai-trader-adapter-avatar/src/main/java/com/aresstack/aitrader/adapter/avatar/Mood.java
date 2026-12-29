package com.aresstack.aitrader.adapter.avatar;

/**
 * What the figure is doing in a conversation. It only ever mirrors the conversation: never prices, gains or
 * losses, so that a worried or pleased face cannot nudge a decision.
 */
public enum Mood {
    /** No conversation: the figure comes to rest and then stands still. */
    REST,
    /** The user is speaking. */
    LISTENING,
    /** The question is with the model. */
    THINKING,
    /** The advisor is speaking. */
    SPEAKING
}
