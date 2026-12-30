package com.aresstack.aitrader.adapter.local.practice;

import com.aresstack.aitrader.application.practice.PracticeStore;

import java.nio.file.Path;

/** Entry point of the practice account store for the composition root. */
public final class PracticeStorage {
    private PracticeStorage() {
    }

    /** @param directory where the accounts are kept; {@code null} for a store that forgets them at the end */
    public static PracticeStore accounts(Path directory) {
        return directory == null ? PracticeStore.inMemory() : new JsonPracticeStore(directory);
    }
}
