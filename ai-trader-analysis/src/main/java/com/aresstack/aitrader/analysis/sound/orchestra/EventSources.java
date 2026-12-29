package com.aresstack.aitrader.analysis.sound.orchestra;

import java.util.List;

/** The events the music reports. */
public final class EventSources {
    private EventSources() {
    }

    /** A fresh set, with its own memory: one per player. */
    public static List<EventSource> standard() {
        return List.of(new ZoneSource(), new FormationSource(), new DivergenceSource(), new AverageCrossSource());
    }
}
