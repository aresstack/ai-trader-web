package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.domain.ideas.IdeaEntry;

import java.util.List;
import java.util.Optional;

/** Where the idea book is kept between runs of the program. May be called from several threads. */
public interface IdeaStore {
    /** Every idea ever written down, newest first. */
    List<IdeaEntry> entries();

    /**
     * Writes a new idea down.
     *
     * @return false when the same security is already open in the same direction; nothing is stored then
     */
    boolean add(IdeaEntry entry);

    /** Stores how an idea stands now; the idea itself is never rewritten. */
    void update(IdeaEntry entry);

    /** A single value kept under a name, such as the last board or the settings. */
    <T> Optional<T> value(String name, Class<T> type);

    /** Keeps a value under its name; {@code null} removes it. */
    void keep(String name, Object value);
}
