package com.aresstack.aitrader.application.backup;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * One kept state of the user's data: a file that can be brought back here or on another computer.
 *
 * @param file     where it lies
 * @param created  when it was made
 * @param reason   why it was made
 * @param own      whether it was made here; a folder can be shared with another computer, whose states are left alone
 * @param size     size of the file in bytes
 * @param contents what is in it
 * @param leftOut  what belonged into it and could not be read or was too large; paths below the data folder
 */
public record BackupState(Path file, Instant created, Reason reason, boolean own, long size,
                          Map<BackupPart, PartContent> contents, List<String> leftOut) {
    public enum Reason {
        /** The one state a day the program makes by itself. */
        DAILY,
        /** The user asked for it. */
        ASKED,
        /** Made before another state was brought back, so that this can be undone. */
        BEFORE_RESTORE
    }

    public BackupState {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(created, "created");
        Objects.requireNonNull(reason, "reason");
        Map<BackupPart, PartContent> ordered = new EnumMap<>(BackupPart.class);
        ordered.putAll(contents);
        contents = Collections.unmodifiableMap(ordered);
        leftOut = List.copyOf(leftOut);
    }
}
