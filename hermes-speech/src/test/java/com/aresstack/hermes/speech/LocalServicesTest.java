package com.aresstack.hermes.speech;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ollama and Hugging Face as small servers on a loopback port that answer what the real ones answer. */
class LocalServicesTest {
    @TempDir Path folder;
    private HttpServer server;
    private String origin;
    private final List<String> asked = new ArrayList<>();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        origin = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private void answer(String path, String body) {
        server.createContext(path, exchange -> {
            asked.add(exchange.getRequestURI() + " " + new String(exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
    }

    @Test
    void ollamaListsAModelWithoutATagAsLatest() {
        String tags = "{\"models\":[{\"name\":\"hf.co/someone/Orpheus-GGUF:latest\",\"model\":\"hf.co/someone/Orpheus-GGUF:latest\"}]}";

        assertTrue(Ollama.listed(tags, "hf.co/someone/orpheus-gguf"));
        assertTrue(Ollama.listed(tags, "hf.co/someone/Orpheus-GGUF:latest"));
        assertFalse(Ollama.listed(tags, "hf.co/someone/Orpheus"));
        assertFalse(Ollama.listed("{}", "anything"));
    }

    @Test
    void aPullReportsTheSumOfItsLayersAndEndsWithSuccess() throws Exception {
        answer("/api/pull", """
                {"status":"pulling manifest"}
                {"status":"pulling aaa","digest":"sha256:aaa","total":2000,"completed":500}
                {"status":"pulling bbb","digest":"sha256:bbb","total":100,"completed":100}
                {"status":"pulling aaa","digest":"sha256:aaa","total":2000,"completed":2000}
                {"status":"success"}
                """);
        server.start();
        List<String> progress = new ArrayList<>();

        new Ollama(origin).pull("hf.co/someone/Orpheus-GGUF", (done, total) -> progress.add(done + "/" + total), () -> false);

        assertEquals(List.of("500/2000", "600/2100", "2100/2100"), progress);
        assertTrue(asked.get(0).contains("\"model\":\"hf.co/someone/Orpheus-GGUF\""), asked.get(0));
    }

    @Test
    void aPullThatOllamaRefusesOrThatIsStoppedFails() {
        answer("/api/pull", "{\"status\":\"pulling manifest\"}\n{\"error\":\"pull model manifest: file does not exist\"}\n");
        server.start();
        Ollama ollama = new Ollama(origin + "/");

        IOException refused = assertThrows(IOException.class, () -> ollama.pull("x", (done, total) -> { }, () -> false));
        assertEquals("pull model manifest: file does not exist", refused.getMessage());
        IOException stopped = assertThrows(IOException.class, () -> ollama.pull("x", (done, total) -> { }, () -> true));
        assertEquals("abgebrochen", stopped.getMessage());
    }

    @Test
    void whatTheModelWritesArrivesInOnePieceAndThePromptGoesOutUntouched() throws Exception {
        answer("/api/generate", """
                {"response":"<custom_token_10>","done":false}
                {"response":"<custom_token_4107>","done":false}
                {"response":"","done":true}
                """);
        server.start();

        String written = new Ollama(origin).write("orpheus", "<|audio|>thomas: Hallo.<|eot_id|><custom_token_4>", 300);

        assertEquals("<custom_token_10><custom_token_4107>", written);
        assertTrue(asked.get(0).contains("\"raw\":true"), asked.get(0));
        assertTrue(asked.get(0).contains("\"num_predict\":300"), asked.get(0));
    }

    @Test
    void aModelsFilesAreListedWithTheirRealSizesAndFetchedIntoItsFolder() throws Exception {
        answer("/api/models/Qwen/Tiny/tree/main", """
                [{"type":"directory","path":"speech_tokenizer","size":0},
                 {"type":"file","path":"config.json","size":7},
                 {"type":"file","path":"speech_tokenizer/model.safetensors","size":130,"lfs":{"size":11}}]
                """);
        answer("/Qwen/Tiny/resolve/main/config.json", "{\"a\":1}");
        answer("/Qwen/Tiny/resolve/main/speech_tokenizer/model.safetensors", "safetensors");
        server.start();
        HuggingFace huggingFace = new HuggingFace(origin);

        List<HuggingFace.Entry> entries = huggingFace.files("Qwen/Tiny");
        Downloads downloads = new Downloads();
        boolean fetched = downloads.fetchNow("Qwen-Modell", huggingFace.downloads("Qwen/Tiny", entries, folder),
                HuggingFace.size(entries));

        assertEquals(List.of(new HuggingFace.Entry("config.json", 7),
                new HuggingFace.Entry("speech_tokenizer/model.safetensors", 11)), entries);
        assertTrue(fetched, downloads.describe());
        assertEquals("safetensors", Files.readString(folder.resolve("speech_tokenizer").resolve("model.safetensors")));
        assertEquals(new Downloads.State(18, 18, null, true), downloads.state("Qwen-Modell"));
    }

    @Test
    void aFileThatWouldLeaveTheModelFolderIsRefused() {
        HuggingFace huggingFace = new HuggingFace(origin);

        assertThrows(IOException.class, () -> huggingFace.downloads("Qwen/Tiny",
                List.of(new HuggingFace.Entry("../../autostart.bat", 1)), folder));
        assertThrows(IOException.class, () -> HuggingFace.entries("<html>not json</html>"));
    }

    @Test
    void aCancelledDownloadStopsAndCanBeStartedAgain() throws Exception {
        answer("/big", "x".repeat(300_000));
        server.start();
        Downloads downloads = new Downloads();
        List<Downloads.File> files = List.of(new Downloads.File(java.net.URI.create(origin + "/big"), folder.resolve("big")));
        downloads.cancel("Modell");

        // fetchNow clears an old cancel mark: the user asked again.
        assertTrue(downloads.fetchNow("Modell", files));
        assertFalse(downloads.cancelled("Modell"));
        assertEquals(300_000, Files.size(folder.resolve("big")));
    }

    @Test
    void qwenIsOnlyThereOnceRuntimeAndWholeModelAre() throws Exception {
        QwenVoice qwen = new QwenVoice(folder, "Qwen/Qwen3-TTS-12Hz-0.6B-CustomVoice", "de", new Downloads());

        assertFalse(qwen.installed());
        assertFalse(qwen.ready());
        assertEquals("etwa 3 GB", qwen.offer().graphicsMemory());
        assertEquals("Serena", Generator.speaker(qwen, null));
        assertEquals("Ono_Anna", Generator.speaker(qwen, "ono_anna"));
        assertThrows(IllegalArgumentException.class, () -> Generator.speaker(qwen, "Thomas"));
        assertThrows(IllegalArgumentException.class,
                () -> new QwenVoice(folder, "../../etwas", "de", new Downloads()));
        assertEquals("nicht auf dem Rechner", qwen.describe());
        qwen.close();
    }

    @Test
    void orpheusIsNotThereWithoutItsDecoderAndWithoutOllama() {
        OrpheusVoice orpheus = new OrpheusVoice(folder, origin, "hf.co/someone/Orpheus-Q8_0-GGUF", new Downloads());

        assertFalse(orpheus.installed());
        assertEquals("etwa 5 GB", orpheus.offer().graphicsMemory());
        assertEquals("Thomas", Generator.speaker(orpheus, " "));
        assertEquals("nicht auf dem Rechner", orpheus.describe());
        orpheus.close();
    }

    @Test
    void withoutOllamaOrpheusFetchesNothingAndSaysWhatIsMissing() throws Exception {
        int free;
        try (java.net.ServerSocket socket = new java.net.ServerSocket(0)) {
            free = socket.getLocalPort();
        }
        Downloads downloads = new Downloads();
        OrpheusVoice orpheus = new OrpheusVoice(folder, "http://127.0.0.1:" + free, "hf.co/someone/Orpheus", downloads);

        orpheus.install();
        Downloads.State state = null;
        for (int tries = 0; tries < 100; tries++) {
            state = downloads.state(orpheus.modelLabel());
            if (state != null && state.error() != null) break;
            Thread.sleep(50);
        }

        assertEquals(true, state != null && state.error() != null, "the failure is reported");
        assertEquals(true, state.error().startsWith("Ollama läuft nicht auf diesem Rechner"), state.error());
        assertEquals(true, state.error().contains("ollama.com"), state.error());
        assertEquals(null, downloads.state(orpheus.decoderLabel()), "the decoder is not fetched for nothing");
        assertFalse(orpheus.installed());
        orpheus.close();
    }
}
