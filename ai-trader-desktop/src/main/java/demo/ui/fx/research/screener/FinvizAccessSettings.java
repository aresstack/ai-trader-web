package demo.ui.fx.research.screener;

import com.aresstack.aitrader.adapter.finviz.shared.FinvizAccess;
import com.aresstack.aitrader.application.port.AccessKeyVault;
import demo.ui.fx.connection.AccessKeys;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import demo.ui.fx.workspace.AtomicFiles;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The user's Finviz export access. The token lives in KeePass only, in the entry whose title
 * {@code screener/finviz-access.json} names next to the export address; the file never holds the
 * token. Empty by default: the screener then works with tables pasted from the browser. The token
 * only leaves the machine in requests to the export address.
 */
public final class FinvizAccessSettings {
    /** Title of the KeePass entry unless the user chose another one. */
    public static final String DEFAULT_ENTRY = "Finviz Elite";
    private static final String LOCATION = "https://elite.finviz.com";
    /** Every reader of the same file sees a saved change at once, e.g. the news feature. */
    private static final Map<Path, FinvizAccess> LOADED = new ConcurrentHashMap<>();

    private final Path file;
    private final Path key;
    private final AccessKeyVault vault;
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    /** The token in the KeePass database the login settings are paired with. */
    public FinvizAccessSettings(Path file) {
        this(file, AccessKeys.shared());
    }

    public FinvizAccessSettings(Path file, AccessKeyVault vault) {
        this.file = file;
        this.key = file.toAbsolutePath().normalize();
        this.vault = vault;
    }

    /** Reads KeePass on first use; call from a worker thread or after {@link #warmUp()}. */
    public synchronized FinvizAccess get() {
        return LOADED.computeIfAbsent(key, unused -> load());
    }

    /** Read the access in the background so that the first use on the UI thread does not wait for KeePass. */
    public void warmUp() {
        Thread thread = new Thread(this::get, "finviz-access");
        thread.setDaemon(true);
        thread.start();
    }

    /** Title of the KeePass entry that holds the token. */
    public synchronized String entry() {
        return document().path("keePassEntry").asText(DEFAULT_ENTRY);
    }

    /**
     * Store the export address and the entry's title in the file and the token in KeePass. An empty
     * token changes nothing in KeePass: the token is then read from the named entry, which may have
     * been created in KeePass by hand.
     *
     * @throws IllegalStateException with a message for the user when KeePass cannot store the token;
     *                               nothing is saved then
     */
    public synchronized void save(String exportAddress, String entry, String token) {
        String title = entry == null || entry.isBlank() ? DEFAULT_ENTRY : entry.strip();
        String secret = token == null ? "" : token.strip();
        if (!secret.isEmpty()) vault.store(title, LOCATION, secret);
        FinvizAccess address = new FinvizAccess(exportAddress, "");
        write(address.exportAddress(), title);
        LOADED.put(key, new FinvizAccess(address.exportAddress(), secret.isEmpty() ? vault.read(title).orElse("") : secret));
    }

    private void write(String exportAddress, String entry) {
        ObjectNode document = json.createObjectNode().put("exportAddress", exportAddress).put("keePassEntry", entry);
        try {
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, json.writeValueAsString(document));
            AtomicFiles.replace(temporary, file);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private JsonNode document() {
        if (!Files.exists(file)) return json.createObjectNode();
        try {
            return json.readTree(Files.readString(file));
        } catch (IOException | RuntimeException unreadable) {
            return json.createObjectNode();
        }
    }

    private FinvizAccess load() {
        JsonNode node = document();
        String address = node.path("exportAddress").asText("");
        String entry = node.path("keePassEntry").asText(DEFAULT_ENTRY);
        String legacy = node.path("token").asText("");
        if (node.has("token")) {
            // Earlier versions kept the token in this file. It moves to KeePass; the file is cleaned either way.
            if (!legacy.isBlank() && vault.read(entry).isEmpty()) {
                try {
                    vault.store(entry, LOCATION, legacy.strip());
                } catch (RuntimeException unavailable) {
                    // Without KeePass the token is not kept; it has to be entered again once KeePass is paired.
                }
            }
            write(new FinvizAccess(address, "").exportAddress(), entry);
        }
        return new FinvizAccess(address, vault.read(entry).orElse(""));
    }
}
