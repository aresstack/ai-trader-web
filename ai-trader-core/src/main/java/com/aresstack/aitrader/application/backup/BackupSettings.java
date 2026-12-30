package com.aresstack.aitrader.application.backup;

import java.nio.file.Path;
import java.util.Objects;

/**
 * @param daily  whether the program makes one state a day by itself
 * @param folder where the states are kept
 */
public record BackupSettings(boolean daily, Path folder) {
    public BackupSettings {
        Objects.requireNonNull(folder, "folder");
    }

    public BackupSettings withDaily(boolean on) {
        return new BackupSettings(on, folder);
    }

    public BackupSettings withFolder(Path chosen) {
        return new BackupSettings(daily, chosen);
    }
}
