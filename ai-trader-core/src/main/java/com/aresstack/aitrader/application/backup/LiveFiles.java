package com.aresstack.aitrader.application.backup;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Files below the data folder that are open while the program runs, such as a database, and therefore have to be
 * asked for a copy instead of being read. Everything else is simply copied, so only the owner of an open file has
 * to register here.
 */
public final class LiveFiles {
    public interface LiveFile {
        /** Writes a complete copy as of now. Called on a background thread. */
        void copyTo(Path target) throws IOException;

        /** A text that changes whenever the content does. */
        String fingerprint() throws IOException;
    }

    private final Map<String, LiveFile> files = new ConcurrentHashMap<>();

    /** @param path the file below the data folder, with forward slashes */
    public void add(String path, LiveFile file) {
        files.put(Objects.requireNonNull(path, "path"), Objects.requireNonNull(file, "file"));
    }

    public Optional<LiveFile> find(String path) {
        return Optional.ofNullable(files.get(path));
    }
}
