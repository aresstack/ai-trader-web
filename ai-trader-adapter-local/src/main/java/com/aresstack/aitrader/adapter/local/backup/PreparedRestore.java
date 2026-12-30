package com.aresstack.aitrader.adapter.local.backup;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.backup.BackupException;
import com.aresstack.aitrader.application.backup.BackupPart;
import com.aresstack.aitrader.application.backup.RestoreResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.prefs.BackingStoreException;

/**
 * Bringing back a state in two steps. A running program holds its data in memory and would write it back over
 * whatever is restored, so it only puts the state ready in a folder of its own. The next start exchanges the
 * files before anything reads them: first a state of how things are is made, then the old files go aside and the
 * new ones take their place. When one of them cannot be exchanged, all of them stay as they were.
 */
final class PreparedRestore {
    static final String FOLDER = "restore";
    private static final Logger LOG = Logger.getLogger(PreparedRestore.class.getName());

    private final Path home;
    private final Path folder;
    private final Path state;
    private final Path order;
    private final Optional<PreferencesCopy> preferences;

    PreparedRestore(Path home, Optional<PreferencesCopy> preferences) {
        this.home = home;
        this.folder = home.resolve(FOLDER);
        this.state = folder.resolve("state.zip");
        this.order = folder.resolve("order.json");
        this.preferences = preferences;
    }

    /** Puts a state ready for the next start. It is read completely first, so that a damaged one is noticed now. */
    void prepare(Path file, Set<BackupPart> parts) {
        try {
            clear();
            Files.createDirectories(folder);
            Files.copy(file, state, StandardCopyOption.REPLACE_EXISTING);
            StateFile.check(state);
            long room = StateFile.room(StateFile.read(state), parts);
            // The files are unpacked beside the present ones, of which a state is made as well.
            if (Files.getFileStore(home).getUsableSpace() < room * 2) {
                throw new BackupException("Auf dem Datenträger ist nicht genug Platz, um den Stand zurückzuholen.");
            }
            ObjectNode wanted = VersionedJsonFile.mapper().createObjectNode();
            var names = wanted.putArray("parts");
            parts.forEach(part -> names.add(part.name()));
            ProcessHandle own = ProcessHandle.current();
            wanted.put("process", own.pid());
            own.info().startInstant().ifPresent(started -> wanted.put("started", started.toString()));
            VersionedJsonFile.mapper().writeValue(order.toFile(), wanted);
        } catch (IOException failure) {
            forget();
            throw new BackupException("Der Stand ließ sich nicht vorbereiten. " + StateFile.reason(failure), failure);
        } catch (BackupException refused) {
            forget();
            throw refused;
        }
    }

    /**
     * Exchanges the files when a state has been put ready.
     *
     * @param before  makes a state of how things are and tells where it lies
     * @param patience how long to wait for the program that put it ready to end
     */
    Optional<RestoreResult> apply(Supplier<Path> before, Duration patience) {
        if (!Files.isRegularFile(order)) return Optional.empty();
        Instant made = Instant.EPOCH;
        Set<BackupPart> parts = EnumSet.noneOf(BackupPart.class);
        Path kept = null;
        try {
            JsonNode wanted = VersionedJsonFile.mapper().readTree(order.toFile());
            for (JsonNode name : wanted.path("parts")) {
                for (BackupPart part : BackupPart.values()) if (part.name().equals(name.asText())) parts.add(part);
            }
            made = StateFile.read(state).created();
            if (runs(wanted, patience)) {
                return Optional.of(new RestoreResult(made, parts, Optional.empty(), "Das Programm war beim Start noch einmal geöffnet. "
                        + "Der Stand wird zurückgeholt, sobald du es ganz beendet hast und neu startest."));
            }
            StateFile.check(state);
            if (wanted.hasNonNull("before")) {
                // The last attempt was cut off half way, and how things were is safe already.
                kept = Path.of(wanted.path("before").asText());
            } else {
                kept = before.get();
                ((ObjectNode) wanted).put("before", kept.toString());
                VersionedJsonFile.mapper().writeValue(order.toFile(), wanted);
            }
            exchange(parts);
            forget();
            LOG.info("Restored " + parts + " of the state from " + made + "; before that: " + kept.getFileName());
            return Optional.of(new RestoreResult(made, parts, Optional.of(kept), ""));
        } catch (IOException | BackingStoreException | RuntimeException failure) {
            LOG.log(Level.WARNING, "The state from " + made + " was not restored.", failure);
            forget();
            String reason = failure instanceof BackupException known ? known.getMessage()
                    : failure instanceof IOException io ? StateFile.reason(io) : "";
            return Optional.of(new RestoreResult(made, parts, Optional.ofNullable(kept),
                    ("Der Stand ließ sich nicht zurückholen, deine Daten sind unverändert. " + reason).strip()));
        }
    }

    /** Whether the program that put the state ready is still there after a while. */
    private static boolean runs(JsonNode wanted, Duration patience) {
        ProcessHandle process = ProcessHandle.of(wanted.path("process").asLong(-1)).orElse(null);
        if (process == null || process.equals(ProcessHandle.current())) return false;
        String started = wanted.path("started").asText("");
        // Another program may have got the number meanwhile.
        if (!process.info().startInstant().map(Instant::toString).orElse(started).equals(started)) return false;
        try {
            process.onExit().get(patience.toMillis(), TimeUnit.MILLISECONDS);
            return false;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return true;
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException still) {
            return process.isAlive();
        }
    }

    private void exchange(Set<BackupPart> parts) throws IOException, BackingStoreException {
        Path fresh = folder.resolve("new");
        Path aside = folder.resolve("old");
        delete(fresh);
        delete(aside);
        Map<String, Path> unpacked = StateFile.unpack(state, parts, fresh);
        Optional<JsonNode> values = parts.contains(BackupPart.SETTINGS) ? StateFile.preferences(state) : Optional.empty();
        Deque<Path[]> moved = new ArrayDeque<>();
        ObjectNode former = null;
        try {
            for (Map.Entry<String, Path> old : OwnData.replacedBy(home, parts).entrySet()) {
                move(old.getValue(), aside.resolve(old.getKey()), moved);
            }
            for (Map.Entry<String, Path> file : unpacked.entrySet()) {
                Path place = home.resolve(file.getKey());
                if (Files.exists(place)) move(place, aside.resolve(file.getKey()), moved);
                move(file.getValue(), place, moved);
            }
            if (values.isPresent() && preferences.isPresent()) {
                former = preferences.get().read();
                preferences.get().write(values.get());
            }
        } catch (IOException | BackingStoreException | RuntimeException failure) {
            while (!moved.isEmpty()) {
                Path[] step = moved.pop();
                try {
                    move(step[1], step[0], new ArrayDeque<>());
                } catch (IOException stuck) {
                    // It is still in the state made before.
                    failure.addSuppressed(stuck);
                }
            }
            if (former != null) {
                try {
                    preferences.get().write(former);
                } catch (BackingStoreException | RuntimeException stuck) {
                    failure.addSuppressed(stuck);
                }
            }
            throw failure;
        }
    }

    /** Moves a file and remembers it; a virus scanner or an indexing service may hold it for a moment. */
    private static void move(Path from, Path to, Deque<Path[]> moved) throws IOException {
        Files.createDirectories(to.getParent());
        for (int attempt = 1; ; attempt++) {
            try {
                Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
                moved.push(new Path[]{from, to});
                return;
            } catch (NoSuchFileException gone) {
                throw gone;
            } catch (FileSystemException held) {
                if (attempt == 10) throw held;
                try {
                    Thread.sleep(100);
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                    throw held;
                }
            }
        }
    }

    /** Whether a state waits for the next start. */
    boolean waiting() {
        return Files.isRegularFile(order);
    }

    private void forget() {
        try {
            clear();
        } catch (IOException left) {
            LOG.log(Level.FINE, "The folder " + folder + " could not be cleared.", left);
        }
    }

    private void clear() throws IOException {
        // The order first: without it the rest means nothing.
        Files.deleteIfExists(order);
        delete(folder);
    }

    private static void delete(Path folder) throws IOException {
        if (!Files.isDirectory(folder)) return;
        Files.walkFileTree(folder, new SimpleFileVisitor<>() {
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override public FileVisitResult postVisitDirectory(Path visited, IOException failure) throws IOException {
                if (failure != null) throw failure;
                Files.delete(visited);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
