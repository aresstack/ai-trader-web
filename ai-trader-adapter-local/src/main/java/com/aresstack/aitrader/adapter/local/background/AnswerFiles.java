package com.aresstack.aitrader.adapter.local.background;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.background.BackgroundModel.Kept;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Keeps answers of language models, one small file each, so that nothing is paid for twice. A file that cannot be
 * read or written only means that the question is asked again. Old files are removed when the shelf is opened.
 */
public final class AnswerFiles implements BackgroundModel.Shelf {
    private static final Duration KEPT = Duration.ofDays(60);

    private final Path folder;

    public AnswerFiles(Path folder) {
        this.folder = folder;
        clearOut();
    }

    @Override public Optional<Kept> find(String question) {
        Path file = file(question);
        if (!Files.isRegularFile(file)) return Optional.empty();
        try {
            JsonNode kept = VersionedJsonFile.mapper().readTree(file.toFile());
            String text = kept.path("text").asText();
            return text.isEmpty() ? Optional.empty() : Optional.of(new Kept(text, kept.path("model").asText(), Instant.parse(kept.path("at").asText())));
        } catch (IOException | RuntimeException damaged) {
            return Optional.empty();
        }
    }

    @Override public void keep(String question, Kept answer) {
        try {
            Files.createDirectories(folder);
            Path temporary = Files.createTempFile(folder, "answer", ".tmp");
            VersionedJsonFile.mapper().writeValue(temporary.toFile(), VersionedJsonFile.mapper().createObjectNode()
                    .put("at", answer.at().toString()).put("model", answer.model()).put("text", answer.text()));
            Files.move(temporary, file(question), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException unwritable) {
            // The answer is there all the same; only the next time it costs again.
        }
    }

    private Path file(String question) {
        return folder.resolve(question + ".json");
    }

    private void clearOut() {
        if (!Files.isDirectory(folder)) return;
        Instant oldest = Instant.now().minus(KEPT);
        List<Path> files;
        try (Stream<Path> all = Files.list(folder)) {
            files = all.toList();
        } catch (IOException unreadable) {
            return;
        }
        for (Path file : files) {
            try {
                if (Files.getLastModifiedTime(file).toInstant().isBefore(oldest)) Files.deleteIfExists(file);
            } catch (IOException busy) {
                // Next time.
            }
        }
    }
}
