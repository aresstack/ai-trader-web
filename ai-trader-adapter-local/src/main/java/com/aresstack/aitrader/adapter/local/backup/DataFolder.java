package com.aresstack.aitrader.adapter.local.backup;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** What can be said about the program's data folder from outside, without knowing its files. */
public final class DataFolder {
    private DataFolder() {
    }

    /**
     * Whether nobody has used the program with this folder yet: it holds nothing the user made or decided. Logs, the
     * coupling with KeePass and backups put there to be read do not count.
     */
    public static boolean unused(Path home) {
        if (!Files.isDirectory(home)) return true;
        try {
            return OwnData.below(home).isEmpty();
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }
}
