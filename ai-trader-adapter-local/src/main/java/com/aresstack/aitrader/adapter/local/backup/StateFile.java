package com.aresstack.aitrader.adapter.local.backup;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.backup.BackupException;
import com.aresstack.aitrader.application.backup.BackupPart;
import com.aresstack.aitrader.application.backup.BackupState;
import com.aresstack.aitrader.application.backup.LiveFiles;
import com.aresstack.aitrader.application.backup.PartContent;
import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * The file a state is kept in: a ZIP that every computer can open, with the user's files below {@code data/},
 * the settings from the Java preferences in {@code preferences.json} and a list of it all in {@code backup.json}.
 */
final class StateFile {
    private static final int FORMAT = 1;
    private static final String APPLICATION = "AiTrader";
    private static final String CONTENTS = "backup.json";
    private static final String PREFERENCES = "preferences.json";
    private static final String DATA = "data/";
    /** Nothing the user makes comes near this size; what does is named as left out instead of filling every state. */
    static final long LARGEST_FILE = 64L << 20;
    /** A database holds the work of years in one file and may be of any size. */
    private static final String DATABASE = ".mv.db";
    private static final int LARGEST_LIST = 64 << 20;

    /**
     * One file of a state.
     *
     * @param entry   its place in the ZIP
     * @param digest  of its content, to notice damage
     * @param version what tells whether the content is the same, where the digest cannot: a database's file differs
     *                after every start; otherwise empty
     */
    record Item(String entry, long bytes, Instant changed, String digest, String version) {
        String sameness() {
            return version == null || version.isEmpty() ? digest : version;
        }
    }

    /** What {@code backup.json} says. Kept in plain texts, so that a file of another program version can be read. */
    record Contents(int format, String application, Instant created, String reason, boolean demo, String installation,
                    String program, Map<String, String> summaries, List<Item> files, List<String> leftOut) {
        Contents {
            summaries = summaries == null ? Map.of() : summaries;
            files = files == null ? List.of() : List.copyOf(files);
            leftOut = leftOut == null ? List.of() : List.copyOf(leftOut);
        }
    }

    private StateFile() {
    }

    // ── Writing ───────────────────────────────────────────────

    /** Collects what there is now without writing it, for a comparison. */
    static Map<BackupPart, PartContent> present(Path home, LiveFiles live, Optional<ObjectNode> preferences) throws IOException {
        List<Item> items = new ArrayList<>();
        for (Map.Entry<String, Path> own : OwnData.below(home).entrySet()) {
            try {
                Path file = own.getValue();
                Optional<LiveFiles.LiveFile> open = live.find(own.getKey());
                if (open.isEmpty() && tooLarge(file)) continue;
                items.add(new Item(DATA + own.getKey(), Files.size(file), changed(file),
                        open.isPresent() ? "" : digest(file), open.isPresent() ? open.get().fingerprint() : ""));
            } catch (IOException unreadable) {
                // Not to be compared, so it counts as different.
            }
        }
        if (preferences.isPresent()) items.add(item(bytes(preferences.get()), Instant.now()));
        return parts(items, Map.of());
    }

    /**
     * Writes everything there is into a new file and reads it back, so that a state that is listed can be trusted.
     *
     * @param head     what is known before the files are read; its files and what was left out are filled in here
     * @param complete takes in files of any size, because this state is all that is left of what is replaced next
     */
    static Contents write(Path target, Contents head, Path home, LiveFiles live, Optional<ObjectNode> preferences, boolean complete)
            throws IOException {
        List<Item> items = new ArrayList<>();
        List<String> leftOut = new ArrayList<>();
        Contents contents;
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(target)), StandardCharsets.UTF_8)) {
            for (Map.Entry<String, Path> own : OwnData.below(home).entrySet()) {
                String path = own.getKey();
                Path file = own.getValue();
                Optional<LiveFiles.LiveFile> open = live.find(path);
                Path copy = null;
                try {
                    if (open.isEmpty() && !complete && tooLarge(file)) {
                        leftOut.add(path);
                        continue;
                    }
                    String version = "";
                    byte[] small = null;
                    if (open.isEmpty() && Files.size(file) <= LARGEST_FILE) {
                        // Read at once, so that the program can replace the file again after a moment.
                        small = Files.readAllBytes(file);
                    } else {
                        copy = Files.createTempFile("aitrader-", ".copy");
                        if (open.isPresent()) {
                            version = open.get().fingerprint();
                            open.get().copyTo(copy);
                        } else {
                            Files.copy(file, copy, StandardCopyOption.REPLACE_EXISTING);
                        }
                    }
                    Instant changed = changed(file);
                    items.add(add(zip, DATA + path, changed, small, copy, version));
                } catch (NoSuchFileException gone) {
                    // Deleted since the folder was read.
                } catch (Unwritable full) {
                    throw full.getCause();
                } catch (IOException unreadable) {
                    leftOut.add(path);
                } finally {
                    if (copy != null) Files.deleteIfExists(copy);
                }
            }
            if (preferences.isPresent()) {
                byte[] values = bytes(preferences.get());
                Item item = item(values, head.created());
                put(zip, PREFERENCES, head.created(), values);
                items.add(item);
            }
            contents = new Contents(FORMAT, APPLICATION, head.created(), head.reason(), head.demo(), head.installation(),
                    head.program(), head.summaries(), items, leftOut);
            put(zip, CONTENTS, head.created(), VersionedJsonFile.mapper().writeValueAsBytes(contents));
        }
        check(target, contents);
        return contents;
    }

    private static boolean tooLarge(Path file) throws IOException {
        return !file.toString().endsWith(DATABASE) && Files.size(file) > LARGEST_FILE;
    }

    private static Item add(ZipOutputStream zip, String entry, Instant changed, byte[] small, Path copy, String version) throws Unwritable, IOException {
        if (copy == null) {
            try {
                put(zip, entry, changed, small);
            } catch (IOException full) {
                throw new Unwritable(full);
            }
            return new Item(entry, small.length, changed, digest(small), version);
        }
        MessageDigest digest = sha256();
        long bytes = 0;
        try (InputStream in = Files.newInputStream(copy)) {
            byte[] block = new byte[1 << 16];
            try {
                zip.putNextEntry(entry(entry, changed));
                for (int read; (read = in.read(block)) > 0; bytes += read) {
                    digest.update(block, 0, read);
                    zip.write(block, 0, read);
                }
                zip.closeEntry();
            } catch (IOException full) {
                throw new Unwritable(full);
            }
        }
        return new Item(entry, bytes, changed, HexFormat.of().formatHex(digest.digest()), version);
    }

    /** The state's own file cannot be written, unlike a single file that cannot be read. */
    private static final class Unwritable extends Exception {
        Unwritable(IOException cause) {
            super(cause);
        }

        @Override public synchronized IOException getCause() {
            return (IOException) super.getCause();
        }
    }

    private static void put(ZipOutputStream zip, String entry, Instant changed, byte[] content) throws IOException {
        zip.putNextEntry(entry(entry, changed));
        zip.write(content);
        zip.closeEntry();
    }

    private static ZipEntry entry(String name, Instant changed) {
        ZipEntry entry = new ZipEntry(name);
        entry.setLastModifiedTime(FileTime.from(changed));
        return entry;
    }

    private static Item item(byte[] preferences, Instant now) {
        return new Item(PREFERENCES, preferences.length, now, digest(preferences), "");
    }

    private static byte[] bytes(ObjectNode preferences) throws IOException {
        return VersionedJsonFile.mapper().writeValueAsBytes(preferences);
    }

    private static Instant changed(Path file) throws IOException {
        return Files.getLastModifiedTime(file).toInstant();
    }

    // ── Reading ───────────────────────────────────────────────

    /** @throws BackupException with a sentence for the user when the file is no state or cannot be read */
    static Contents read(Path file) {
        try (ZipFile zip = new ZipFile(file.toFile(), StandardCharsets.UTF_8)) {
            return contents(zip);
        } catch (NoSuchFileException | java.io.FileNotFoundException gone) {
            throw new BackupException("Die Datei gibt es nicht mehr.", gone);
        } catch (ZipException other) {
            throw noState(other);
        } catch (IOException unreadable) {
            throw new BackupException("Die Datei lässt sich nicht lesen. " + reason(unreadable), unreadable);
        }
    }

    private static Contents contents(ZipFile zip) throws IOException {
        ZipEntry list = zip.getEntry(CONTENTS);
        if (list == null) throw noState(null);
        byte[] text;
        try (InputStream in = zip.getInputStream(list)) {
            text = in.readNBytes(LARGEST_LIST);
        }
        Contents contents;
        try {
            JsonNode tree = VersionedJsonFile.mapper().readTree(text);
            if (tree == null || !APPLICATION.equals(tree.path("application").asText())) throw noState(null);
            if (tree.path("format").asInt() > FORMAT) {
                throw new BackupException("Diese Sicherung stammt aus einer neueren Programmversion. Aktualisiere zuerst das Programm.");
            }
            contents = VersionedJsonFile.mapper().readerFor(Contents.class)
                    .without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(tree);
        } catch (JacksonException damaged) {
            throw new BackupException("Die Sicherung ist beschädigt und lässt sich nicht lesen.", damaged);
        }
        if (contents.created() == null) throw noState(null);
        return contents;
    }

    private static BackupException noState(Exception cause) {
        return new BackupException("Diese Datei ist keine Sicherung aus diesem Programm.", cause);
    }

    /** What is in it by kind, as this version of the program sorts it; what it would not accept is not counted. */
    static Map<BackupPart, PartContent> parts(Contents contents) {
        return parts(contents.files(), contents.summaries());
    }

    private static Map<BackupPart, PartContent> parts(List<Item> items, Map<String, String> summaries) {
        Map<BackupPart, Map<String, Item>> sorted = new EnumMap<>(BackupPart.class);
        for (Item item : items) {
            partOf(item.entry()).ifPresent(part -> sorted.computeIfAbsent(part, any -> new TreeMap<>()).put(item.entry(), item));
        }
        Map<BackupPart, PartContent> parts = new EnumMap<>(BackupPart.class);
        sorted.forEach((part, files) -> {
            MessageDigest all = sha256();
            long bytes = 0;
            Instant changed = Instant.EPOCH;
            for (Item item : files.values()) {
                all.update((item.entry() + "\n" + item.sameness() + "\n").getBytes(StandardCharsets.UTF_8));
                bytes += item.bytes();
                // The preferences do not know when they were changed.
                if (!item.entry().equals(PREFERENCES) && item.changed().isAfter(changed)) changed = item.changed();
            }
            parts.put(part, new PartContent(files.size(), bytes, changed, summaries.getOrDefault(part.name(), ""),
                    HexFormat.of().formatHex(all.digest())));
        });
        return parts;
    }

    private static Optional<BackupPart> partOf(String entry) {
        if (entry == null) return Optional.empty();
        if (entry.equals(PREFERENCES)) return Optional.of(BackupPart.SETTINGS);
        return entry.startsWith(DATA) ? OwnData.partOf(entry.substring(DATA.length())) : Optional.empty();
    }

    static BackupState.Reason reason(Contents contents) {
        for (BackupState.Reason reason : BackupState.Reason.values()) if (reason.name().equals(contents.reason())) return reason;
        return BackupState.Reason.ASKED;
    }

    /** Reads every file of a state and compares it with what the list says. */
    static void check(Path file) {
        try {
            check(file, read(file));
        } catch (IOException damaged) {
            throw new BackupException("Die Sicherung ist beschädigt und lässt sich nicht zurückholen.", damaged);
        }
    }

    private static void check(Path file, Contents contents) throws IOException {
        try (ZipFile zip = new ZipFile(file.toFile(), StandardCharsets.UTF_8)) {
            for (Item item : contents.files()) copy(zip, item, OutputStream.nullOutputStream());
        }
    }

    /**
     * Unpacks the files of these parts into a folder.
     *
     * @return the unpacked files by their path below the data folder
     */
    static Map<String, Path> unpack(Path file, Set<BackupPart> parts, Path target) throws IOException {
        Map<String, Path> unpacked = new LinkedHashMap<>();
        try (ZipFile zip = new ZipFile(file.toFile(), StandardCharsets.UTF_8)) {
            for (Item item : of(contents(zip).files(), parts)) {
                if (item.entry().equals(PREFERENCES)) continue;
                String path = item.entry().substring(DATA.length());
                Path place = target.resolve(path);
                Files.createDirectories(place.getParent());
                try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(place))) {
                    copy(zip, item, out);
                }
                Files.setLastModifiedTime(place, FileTime.from(item.changed()));
                unpacked.put(path, place);
            }
        }
        return unpacked;
    }

    /** The settings from the Java preferences, unless the state was made without them. */
    static Optional<JsonNode> preferences(Path file) throws IOException {
        try (ZipFile zip = new ZipFile(file.toFile(), StandardCharsets.UTF_8)) {
            for (Item item : contents(zip).files()) {
                if (!item.entry().equals(PREFERENCES)) continue;
                var values = new java.io.ByteArrayOutputStream();
                copy(zip, item, values);
                return Optional.of(VersionedJsonFile.mapper().readTree(values.toByteArray()));
            }
        }
        return Optional.empty();
    }

    /** How much room the files of these parts need once they are unpacked. */
    static long room(Contents contents, Set<BackupPart> parts) {
        return of(contents.files(), parts).stream().mapToLong(Item::bytes).sum();
    }

    private static Collection<Item> of(List<Item> items, Set<BackupPart> parts) {
        // By entry: a list that names a file twice must not write it twice.
        Map<String, Item> chosen = new LinkedHashMap<>();
        for (Item item : items) if (partOf(item.entry()).filter(parts::contains).isPresent()) chosen.put(item.entry(), item);
        return chosen.values();
    }

    private static void copy(ZipFile zip, Item item, OutputStream out) throws IOException {
        ZipEntry entry = zip.getEntry(item.entry());
        if (entry == null) throw new ZipException(item.entry() + " fehlt");
        MessageDigest digest = sha256();
        long left = item.bytes();
        try (InputStream in = zip.getInputStream(entry)) {
            byte[] block = new byte[1 << 16];
            for (int read; (read = in.read(block)) > 0; ) {
                left -= read;
                // Never more than announced, whatever is packed into the file.
                if (left < 0) break;
                digest.update(block, 0, read);
                out.write(block, 0, read);
            }
        }
        if (left != 0 || !HexFormat.of().formatHex(digest.digest()).equals(item.digest())) throw new ZipException(item.entry() + " ist beschädigt");
    }

    private static String digest(byte[] content) {
        return HexFormat.of().formatHex(sha256().digest(content));
    }

    private static String digest(Path file) throws IOException {
        MessageDigest digest = sha256();
        try (InputStream in = new DigestInputStream(Files.newInputStream(file), digest)) {
            in.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /** Why reading or writing did not work, in words that tell the user what to do. */
    static String reason(IOException failure) {
        String message = failure.getMessage() == null ? "" : failure.getMessage();
        String lower = message.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("no space") || lower.contains("not enough space") || lower.contains("speicherplatz")) return "Der Datenträger ist voll.";
        if (failure instanceof java.nio.file.AccessDeniedException) return "Dort darf das Programm nicht schreiben.";
        if (failure instanceof NoSuchFileException || failure instanceof java.nio.file.NotDirectoryException) return "Der Ordner ist nicht erreichbar.";
        return message.isBlank() ? "" : "Grund: " + message;
    }
}
