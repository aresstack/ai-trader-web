package com.aresstack.aitrader.adapter.local.backup;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.backup.BackupException;
import com.aresstack.aitrader.application.backup.BackupPart;
import com.aresstack.aitrader.application.backup.BackupState;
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
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.prefs.BackingStoreException;
import java.util.stream.Stream;

/**
 * Bringing back a state in two steps. A running program holds its data in memory and would write it back over
 * whatever is restored, so it only puts the state ready in a folder of its own. The next start exchanges the
 * files before anything reads them: first a state of how things are is made, then the old files go aside and the
 * new ones take their place. When one of them cannot be exchanged, all of them stay as they were. An old file is
 * only thrown away when the state from before holds it; one that could not be read is kept in a folder of its own.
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
            // The files are unpacked beside the present ones, of which a state is made as well.
            long room = StateFile.room(StateFile.read(state), parts) + present();
            if (Files.getFileStore(home).getUsableSpace() < room) {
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

    private long present() throws IOException {
        long bytes = 0;
        for (Path file : OwnData.below(home).values()) {
            try {
                bytes += Files.size(file);
            } catch (IOException gone) {
                // Deleted since the folder was read.
            }
        }
        return bytes;
    }

    /**
     * Exchanges the files when a state has been put ready.
     *
     * @param before   makes a state of how things are
     * @param patience how long to wait for the program that put it ready to end
     */
    Optional<RestoreResult> apply(Supplier<BackupState> before, Duration patience) {
        if (!Files.isRegularFile(order)) return Optional.empty();
        Instant made = Instant.EPOCH;
        Set<BackupPart> parts = EnumSet.noneOf(BackupPart.class);
        Path kept = null;
        Path aside = null;
        try {
            JsonNode wanted = VersionedJsonFile.mapper().readTree(order.toFile());
            for (JsonNode name : wanted.path("parts")) {
                for (BackupPart part : BackupPart.values()) if (part.name().equals(name.asText())) parts.add(part);
            }
            made = StateFile.read(state).created();
            if (runs(wanted, patience)) {
                return Optional.of(new RestoreResult(made, parts, Optional.empty(), Optional.empty(),
                        "Das Programm war beim Start noch einmal geöffnet. Der Stand wird zurückgeholt, sobald du es ganz beendet hast und neu startest."));
            }
            StateFile.check(state);
            // Otherwise the last attempt was cut off half way, and how things were before it is safe already.
            if (!wanted.hasNonNull("before")) {
                BackupState present = before.get();
                ((ObjectNode) wanted).put("before", present.file().toString());
                var names = ((ObjectNode) wanted).putArray("unread");
                present.leftOut().forEach(names::add);
                VersionedJsonFile.mapper().writeValue(order.toFile(), wanted);
            }
            kept = Path.of(wanted.path("before").asText());
            Set<String> unread = new HashSet<>();
            for (JsonNode path : wanted.path("unread")) unread.add(path.asText());
            aside = home.resolve(ZipBackupStore.DEFAULT_FOLDER)
                    .resolve(kept.getFileName().toString().replaceFirst("\\.zip$", "") + " nicht lesbar");
            exchange(parts, unread, aside);
            forget();
            LOG.info("Restored " + parts + " of the state from " + made + "; before that: " + kept.getFileName());
            if (!unread.isEmpty()) LOG.warning("Not in the state from before that: " + unread);
            return Optional.of(new RestoreResult(made, parts, Optional.of(kept), existing(aside), ""));
        } catch (IOException | BackingStoreException | RuntimeException failure) {
            LOG.log(Level.WARNING, "The state from " + made + " was not restored.", failure);
            forget();
            String reason = failure instanceof BackupException known ? known.getMessage()
                    : failure instanceof IOException io ? StateFile.reason(io) : "";
            return Optional.of(new RestoreResult(made, parts, Optional.ofNullable(kept), existing(aside),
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

    private static Optional<Path> existing(Path folder) {
        return Optional.ofNullable(folder).filter(Files::isDirectory);
    }

    /**
     * @param unread what the state from before does not hold, by path
     * @param aside  where such a file goes when it is replaced; everything else is not needed any more afterwards
     */
    private void exchange(Set<BackupPart> parts, Set<String> unread, Path aside) throws IOException, BackingStoreException {
        Path fresh = folder.resolve("new");
        Path old = folder.resolve("old");
        // Left by an attempt that was cut off; this one starts from how things were before it.
        putBack(old);
        putBack(aside);
        delete(fresh);
        Function<String, Path> away = path -> (unread.contains(OwnData.owner(path)) ? aside : old).resolve(path);
        Map<String, Path> unpacked = StateFile.unpack(state, parts, fresh);
        Optional<JsonNode> values = parts.contains(BackupPart.SETTINGS) ? StateFile.preferences(state) : Optional.empty();
        Deque<Path[]> moved = new ArrayDeque<>();
        ObjectNode former = null;
        try {
            for (Map.Entry<String, Path> present : OwnData.replacedBy(home, parts).entrySet()) {
                move(present.getValue(), away.apply(present.getKey()), moved);
            }
            for (Map.Entry<String, Path> file : unpacked.entrySet()) {
                Path place = home.resolve(file.getKey());
                if (Files.exists(place)) move(place, away.apply(file.getKey()), moved);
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
                    // It is still in the state made before, or in the folder for what that one does not hold.
                    failure.addSuppressed(stuck);
                }
            }
            removeEmpty(aside);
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

    private void putBack(Path from) throws IOException {
        if (!Files.isDirectory(from)) return;
        List<Path> files;
        try (Stream<Path> below = Files.walk(from)) {
            files = below.filter(Files::isRegularFile).toList();
        }
        for (Path file : files) move(file, home.resolve(from.relativize(file)), new ArrayDeque<>());
        removeEmpty(from);
    }

    /** The folders that are left when their files went back to where they came from. */
    private static void removeEmpty(Path folder) {
        if (!Files.isDirectory(folder)) return;
        try (Stream<Path> below = Files.walk(folder)) {
            for (Path path : below.sorted(Comparator.reverseOrder()).toList()) if (Files.isDirectory(path)) Files.delete(path);
        } catch (IOException used) {
            // A file that did not go back keeps its folder.
        }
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
