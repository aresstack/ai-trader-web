package com.aresstack.aitrader.domain.depth;

/** Whether a depth view holds level 2 data and why not. */
public enum DepthStatus {
    /** Waiting for the first snapshot; no rows yet. */
    PENDING,
    /** A level 2 snapshot was received; sides may still be empty or of different length. */
    AVAILABLE,
    /**
     * The provider answered without order book sides, for example without level 2 rights or for
     * a venue without depth. Level 1 quotes are deliberately not shown as depth.
     */
    NOT_PROVIDED,
    /** The feed was lost; all previously received lines were discarded. */
    INTERRUPTED
}
