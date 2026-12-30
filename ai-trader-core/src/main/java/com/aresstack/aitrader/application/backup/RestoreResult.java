package com.aresstack.aitrader.application.backup;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/**
 * What became of bringing back a state when the program started.
 *
 * @param state   when the state that was brought back had been made
 * @param parts   what was brought back
 * @param before  the state from right before, with which it can be undone; empty when there was nothing to keep
 * @param aside   the folder with the replaced files that could not be read and so are not in the state from before;
 *                empty when there were none, which is the rule
 * @param problem why it did not work, for the user; empty when it did
 */
public record RestoreResult(Instant state, Set<BackupPart> parts, Optional<Path> before, Optional<Path> aside, String problem) {
    public RestoreResult {
        parts = Collections.unmodifiableSet(parts.isEmpty() ? EnumSet.noneOf(BackupPart.class) : EnumSet.copyOf(parts));
        problem = problem == null ? "" : problem.strip();
    }

    public boolean worked() {
        return problem.isEmpty();
    }
}
