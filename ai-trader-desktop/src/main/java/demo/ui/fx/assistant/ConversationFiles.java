package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.advisors.AdvisorArchive;
import com.aresstack.aitrader.application.advisors.AdvisorMessage;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * The conversations with the advisors on this computer: one file per advisor in a folder, one line of JSON per
 * message, each new message added at the end. Nothing is ever rewritten, so a crash costs at most the line
 * that was being written, and a line that cannot be read is skipped.
 */
public final class ConversationFiles implements AdvisorArchive {
    private static final String ENDING = ".jsonl";
    private final Path folder;
    private final ObjectMapper json = new ObjectMapper();

    public ConversationFiles(Path folder) {
        this.folder = folder;
    }

    @Override public List<AdvisorMessage> stored() {
        List<AdvisorMessage> messages = new ArrayList<>();
        if (!Files.isDirectory(folder)) return messages;
        try (Stream<Path> files = Files.list(folder)) {
            for (Path file : files.filter(file -> file.getFileName().toString().endsWith(ENDING)).toList()) {
                String name = file.getFileName().toString();
                String advisorId = name.substring(0, name.length() - ENDING.length());
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    if (line.isBlank()) continue;
                    try {
                        JsonNode node = json.readTree(line);
                        messages.add(new AdvisorMessage(node.path("number").asLong(), advisorId,
                                "user".equals(node.path("speaker").asText()) ? AdvisorMessage.Speaker.USER
                                        : AdvisorMessage.Speaker.ADVISOR,
                                node.path("text").asText(), Instant.parse(node.path("time").asText())));
                    } catch (IOException | RuntimeException unreadable) {
                        // A line cut off by a crash; the rest of the conversation is still good.
                    }
                }
            }
        } catch (IOException | UncheckedIOException unreadable) {
            // What could be read so far is shown; the conversation goes on.
        }
        return messages;
    }

    @Override public synchronized void keep(AdvisorMessage message) {
        ObjectNode node = json.createObjectNode();
        node.put("number", message.number());
        node.put("time", message.time().toString());
        node.put("speaker", message.speaker() == AdvisorMessage.Speaker.USER ? "user" : "advisor");
        node.put("text", message.text());
        try {
            Files.createDirectories(folder);
            // The line break comes first: a line cut off by a crash then does not swallow the next one.
            Files.writeString(folder.resolve(message.advisorId() + ENDING), "\n" + json.writeValueAsString(node),
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
