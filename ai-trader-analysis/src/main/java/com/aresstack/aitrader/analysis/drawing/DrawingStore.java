package com.aresstack.aitrader.analysis.drawing;

import java.util.List;

/** Port for persisting drawings per instrument and venue. */
public interface DrawingStore {
    List<Drawing> load(DrawingScope scope);

    /** Replace the drawings of one chart; an empty list removes them. */
    void save(DrawingScope scope, List<Drawing> drawings);
}
