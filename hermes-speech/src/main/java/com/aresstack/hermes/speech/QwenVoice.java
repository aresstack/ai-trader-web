package com.aresstack.hermes.speech;

import java.io.IOException;
import java.io.InputStream;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Qwen3-TTS CustomVoice (Alibaba Qwen, Apache 2.0): nine speakers in one model, computed on the graphics card by
 * a small Python server that Hermes starts on a loopback port and that keeps the model loaded, as with
 * Chatterbox ({@link NeuralVoice}). Under Windows the model needs PyTorch; there is no runtime without Python
 * for Windows yet.
 *
 * <p>Runtime and model are fetched only when the user asks ({@link #install()}): the Python environment with
 * PyTorch for CUDA 12.8 goes to {@code ~/.hermes/qwen}, sharing uv, its cache and the Python of Chatterbox's
 * folder {@code ~/.hermes/tts}, so that what is there already is not fetched twice; the model comes file by file
 * from Hugging Face.</p>
 *
 * <p>Not yet run on a real machine: written against the published interfaces of faster-qwen3-tts.</p>
 */
public final class QwenVoice implements Generator {
    private static final String SCRIPT = "qwen_server.py";
    /** faster-qwen3-tts on PyPI, the release of the day this was written. */
    static final String PACKAGE = "faster-qwen3-tts==0.5.4";
    /** The same pinned uv as tools/install-chatterbox.ps1: astral-sh/uv 0.14.0, checked against its SHA-256. */
    static final String UV_ARCHIVE = "https://github.com/astral-sh/uv/releases/download/0.14.0/uv-x86_64-pc-windows-msvc.zip";
    static final String UV_SHA256 = "4599e5fcab7f4eb1c1524c2ead0a95f825971b5d32015cdc22477193b4b7e27f";
    /** The women first: they are what this generator is used for beside Orpheus. Native languages in the docs. */
    private static final List<String> SPEAKERS = List.of("Serena", "Vivian", "Sohee", "Ono_Anna",
            "Ryan", "Aiden", "Uncle_Fu", "Dylan", "Eric");
    private static final Map<String, String> LANGUAGES = Map.of("de", "German", "en", "English", "fr", "French",
            "es", "Spanish", "it", "Italian", "pt", "Portuguese", "ru", "Russian", "ja", "Japanese",
            "ko", "Korean", "zh", "Chinese");

    private final Path home;
    private final Path shared;
    private final String model;
    private final String language;
    private final Downloads downloads;
    private final HuggingFace huggingFace;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private volatile boolean ready;
    private volatile boolean warming;
    private volatile String problem;
    private volatile Process setup;
    private Process server;
    private int port;

    /**
     * @param hermes   Hermes' folder; this voice lives in {@code qwen}, uv and its cache in {@code tts}
     * @param model    the model on Hugging Face, e.g. {@code Qwen/Qwen3-TTS-12Hz-1.7B-CustomVoice}
     * @param language the language to speak, as Hermes names it ({@code de})
     */
    public QwenVoice(Path hermes, String model, String language, Downloads downloads) {
        this(hermes, model, language, downloads, new HuggingFace());
    }

    QwenVoice(Path hermes, String model, String language, Downloads downloads, HuggingFace huggingFace) {
        if (!model.matches("[A-Za-z0-9][A-Za-z0-9._-]*/[A-Za-z0-9][A-Za-z0-9._-]*")) {
            throw new IllegalArgumentException("QWEN_MODEL must name a model on Hugging Face as owner/name: " + model);
        }
        this.home = hermes.resolve("qwen");
        this.shared = hermes.resolve("tts");
        this.model = model;
        this.language = LANGUAGES.getOrDefault(language, "German");
        this.downloads = downloads;
        this.huggingFace = huggingFace;
    }

    @Override
    public String name() {
        return "qwen";
    }

    @Override
    public Offer offer() {
        boolean small = model.contains("0.6B");
        return new Offer("Qwen3-TTS", "etwa 3 GB Laufzeit und " + (small ? "2,5" : "4,5") + " GB Modell",
                small ? "etwa 3 GB" : "etwa 4,5 GB", "Apache 2.0");
    }

    @Override
    public List<String> speakers() {
        return SPEAKERS;
    }

    String runtimeLabel() {
        return "Qwen-Laufzeit";
    }

    String modelLabel() {
        return "Qwen-Modell";
    }

    @Override
    public List<String> labels() {
        return List.of(runtimeLabel(), modelLabel());
    }

    private Path python() {
        return home.resolve("venv").resolve("Scripts").resolve("python.exe");
    }

    private Path modelFolder() {
        return home.resolve("models").resolve(model.substring(model.indexOf('/') + 1));
    }

    /** Written when every file of the model has arrived. */
    private Path modelComplete() {
        return modelFolder().resolve(".vollstaendig");
    }

    boolean runtimeInstalled() {
        return Files.isRegularFile(python()) && Files.isDirectory(
                home.resolve("venv").resolve("Lib").resolve("site-packages").resolve("faster_qwen3_tts"));
    }

    @Override
    public boolean installed() {
        return runtimeInstalled() && Files.isRegularFile(modelComplete());
    }

    @Override
    public boolean ready() {
        Process running = server;
        return ready && running != null && running.isAlive();
    }

    @Override
    public void warmUp() {
        if (ready() || warming || !installed()) return;
        warming = true;
        Thread worker = new Thread(() -> {
            try {
                start();
                problem = null;
            } catch (Exception failed) {
                problem = failed.getMessage() == null ? failed.toString() : failed.getMessage();
            } finally {
                warming = false;
            }
        }, "hermes-qwen-warm-up");
        worker.setDaemon(true);
        worker.start();
    }

    @Override
    public void install() {
        downloads.begin(runtimeLabel());
        downloads.begin(modelLabel());
        Thread worker = new Thread(() -> {
            String step = runtimeLabel();
            try {
                if (!runtimeInstalled()) setUpRuntime();
                downloads.finished(runtimeLabel(), folderSize(home.resolve("venv")));
                step = modelLabel();
                if (!Files.isRegularFile(modelComplete())) {
                    List<HuggingFace.Entry> entries = huggingFace.files(model);
                    if (entries.isEmpty()) throw new IOException("Hugging Face nennt keine Dateien für " + model);
                    long missing = 0;
                    for (HuggingFace.Entry entry : entries) {
                        if (!Files.isRegularFile(modelFolder().resolve(entry.path()))) missing += Math.max(0, entry.size());
                    }
                    if (!downloads.fetchNow(modelLabel(), huggingFace.downloads(model, entries, modelFolder()),
                            missing)) {
                        return;
                    }
                    Files.createDirectories(modelFolder());
                    Files.writeString(modelComplete(), model);
                }
                downloads.finished(modelLabel(), folderSize(modelFolder()));
                warmUp();
            } catch (InterruptedException interrupted) {
                downloads.fail(step, "abgebrochen");
            } catch (Exception failed) {
                downloads.fail(step, downloads.cancelled(step) ? "abgebrochen"
                        : failed.getMessage() == null ? failed.toString() : failed.getMessage());
                if (step.equals(runtimeLabel())) downloads.fail(modelLabel(), "die Laufzeit fehlt noch");
            }
        }, "hermes-qwen-install");
        worker.setDaemon(true);
        worker.start();
    }

    @Override
    public void cancel() {
        for (String label : labels()) downloads.cancel(label);
        Process running = setup;
        if (running != null) {
            running.descendants().forEach(ProcessHandle::destroyForcibly);
            running.destroyForcibly();
        }
    }

    /** uv, its own Python 3.12 and the package with PyTorch for CUDA 12.8 (needed for RTX 50 cards). */
    private void setUpRuntime() throws Exception {
        Path uvFolder = shared.resolve("uv");
        Path uv = uvFolder.resolve("uv.exe");
        if (!Files.isRegularFile(uv)) {
            Path archive = uvFolder.resolve("uv.zip");
            if (!downloads.fetchNow(runtimeLabel(), List.of(new Downloads.File(URI.create(UV_ARCHIVE), archive)))) {
                throw new IOException("uv ließ sich nicht laden");
            }
            if (!UV_SHA256.equals(GpuWhisper.sha256(archive))) {
                Files.deleteIfExists(archive);
                throw new IOException("uv: Prüfsumme stimmt nicht, Datei verworfen");
            }
            GpuWhisper.unpack(archive, uvFolder);
            Files.deleteIfExists(archive);
        }
        Files.createDirectories(home);
        if (!Files.isRegularFile(python())) {
            run(List.of(uv.toString(), "venv", "--clear", "--python", "3.12", home.resolve("venv").toString()));
        }
        run(List.of(uv.toString(), "pip", "install", "--python", python().toString(), "--torch-backend", "cu128",
                PACKAGE));
        if (!runtimeInstalled()) throw new IOException("die Umgebung ist nach der Einrichtung unvollständig");
    }

    /** Runs one step of the setup and shows how much has arrived on disk meanwhile. */
    private void run(List<String> command) throws IOException, InterruptedException {
        Path log = home.resolve("einrichtung.log");
        ProcessBuilder builder = new ProcessBuilder(command).directory(home.toFile()).redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()));
        // Hermes' own Python, never one that happens to be installed; everything stays inside Hermes' folder.
        builder.environment().put("UV_PYTHON_INSTALL_DIR", shared.resolve("python").toString());
        builder.environment().put("UV_CACHE_DIR", shared.resolve("uv-cache").toString());
        builder.environment().put("UV_PYTHON_PREFERENCE", "only-managed");
        Process process = builder.start();
        setup = process;
        try {
            while (!process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) {
                if (downloads.cancelled(runtimeLabel())) {
                    process.descendants().forEach(ProcessHandle::destroyForcibly);
                    process.destroyForcibly();
                    throw new InterruptedException();
                }
                downloads.progress(runtimeLabel(), folderSize(home.resolve("venv")), -1);
            }
        } finally {
            setup = null;
        }
        if (process.exitValue() != 0) {
            throw new IOException("Einrichtung gescheitert (Code " + process.exitValue() + "): " + lastLines(log));
        }
    }

    static long folderSize(Path folder) {
        if (!Files.isDirectory(folder)) return 0;
        try (Stream<Path> files = Files.walk(folder)) {
            return files.filter(Files::isRegularFile).mapToLong(file -> {
                try {
                    return Files.size(file);
                } catch (IOException gone) {
                    return 0;
                }
            }).sum();
        } catch (IOException | RuntimeException unreadable) {
            return 0;
        }
    }

    @Override
    public synchronized byte[] synthesize(String speaker, String sentence) throws IOException, InterruptedException {
        String who = Generator.speaker(this, speaker);
        try {
            start();
            String body = "{\"text\":" + NeuralVoice.json(sentence) + ",\"speaker\":" + NeuralVoice.json(who)
                    + ",\"language\":" + NeuralVoice.json(language) + "}";
            HttpResponse<byte[]> response = http.send(HttpRequest.newBuilder(
                            URI.create("http://127.0.0.1:" + port + "/speak"))
                    .timeout(Duration.ofSeconds(120))
                    .header("Content-Type", "application/json; charset=utf-8")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                throw new IOException("Qwen3-TTS antwortet mit HTTP " + response.statusCode() + ": "
                        + new String(response.body(), StandardCharsets.UTF_8).strip());
            }
            problem = null;
            return response.body();
        } catch (IOException failed) {
            problem = failed.getMessage();
            throw failed;
        }
    }

    private synchronized void start() throws IOException, InterruptedException {
        if (server != null && server.isAlive()) return;
        ready = false;
        if (!installed()) throw new IOException("Qwen3-TTS ist nicht auf dem Rechner.");
        Path script = home.resolve(SCRIPT);
        try (InputStream source = QwenVoice.class.getResourceAsStream(SCRIPT)) {
            if (source == null) throw new IOException(SCRIPT + " fehlt im Programm.");
            Files.copy(source, script, StandardCopyOption.REPLACE_EXISTING);
        }
        try (ServerSocket free = new ServerSocket(0)) {
            port = free.getLocalPort();
        }
        Path log = home.resolve("qwen.log");
        List<String> command = new ArrayList<>(List.of(python().toString(), "-u", script.toString(),
                String.valueOf(port), String.valueOf(ProcessHandle.current().pid()), modelFolder().toString()));
        ProcessBuilder builder = new ProcessBuilder(command).directory(home.toFile()).redirectErrorStream(true)
                .redirectOutput(log.toFile());
        // The model is read from its folder; whatever the libraries cache stays inside Hermes' folder.
        builder.environment().put("HF_HOME", home.resolve("huggingface").toString());
        builder.environment().put("PYTHONUTF8", "1");
        server = builder.start();
        long deadline = System.nanoTime() + Duration.ofMinutes(5).toNanos();
        while (System.nanoTime() < deadline) {
            if (!server.isAlive()) {
                throw new IOException("Qwen3-TTS hat sich beendet (Code " + server.exitValue() + "): " + lastLines(log));
            }
            try {
                http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/"))
                        .timeout(Duration.ofSeconds(2)).GET().build(), HttpResponse.BodyHandlers.discarding());
                ready = true;
                return;
            } catch (java.net.ConnectException | java.net.http.HttpTimeoutException notYet) {
                Thread.sleep(500);
            }
        }
        server.destroyForcibly();
        throw new IOException("Qwen3-TTS war nach 5 Minuten nicht geladen: " + lastLines(log));
    }

    @Override
    public String describe() {
        if (!installed()) {
            StringBuilder text = new StringBuilder("nicht auf dem Rechner");
            for (String label : labels()) {
                String state = downloads.describe(label);
                if (state != null) text.append("; ").append(label).append(": ").append(state);
            }
            return text.toString();
        }
        return model + " auf der Grafikkarte"
                + (ready() ? ", bereit" : warming ? ", wird gerade geladen" : ", wird beim ersten Satz geladen")
                + (problem == null ? "" : "; letzter Fehler: " + problem);
    }

    private static String lastLines(Path log) {
        try {
            List<String> lines = Files.readAllLines(log);
            String text = String.join(" | ", lines.subList(Math.max(0, lines.size() - 6), lines.size()));
            return text.length() > 400 ? text.substring(text.length() - 400) : text;
        } catch (IOException | RuntimeException unreadable) {
            return "kein Protokoll lesbar";
        }
    }

    @Override
    public synchronized void close() {
        cancel();
        if (server == null) return;
        // python.exe of a virtual environment is a launcher; the interpreter with the model is its child.
        server.descendants().forEach(ProcessHandle::destroyForcibly);
        server.destroyForcibly();
    }
}
