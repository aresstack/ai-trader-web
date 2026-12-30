package demo.ui.fx.research.news;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import demo.ui.fx.workspace.AtomicFiles;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Which outside providers of context for US companies are asked, and where the user's Argos runs, stored in
 * {@code context.json}. Access keys are not in this file: they live in KeePass under the provider's name.
 */
public final class ContextSettings {
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private final Path file;
    private final Map<String, Boolean> enabled = new LinkedHashMap<>();
    private String argos = "";

    ContextSettings(Path file) {
        this.file = file;
        if (file == null || !Files.isRegularFile(file)) return;
        try {
            JsonNode root = json.readTree(file.toFile());
            root.path("providers").fields().forEachRemaining(entry -> enabled.put(entry.getKey(), entry.getValue().asBoolean()));
            argos = root.path("argos").asText("");
        } catch (IOException | RuntimeException damaged) {
            // Start with the defaults; the next change writes a fresh file.
        }
    }

    /** Every provider is asked until the user switches it off; one that needs a key stays silent without it. */
    public synchronized boolean enabled(String provider) {
        return enabled.getOrDefault(provider, true);
    }

    /** Address of the user's Argos, e.g. {@code http://127.0.0.1:8085/}; empty when none is set up. */
    public synchronized String argos() {
        return argos;
    }

    /** Switches one provider on or off; everything else stays. */
    public synchronized void enable(String provider, boolean on) {
        Map<String, Boolean> choice = new LinkedHashMap<>(enabled);
        choice.put(provider, on);
        save(choice, argos);
    }

    /**
     * Sets the address of the user's Argos; everything else stays.
     *
     * @throws IllegalArgumentException when it is neither empty nor an http(s) address
     */
    public synchronized void setArgos(String address) {
        save(new LinkedHashMap<>(enabled), address);
    }

    /** @throws IllegalArgumentException when the Argos address is neither empty nor an http(s) address */
    public synchronized void save(Map<String, Boolean> providers, String argosAddress) {
        String address = argosAddress == null ? "" : argosAddress.strip();
        if (!address.isEmpty() && !address.matches("(?i)https?://[^\\s/]+(/\\S*)?")) {
            throw new IllegalArgumentException("Die Adresse von Argos muss mit http:// oder https:// beginnen.");
        }
        enabled.clear();
        enabled.putAll(providers);
        argos = address;
        if (file == null) return;
        try {
            ObjectNode root = json.createObjectNode();
            root.put("schema", 1);
            ObjectNode values = root.putObject("providers");
            enabled.forEach(values::put);
            root.put("argos", argos);
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            json.writeValue(temporary.toFile(), root);
            AtomicFiles.replace(temporary, file);
        } catch (IOException failure) {
            java.util.logging.Logger.getLogger(ContextSettings.class.getName()).warning("Auswahl der Datenanbieter konnte nicht gespeichert werden.");
        }
    }
}
