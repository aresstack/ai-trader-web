package com.aresstack.aitrader.analysis.sound.orchestra;

import java.util.List;

/**
 * One kind of thing the music can report. This is the place where the music grows: a new source is a new
 * class and one line in {@link EventSources#standard()}; it then has its own entry in the menu.
 *
 * <p>A source is asked once a second with what is known then and answers with what happened just now, which
 * is nothing most of the time. It keeps its own memory of what it has said and reads only closed candles and
 * the running price. Its notes come from the real figures of the event (corner points, the level touched),
 * never from chance: the same market gives the same notes.
 */
public interface EventSource {
    /** Stable name; the user's choice is remembered under it. */
    String id();

    /** What one hears of it, in words for the menu. */
    String text();

    /** What happened with this scene; empty when nothing did. */
    List<MarketEvent> next(MarketScene scene);

    /** Another share: forget what was said. */
    void reset();
}
