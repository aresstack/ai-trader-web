package com.aresstack.hermes.speech;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * The Piper voice spoken by Piper's own program, kept running so that a sentence starts at once. This is the voice
 * for a live conversation: on the development machine it computed 10.9 s of speech in 4.3 s including its own start
 * and loading the model, and Whisper read "Berater", "Trader", "Build" and "pushen" back correctly.
 *
 * <p>Why the program and not the Java phonemizer that came with the voice code from enterprise-ai-client: Piper
 * voices are trained on the sounds eSpeak produces. The Java phonemizer approximates them by rules, and where the
 * rules differ the voice slurs or mispronounces the word; the user could not make out "Berater" in three attempts.
 * Piper's program contains eSpeak and feeds the voice exactly what it was trained on.
 */
public final class PiperProgram implements AutoCloseable {
    /** The pinned build: rhasspy/piper, release 2023.11.14-2, the last one with a Windows program. */
    static final String BUILD = "2023.11.14-2";
    static final String ARCHIVE = "piper_windows_amd64.zip";
    /** The release publishes no checksum; this is the SHA-256 of the file as downloaded on 24.12.2026. */
    static final String ARCHIVE_SHA256 = "f3c58906402b24f3a96d92145f58acba6d86c9b5db896d207f78dc80811efcea";
    private static final String RELEASES = "https://github.com/rhasspy/piper/releases/download/";

    private final Path programs;
    private final Path model;
    private final Downloads downloads;
    private Process process;
    private BufferedWriter input;
    private BlockingQueue<String> written;

    /**
     * @param home  Hermes' folder; the program goes to {@code piper/<build>}
     * @param model the voice's {@code .onnx} file, with its {@code .onnx.json} beside it
     */
    public PiperProgram(Path home, Path model, Downloads downloads) {
        this.programs = home.resolve("piper").resolve(BUILD);
        this.model = model;
        this.downloads = downloads;
    }

    String label() {
        return "Piper " + BUILD;
    }

    /** Fetches the program once, in the background. */
    public void install() {
        Thread worker = new Thread(() -> {
            try {
                if (executable() != null) return;
                Path archive = programs.resolve(ARCHIVE);
                if (!downloads.fetchNow(label(), List.of(new Downloads.File(
                        URI.create(RELEASES + BUILD + "/" + ARCHIVE), archive)))) {
                    return;
                }
                if (!ARCHIVE_SHA256.equals(GpuWhisper.sha256(archive))) {
                    Files.deleteIfExists(archive);
                    downloads.fail(label(), "Prüfsumme stimmt nicht, Datei verworfen");
                    return;
                }
                GpuWhisper.unpack(archive, programs);
                Files.deleteIfExists(archive);
            } catch (Exception failed) {
                downloads.fail(label(), failed.getMessage() == null ? failed.toString() : failed.getMessage());
            }
        }, "hermes-piper-install");
        worker.setDaemon(true);
        worker.start();
    }

    /** True when program and voice are on the machine. */
    public boolean installed() {
        try {
            return Files.isRegularFile(model) && executable() != null;
        } catch (IOException unreadable) {
            return false;
        }
    }

    private Path executable() throws IOException {
        if (!Files.isDirectory(programs)) return null;
        try (Stream<Path> files = Files.walk(programs, 3)) {
            return files.filter(file -> file.getFileName().toString().equalsIgnoreCase("piper.exe"))
                    .findFirst().orElse(null);
        }
    }

    /** @return 16-bit mono WAV of the spoken sentence */
    public synchronized byte[] synthesize(String sentence) throws IOException, InterruptedException {
        start();
        // One line of JSON per sentence, in plain ASCII, so no console code page can spoil the umlauts.
        input.write("{\"text\": " + NeuralVoice.json(sentence.replaceAll("\\s+", " ").strip()) + "}");
        input.newLine();
        input.flush();
        String file = written.poll(60, TimeUnit.SECONDS);
        if (file == null || file.isBlank()) {
            close();
            throw new IOException("Piper hat den Satz nicht gesprochen.");
        }
        Path wav = Path.of(file.strip());
        try {
            return Files.readAllBytes(wav);
        } finally {
            Files.deleteIfExists(wav);
        }
    }

    private void start() throws IOException {
        if (process != null && process.isAlive()) return;
        Path executable = executable();
        if (executable == null || !Files.isRegularFile(model)) throw new IOException("Piper ist nicht eingerichtet.");
        // Several voices run side by side, each with its own program: keep their files apart.
        String voice = model.getFileName().toString().replaceFirst("\\.onnx$", "");
        Path output = programs.resolve("out").resolve(voice);
        Files.createDirectories(output);
        process = new ProcessBuilder(executable.toString(), "--model", model.toString(),
                "--output_dir", output.toString(), "--json-input", "--quiet")
                .directory(executable.getParent().toFile())
                .redirectError(programs.resolve("piper-" + voice + ".log").toFile()).start();
        input = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.US_ASCII));
        BlockingQueue<String> lines = new LinkedBlockingQueue<>();
        written = lines;
        Process running = process;
        // Piper answers each sentence with the name of the file it wrote.
        Thread reader = new Thread(() -> {
            try (BufferedReader out = new BufferedReader(new InputStreamReader(running.getInputStream(),
                    StandardCharsets.UTF_8))) {
                for (String line; (line = out.readLine()) != null; ) lines.add(line);
            } catch (IOException ended) {
                // The program is gone; the next sentence starts it again.
            }
            lines.add("");
        }, "hermes-piper-output");
        reader.setDaemon(true);
        reader.start();
    }

    @Override
    public synchronized void close() {
        if (process != null) process.destroyForcibly();
        process = null;
    }
}
