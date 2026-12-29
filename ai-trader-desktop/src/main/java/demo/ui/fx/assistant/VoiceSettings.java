package demo.ui.fx.assistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import demo.ui.fx.workspace.AtomicFiles;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Which voice the user chose for an advisor instead of the advisor's usual one: a speaker of a speech generator
 * such as {@code orpheus:Thomas}. Nothing chosen means the usual voice. Also how the user wants to talk with
 * the advisors on the phone. Reads and writes only its file.
 */
public final class VoiceSettings {
    private final Path file;
    private final Object io = new Object();
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public VoiceSettings(Path file) {
        this.file = file;
    }

    /** The voice chosen for the advisor; empty for the advisor's usual voice. */
    public String chosen(String advisorId) {
        return document().path("advisors").path(advisorId).asText("").strip();
    }

    /** Keeps the choice; an empty voice returns the advisor to its usual one. */
    public void choose(String advisorId, String voice) {
        synchronized (io) {
            ObjectNode document = document() instanceof ObjectNode stored ? stored : json.createObjectNode();
            ObjectNode advisors = document.path("advisors") instanceof ObjectNode known ? known
                    : document.putObject("advisors");
            if (voice == null || voice.isBlank()) advisors.remove(advisorId);
            else advisors.put(advisorId, voice.strip());
            write(document);
        }
    }

    /**
     * Whether the user wants to take turns with an advisor on the phone, a tone opening the microphone, instead
     * of the usual conversation in which the microphone stays open and the advisor can be interrupted.
     */
    public boolean takingTurns() {
        return "turns".equals(document().path("call").asText(""));
    }

    public void setTakingTurns(boolean on) {
        synchronized (io) {
            ObjectNode document = document() instanceof ObjectNode stored ? stored : json.createObjectNode();
            if (on) document.put("call", "turns");
            else document.remove("call");
            write(document);
        }
    }

    private void write(ObjectNode document) {
        try {
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, json.writeValueAsString(document));
            AtomicFiles.replace(temporary, file);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /**
     * What to ask the speech service for: the chosen voice first and the usual one behind it, so the usual one
     * speaks while the chosen generator is missing, loading or failing.
     */
    public static String spoken(String chosen, String usual) {
        String first = chosen == null ? "" : chosen.strip();
        String second = usual == null ? "" : usual.strip();
        if (first.isEmpty() || first.equals(second)) return second;
        return second.isEmpty() ? first : first + "," + second;
    }

    private JsonNode document() {
        if (!Files.exists(file)) return json.createObjectNode();
        try {
            return json.readTree(Files.readString(file));
        } catch (IOException | RuntimeException unreadable) {
            return json.createObjectNode();
        }
    }
}
