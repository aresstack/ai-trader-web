package com.aresstack.aitrader.domain.world;

/**
 * Where an event in the world is heading. Every topic names its two directions in its own words ("Zinsen steigen" and
 * "Zinsen sinken", "Zölle kommen" and "Zölle werden gelockert"); the rules of the impact chain are written for the
 * first one and turned round for the second.
 */
public enum CaseDirection {
    /** The first direction: it comes, rises, escalates, gets stricter. */
    TOWARDS,
    /** The opposite: it is taken back, falls, calms down, gets looser. */
    BACK,
    /** The headlines do not agree, or say nothing about it. */
    OPEN;

    public CaseDirection opposite() {
        return this == TOWARDS ? BACK : this == BACK ? TOWARDS : OPEN;
    }
}
