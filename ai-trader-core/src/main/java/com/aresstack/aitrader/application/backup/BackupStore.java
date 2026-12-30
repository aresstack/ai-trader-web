package com.aresstack.aitrader.application.backup;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Reads and writes states of the user's data. Every call may take a while, so none belongs on the thread of the
 * user interface. What goes wrong is reported as {@link BackupException} with a sentence for the user.
 */
public interface BackupStore {
    BackupSettings settings();

    void save(BackupSettings settings);

    /** What there is right now, by kind. */
    Map<BackupPart, PartContent> present();

    /**
     * The states in the chosen folder, the newest first. Files that are none are passed over, and so is what the user
     * put there under a name of its own: only what is listed here is ever deleted to make room.
     *
     * @throws BackupException when the folder cannot be reached, e.g. because a drive is not connected
     */
    List<BackupState> states();

    /**
     * Writes everything the user owns into a new file in the chosen folder.
     *
     * @param summaries how much there is of each kind, in the user's words
     */
    BackupState write(BackupState.Reason reason, Instant now, Map<BackupPart, String> summaries);

    /** Reads what is in a file, wherever it lies. */
    BackupState read(Path file);

    void delete(BackupState state);

    /** Puts a copy of a state into another place, over a file of the same name. */
    void copy(BackupState state, Path target);

    /**
     * Puts a copy of a state into another folder of states. What lies there already stays: the same state is not
     * copied twice, and one of another computer that happens to have the same name is left alone.
     */
    void copyInto(BackupState state, Path folder);

    /**
     * Prepares bringing back these parts. It happens when the program starts the next time, before anything reads
     * the data: a running program holds it in memory and would write it back over what was restored.
     */
    void prepareRestore(BackupState state, Set<BackupPart> parts);

    /** What the start of this run brought back; empty when nothing was prepared. */
    Optional<RestoreResult> restored();
}
