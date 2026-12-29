package com.aresstack.aitrader.analysis.sound.orchestra;

/** The tracks of the piece. Each has its own instrument and stands for one kind of information. */
public enum Track {
    /** The running price, and the long course as the overture. */
    LEAD,
    /** Where the price stands against what is usual for it: the ending of a phrase, the body of an event. */
    HOME,
    /** The time levels from long to short, at the seams of the piece. */
    LEVELS,
    /** The answers of the indicators. */
    WITNESS,
    /** The motif of a formation, from its real corner points. */
    FORMATION,
    /** A support or resistance is touched. */
    THRESHOLD
}
