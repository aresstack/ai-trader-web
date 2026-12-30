package com.aresstack.aitrader.application.search;

import java.util.List;

/**
 * Tells the search what a part of the program has to offer: its windows, commands, pages of the settings, terms. A
 * feature registers one with {@link ProgramSearch#register}; the search then finds, sorts and shows its entries without
 * knowing the feature.
 */
@FunctionalInterface
public interface SearchProvider {
    /**
     * What there is right now, in the order in which equally good ones are listed. Asked for each text someone types, on
     * the user interface's thread: it answers from memory, never waits, and leaves out what cannot be done at the moment.
     */
    List<ProgramEntry> entries();
}
