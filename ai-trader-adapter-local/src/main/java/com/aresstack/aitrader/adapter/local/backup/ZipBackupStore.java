package com.aresstack.aitrader.adapter.local.backup;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.backup.BackupException;
import com.aresstack.aitrader.application.backup.BackupPart;
import com.aresstack.aitrader.application.backup.BackupSettings;
import com.aresstack.aitrader.application.backup.BackupState;
import com.aresstack.aitrader.application.backup.BackupStore;
import com.aresstack.aitrader.application.backup.LiveFiles;
import com.aresstack.aitrader.application.backup.PartContent;
import com.aresstack.aitrader.application.backup.RestoreResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.prefs.BackingStoreException;

/**
 * Keeps states as ZIP files with the day and time in their names, e.g. {@code AiTrader 2026-03-16 09.12.zip}, in
 * a folder of the user's choice. Where that is and whether there is a daily state is written into the data folder
 * and never becomes part of a state, since it only fits this computer.
 */
public final class ZipBackupStore implements BackupStore {
    static final String DEFAULT_FOLDER = "backup";
    static final String SETTINGS_FILE = "backup.json";
    private static final String UNFINISHED = ".part";
    private static final Logger LOG = Logger.getLogger(ZipBackupStore.class.getName());
    private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm");
    private static final DateTimeFormatter SECOND = DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss");
    /** The names states get here. Any other file, such as the one for a move or one the user renamed, is the user's. */
    private static final Pattern NAMED_HERE = Pattern.compile("AiTrader(-Demo)? \\d{4}-\\d{2}-\\d{2} \\d{2}\\.\\d{2}(\\.\\d{2})?( \\(\\d+\\))?\\.zip");
    /** An unfinished file of this age belongs to nobody who still writes it. */
    private static final Duration ABANDONED = Duration.ofDays(1);

    private final Path home;
    private final boolean demo;
    private final String program;
    private final LiveFiles live;
    private final Optional<PreferencesCopy> preferences;
    private final PreparedRestore prepared;
    private final VersionedJsonFile settingsFile;
    private final ZoneId zone;
    /** States read before, by file; one that is unchanged since is not read again. */
    private final Map<Path, Known> known = new HashMap<>();
    private RestoreResult restored;

    private record Known(long size, Instant changed, Optional<BackupState> state) {
    }

    /**
     * @param home        the data folder
     * @param demo        whether it is the one of the demo mode, whose states do not mix with the real ones
     * @param preferences the settings kept outside the data folder; empty leaves them out
     * @param live        the files that are open while the program runs
     * @param program     the program's version, noted in every state
     */
    public ZipBackupStore(Path home, boolean demo, Optional<PreferencesCopy> preferences, LiveFiles live, String program, ZoneId zone) {
        this.home = home.toAbsolutePath().normalize();
        this.demo = demo;
        this.preferences = Objects.requireNonNull(preferences, "preferences");
        this.live = Objects.requireNonNull(live, "live");
        this.program = Objects.requireNonNull(program, "program");
        this.zone = Objects.requireNonNull(zone, "zone");
        prepared = new PreparedRestore(this.home, preferences);
        settingsFile = new VersionedJsonFile(this.home.resolve(SETTINGS_FILE), 1, "backup/1", null);
    }

    // ── Settings ──────────────────────────────────────────────

    @Override public synchronized BackupSettings settings() {
        JsonNode data = settingsFile.read().orElse(null);
        if (data == null) return new BackupSettings(true, standardFolder());
        String chosen = data.path("folder").asText("");
        try {
            return new BackupSettings(data.path("daily").asBoolean(true), chosen.isBlank() ? standardFolder() : Path.of(chosen));
        } catch (InvalidPathException damaged) {
            return new BackupSettings(data.path("daily").asBoolean(true), standardFolder());
        }
    }

    @Override public synchronized void save(BackupSettings settings) {
        settingsFile.update(data -> {
            ObjectNode changed = data.deepCopy();
            changed.put("daily", settings.daily());
            // The usual folder is not written down, so that it moves along with the data folder.
            changed.put("folder", settings.folder().equals(standardFolder()) ? "" : settings.folder().toAbsolutePath().toString());
            return changed;
        });
    }

    private Path standardFolder() {
        return home.resolve(DEFAULT_FOLDER);
    }

    /** Tells the states of this computer from those of another one that uses the same folder. */
    private String installation() {
        String own = settingsFile.read().map(data -> data.path("installation").asText("")).orElse("");
        if (!own.isEmpty()) return own;
        String created = UUID.randomUUID().toString();
        settingsFile.update(data -> ((ObjectNode) data.deepCopy()).put("installation", created));
        return created;
    }

    // ── States ────────────────────────────────────────────────

    @Override public synchronized Map<BackupPart, PartContent> present() {
        try {
            return StateFile.present(home, live, values());
        } catch (IOException unreadable) {
            throw new BackupException("Deine Daten lassen sich gerade nicht lesen. " + StateFile.reason(unreadable), unreadable);
        }
    }

    @Override public synchronized List<BackupState> states() {
        Path folder = settings().folder();
        if (!Files.isDirectory(folder)) {
            if (folder.equals(standardFolder())) return List.of();
            throw new BackupException("Der Ordner für die Sicherungen ist nicht erreichbar: " + folder);
        }
        List<BackupState> states = new ArrayList<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, name() + " *.zip")) {
            for (Path file : files) if (NAMED_HERE.matcher(file.getFileName().toString()).matches()) state(file).ifPresent(states::add);
        } catch (IOException | java.nio.file.DirectoryIteratorException unreadable) {
            throw new BackupException("Der Ordner für die Sicherungen lässt sich nicht lesen: " + folder, unreadable);
        }
        states.sort(Comparator.comparing(BackupState::created).reversed());
        return states;
    }

    private Optional<BackupState> state(Path file) {
        try {
            BasicFileAttributes now = Files.readAttributes(file, BasicFileAttributes.class);
            Known before = known.get(file);
            if (before != null && before.size() == now.size() && before.changed().equals(now.lastModifiedTime().toInstant())) return before.state();
            Optional<BackupState> state;
            try {
                state = Optional.of(read(file));
            } catch (BackupException other) {
                LOG.log(Level.INFO, "No state: " + file.getFileName(), other);
                state = Optional.empty();
            }
            known.put(file, new Known(now.size(), now.lastModifiedTime().toInstant(), state));
            return state;
        } catch (IOException gone) {
            return Optional.empty();
        }
    }

    @Override public synchronized BackupState read(Path file) {
        StateFile.Contents contents = StateFile.read(file);
        if (contents.demo() != demo) {
            throw new BackupException(contents.demo() ? "Diese Sicherung stammt aus dem Demo-Modus und enthält nur erfundene Daten."
                    : "Diese Sicherung enthält deine echten Daten. Im Demo-Modus lässt sie sich nicht zurückholen.");
        }
        return state(file, contents);
    }

    private BackupState state(Path file, StateFile.Contents contents) {
        long size;
        try {
            size = Files.size(file);
        } catch (IOException unknown) {
            size = 0;
        }
        return new BackupState(file, contents.created(), StateFile.reason(contents), installation().equals(contents.installation()),
                size, StateFile.parts(contents), contents.leftOut());
    }

    @Override public synchronized BackupState write(BackupState.Reason reason, Instant now, Map<BackupPart, String> summaries) {
        return write(settings().folder(), reason, now, summaries);
    }

    private BackupState write(Path folder, BackupState.Reason reason, Instant now, Map<BackupPart, String> summaries) {
        Path working = null;
        try {
            if (folder.equals(standardFolder())) Files.createDirectories(folder);
            // A folder of the user's choice that is missing belongs to a drive that is not connected.
            else if (!Files.isDirectory(folder)) throw new BackupException("Der Ordner für die Sicherungen ist nicht erreichbar: " + folder);
            clearUnfinished(folder, now);
            Map<String, String> words = new HashMap<>();
            new EnumMap<>(summaries.isEmpty() ? Map.of(BackupPart.SETTINGS, "") : summaries).forEach((part, text) -> words.put(part.name(), text));
            working = working(free(folder, now));
            StateFile.Contents contents = StateFile.write(working, new StateFile.Contents(0, "", now, reason.name(), demo, installation(),
                    program, words, List.of(), List.of()), home, live, values(), reason == BackupState.Reason.BEFORE_RESTORE);
            // Another computer that uses the folder may have taken the name meanwhile.
            Path target = free(folder, now);
            replace(working, target);
            if (!contents.leftOut().isEmpty()) LOG.warning("Not in the state " + target.getFileName() + ": " + contents.leftOut());
            return state(target, contents);
        } catch (IOException failure) {
            throw new BackupException("Die Sicherung ließ sich nicht anlegen. " + StateFile.reason(failure), failure);
        } finally {
            if (working != null) {
                try {
                    Files.deleteIfExists(working);
                } catch (IOException left) {
                    LOG.log(Level.FINE, "Left behind: " + working, left);
                }
            }
        }
    }

    /**
     * What a computer that was switched off while a state was written left behind. A younger file may be in the
     * making right now, on another computer that uses the same folder.
     */
    private void clearUnfinished(Path folder, Instant now) throws IOException {
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, name() + " *" + UNFINISHED)) {
            for (Path file : files) {
                try {
                    if (Files.getLastModifiedTime(file).toInstant().isBefore(now.minus(ABANDONED))) Files.deleteIfExists(file);
                } catch (IOException held) {
                    LOG.log(Level.FINE, "Left behind: " + file, held);
                }
            }
        }
    }

    /** A file is written under a name no other computer uses, and gets its own when it is complete. */
    private static Path working(Path target) {
        return target.resolveSibling(target.getFileName() + "." + UUID.randomUUID().toString().substring(0, 8) + UNFINISHED);
    }

    private Optional<ObjectNode> values() throws IOException {
        if (preferences.isEmpty()) return Optional.empty();
        try {
            return Optional.of(preferences.get().read());
        } catch (BackingStoreException unreadable) {
            throw new IOException("Die Einstellungen des Programms lassen sich nicht lesen.", unreadable);
        }
    }

    private String name() {
        return demo ? "AiTrader-Demo" : "AiTrader";
    }

    private Path free(Path folder, Instant now) {
        Path file = folder.resolve(name() + " " + MINUTE.format(now.atZone(zone)) + ".zip");
        if (Files.exists(file)) file = folder.resolve(name() + " " + SECOND.format(now.atZone(zone)) + ".zip");
        for (int number = 2; Files.exists(file); number++) {
            file = folder.resolve(name() + " " + SECOND.format(now.atZone(zone)) + " (" + number + ").zip");
        }
        return file;
    }

    @Override public synchronized void delete(BackupState state) {
        try {
            Files.deleteIfExists(state.file());
            known.remove(state.file());
        } catch (IOException held) {
            // One state too many does no harm; the next time it goes.
            LOG.log(Level.INFO, "Not deleted: " + state.file().getFileName(), held);
        }
    }

    @Override public synchronized void copyInto(BackupState state, Path folder) {
        String name = state.file().getFileName().toString();
        Path target = folder.resolve(name);
        try {
            for (int number = 2; Files.exists(target); number++) {
                if (Files.mismatch(state.file(), target) < 0) return;
                target = folder.resolve(name.replaceFirst("\\.zip$", "") + " (" + number + ").zip");
            }
        } catch (IOException unreadable) {
            throw new BackupException("Die Sicherungen im neuen Ordner lassen sich nicht lesen. " + StateFile.reason(unreadable), unreadable);
        }
        copy(state, target);
    }

    @Override public synchronized void copy(BackupState state, Path target) {
        Path working = working(target);
        try {
            Files.copy(state.file(), working, StandardCopyOption.REPLACE_EXISTING);
            replace(working, target);
        } catch (IOException failure) {
            try {
                Files.deleteIfExists(working);
            } catch (IOException left) {
                failure.addSuppressed(left);
            }
            throw new BackupException("Die Sicherung ließ sich nicht dorthin kopieren. " + StateFile.reason(failure), failure);
        }
    }

    private static void replace(Path working, Path target) throws IOException {
        try {
            Files.move(working, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(working, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    // ── Bringing back ─────────────────────────────────────────

    @Override public synchronized void prepareRestore(BackupState state, Set<BackupPart> parts) {
        read(state.file());
        prepared.prepare(state.file(), parts);
    }

    /**
     * Brings back what was prepared before the last end of the program. Has to be called at the very start,
     * before anything reads the data folder or the settings.
     *
     * @param patience how long to wait for the former run of the program to end
     */
    public synchronized Optional<RestoreResult> restorePrepared(Clock clock, Duration patience) {
        restored = prepared.apply(() -> before(clock.instant()), patience).orElse(null);
        return restored();
    }

    private BackupState before(Instant now) {
        try {
            return write(settings().folder(), BackupState.Reason.BEFORE_RESTORE, now, Map.of());
        } catch (BackupException unreachable) {
            if (settings().folder().equals(standardFolder())) throw unreachable;
            return write(standardFolder(), BackupState.Reason.BEFORE_RESTORE, now, Map.of());
        }
    }

    @Override public synchronized Optional<RestoreResult> restored() {
        return Optional.ofNullable(restored);
    }
}
