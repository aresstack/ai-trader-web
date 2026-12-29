package com.aresstack.hermes.speech;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Speech recognition on the NVIDIA graphics card: whisper.cpp's own server with its CUDA build, started by Hermes
 * on a loopback port, with the model kept in graphics memory so that an answer takes about as long as it takes to
 * say it. The program is the official Windows build of one pinned whisper.cpp release, checked against that
 * release's SHA-256 before it is unpacked; the model comes from the whisper.cpp collection on Hugging Face.
 */
public final class GpuWhisper implements AutoCloseable {
    /** The pinned build: ggml-org/whisper.cpp, pre-release b5907 of 20.11.2026, CUDA 12.4 for x64. */
    static final String BUILD = "b5907";
    static final String ARCHIVE = "whisper-bin-win-cuda-12.4.0-x64.zip";
    static final String ARCHIVE_SHA256 = "34f872ce724ca1ff0a4afca481853e5ee74250f8cb22153e499f953562846039";
    private static final String RELEASES = "https://github.com/ggml-org/whisper.cpp/releases/download/";
    private static final String MODELS = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/";

    private final Path programs;
    private final Path modelFile;
    private final String model;
    private final String language;
    private final Downloads downloads;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private volatile String problem;
    private volatile boolean warm;
    private volatile boolean closed;
    private Process server;
    private int port;

    /**
     * @param home  Hermes' folder; the program goes to {@code whisper-cpp/<build>}, the model to {@code models}
     * @param model whisper.cpp model id such as {@code large-v3} or {@code large-v3-turbo}
     */
    public GpuWhisper(Path home, String model, String language, Downloads downloads) {
        this.programs = home.resolve("whisper-cpp").resolve(BUILD);
        this.modelFile = home.resolve("models").resolve("ggml-" + model + ".bin");
        this.model = model;
        this.language = language;
        this.downloads = downloads;
    }

    String programLabel() {
        return "whisper.cpp " + BUILD;
    }

    String modelLabel() {
        return "Modell " + model;
    }

    /** Fetches program and model once, in the background, and then loads the model so the first answer is fast. */
    public void install() {
        Thread worker = new Thread(() -> {
            try {
                if (executable() == null) {
                    Path archive = programs.resolve(ARCHIVE);
                    if (!downloads.fetchNow(programLabel(), List.of(new Downloads.File(
                            URI.create(RELEASES + BUILD + "/" + ARCHIVE), archive)))) {
                        return;
                    }
                    String sum = sha256(archive);
                    if (!ARCHIVE_SHA256.equals(sum)) {
                        Files.deleteIfExists(archive);
                        downloads.fail(programLabel(), "Prüfsumme stimmt nicht, Datei verworfen");
                        return;
                    }
                    unpack(archive, programs);
                    Files.deleteIfExists(archive);
                }
                if (!downloads.fetchNow(modelLabel(), List.of(new Downloads.File(
                        URI.create(MODELS + modelFile.getFileName()), modelFile)))) {
                    return;
                }
                start();
            } catch (Exception failed) {
                problem = failed.getMessage() == null ? failed.toString() : failed.getMessage();
            }
        }, "hermes-gpu-whisper-install");
        worker.setDaemon(true);
        worker.start();
    }

    /** True once program and model are on the machine; the server is started on first use if it is not running. */
    public boolean installed() {
        try {
            return Files.isRegularFile(modelFile) && executable() != null;
        } catch (IOException unreadable) {
            return false;
        }
    }

    /**
     * True once the server runs and has recognised something: the first recognition after a start compiles the
     * CUDA kernels for the card and took 54 s on an RTX 5080, every later one about half a second. Hermes does that
     * first one itself, on silence, so no answer of the user has to wait for it.
     */
    public boolean ready() {
        Process running = server;
        return warm && running != null && running.isAlive();
    }

    /** One line for the status tool. */
    public String describe() {
        if (installed()) {
            return model + " auf der Grafikkarte (whisper.cpp " + BUILD + ")"
                    + (ready() ? "" : ", wird gerade geladen")
                    + (problem == null ? "" : "; letzter Fehler: " + problem);
        }
        StringBuilder text = new StringBuilder(model + " auf der Grafikkarte wird eingerichtet");
        for (String label : new String[]{programLabel(), modelLabel()}) {
            String state = downloads.describe(label);
            if (state != null) text.append("; ").append(label).append(": ").append(state);
        }
        if (problem != null) text.append("; Fehler: ").append(problem);
        return text.toString();
    }

    /** @param audio 16 kHz mono samples in [-1, 1] */
    public synchronized String transcribe(float[] audio) throws IOException, InterruptedException {
        start();
        return recognise(audio);
    }

    private String recognise(float[] audio) throws IOException, InterruptedException {
        String boundary = "hermes" + System.nanoTime();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        field(body, boundary, "response_format", "json");
        field(body, boundary, "temperature", "0.0");
        field(body, boundary, "language", language);
        body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"speech.wav\"\r\n"
                + "Content-Type: audio/wav\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(wav(audio));
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + port + "/inference"))
                .timeout(Duration.ofSeconds(180))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 200) {
            throw new IOException("whisper.cpp antwortet mit HTTP " + response.statusCode() + ": "
                    + abbreviated(response.body()));
        }
        JsonElement parsed = JsonParser.parseString(response.body());
        if (!parsed.isJsonObject() || !parsed.getAsJsonObject().has("text")) {
            throw new IOException("whisper.cpp antwortet ohne Text: " + abbreviated(response.body()));
        }
        problem = null;
        return parsed.getAsJsonObject().get("text").getAsString().replaceAll("\\s+", " ").strip();
    }

    /** Starts the server and waits until the model is loaded; does nothing while it is running. */
    private synchronized void start() throws IOException, InterruptedException {
        // Closed while program or model were still on their way: no server is started for nobody.
        if (closed) throw new IOException("Die Spracherkennung ist beendet.");
        if (server != null && server.isAlive()) return;
        warm = false;
        Path executable = executable();
        if (executable == null || !Files.isRegularFile(modelFile)) {
            throw new IOException("whisper.cpp ist noch nicht eingerichtet.");
        }
        stopLeftOver();
        try (ServerSocket free = new ServerSocket(0)) {
            port = free.getLocalPort();
        }
        Path log = programs.resolve("server.log");
        server = new ProcessBuilder(executable.toString(), "-m", modelFile.toString(), "--host", "127.0.0.1",
                "--port", String.valueOf(port), "-l", language)
                .directory(executable.getParent().toFile())
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        Files.writeString(pidFile(), String.valueOf(server.pid()));
        long deadline = System.nanoTime() + Duration.ofSeconds(180).toNanos();
        while (System.nanoTime() < deadline) {
            if (!server.isAlive()) {
                throw new IOException("whisper.cpp hat sich beendet (Code " + server.exitValue() + "): "
                        + lastLines(log));
            }
            try {
                http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/"))
                        .timeout(Duration.ofSeconds(2)).GET().build(), HttpResponse.BodyHandlers.discarding());
                // It answers, so the model is loaded. One recognition on a second of silence warms it up.
                recognise(new float[Ear.RATE]);
                warm = true;
                return;
            } catch (java.net.ConnectException | java.net.http.HttpTimeoutException notYet) {
                Thread.sleep(300);
            }
        }
        server.destroyForcibly();
        throw new IOException("whisper.cpp hat das Modell nicht innerhalb von drei Minuten geladen: "
                + lastLines(log));
    }

    /**
     * Where this program notes its server: one file per program that uses the library, named after that
     * program's own process, because several of them (the Hermes service, an application) share the folder and
     * each runs a server of its own.
     */
    private Path pidFile() {
        return programs.resolve("server-" + ProcessHandle.current().pid() + ".pid");
    }

    /**
     * A server whose program was ended hard would keep the model in graphics memory for nothing. Only servers
     * whose own program is gone are stopped: one that belongs to another running program is that program's.
     */
    private void stopLeftOver() {
        try (Stream<Path> notes = Files.list(programs)) {
            for (Path note : notes.filter(file -> file.getFileName().toString().matches("server-\\d+\\.pid")).toList()) {
                stopLeftOver(note, ProcessHandle.current().pid());
            }
        } catch (IOException | RuntimeException unreadable) {
            // Then there is nothing to stop that Hermes knows of.
        }
    }

    /** @param self this program's process id; its own note is always a left-over of an earlier server */
    static void stopLeftOver(Path note, long self) {
        try {
            String name = note.getFileName().toString();
            long owner = Long.parseLong(name.substring("server-".length(), name.length() - ".pid".length()));
            if (owner != self && ProcessHandle.of(owner).map(ProcessHandle::isAlive).orElse(false)) return;
            long pid = Long.parseLong(Files.readString(note).strip());
            ProcessHandle.of(pid).filter(handle -> handle.info().command()
                            .map(command -> command.toLowerCase(Locale.ROOT).endsWith("whisper-server.exe"))
                            .orElse(false))
                    .ifPresent(ProcessHandle::destroyForcibly);
            Files.deleteIfExists(note);
        } catch (IOException | RuntimeException unreadable) {
            // Left as it is.
        }
    }

    private Path executable() throws IOException {
        if (!Files.isDirectory(programs)) return null;
        try (Stream<Path> files = Files.walk(programs, 4)) {
            return files.filter(file -> file.getFileName().toString().equalsIgnoreCase("whisper-server.exe"))
                    .findFirst().orElse(null);
        }
    }

    static String sha256(Path file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buffer = new byte[1 << 16];
            for (int read; (read = in.read(buffer)) > 0; ) digest.update(buffer, 0, read);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    static void unpack(Path archive, Path target) throws IOException {
        Path root = target.toAbsolutePath().normalize();
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(archive))) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                Path file = root.resolve(entry.getName()).normalize();
                if (!file.startsWith(root)) throw new IOException("Archiv verlässt seinen Ordner: " + entry.getName());
                if (entry.isDirectory()) {
                    Files.createDirectories(file);
                } else {
                    Files.createDirectories(file.getParent());
                    Files.copy(zip, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    /** 16-bit PCM mono WAV at 16 kHz, the format whisper.cpp reads without converting. */
    static byte[] wav(float[] audio) {
        int dataBytes = audio.length * 2;
        ByteBuffer wav = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN);
        wav.put(new byte[]{'R', 'I', 'F', 'F'}).putInt(36 + dataBytes);
        wav.put(new byte[]{'W', 'A', 'V', 'E', 'f', 'm', 't', ' '}).putInt(16);
        wav.putShort((short) 1).putShort((short) 1).putInt(Ear.RATE).putInt(Ear.RATE * 2);
        wav.putShort((short) 2).putShort((short) 16);
        wav.put(new byte[]{'d', 'a', 't', 'a'}).putInt(dataBytes);
        for (float sample : audio) {
            wav.putShort((short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(sample * 32767f))));
        }
        return wav.array();
    }

    private static void field(ByteArrayOutputStream body, String boundary, String name, String value)
            throws IOException {
        body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n" + value
                + "\r\n").getBytes(StandardCharsets.UTF_8));
    }

    private static String abbreviated(String text) {
        String line = text == null ? "" : text.replaceAll("\\s+", " ").strip();
        return line.length() > 300 ? line.substring(0, 300) + "…" : line;
    }

    private static String lastLines(Path log) {
        try {
            List<String> lines = Files.readAllLines(log);
            return abbreviated(String.join(" | ", lines.subList(Math.max(0, lines.size() - 6), lines.size())));
        } catch (IOException | RuntimeException unreadable) {
            return "kein Protokoll lesbar";
        }
    }

    @Override
    public synchronized void close() {
        closed = true;
        if (server != null) server.destroyForcibly();
        try {
            Files.deleteIfExists(pidFile());
        } catch (IOException ignored) {
            // Nothing depends on it.
        }
    }
}
