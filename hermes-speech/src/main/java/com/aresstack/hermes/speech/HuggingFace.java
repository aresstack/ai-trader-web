package com.aresstack.hermes.speech;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * The files of a model on Hugging Face, with their sizes, so that a whole model can be fetched with
 * {@link Downloads} and its size be told before the user decides. Reads public models only: no token is sent.
 */
public final class HuggingFace {
    /** One file of a model: its path inside the model and its size in bytes. */
    public record Entry(String path, long size) {
    }

    private final String origin;
    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(20)).build();

    public HuggingFace() {
        this("https://huggingface.co");
    }

    HuggingFace(String origin) {
        this.origin = origin;
    }

    /** @param model e.g. {@code Qwen/Qwen3-TTS-12Hz-1.7B-CustomVoice} */
    public List<Entry> files(String model) throws IOException, InterruptedException {
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(
                        URI.create(origin + "/api/models/" + model + "/tree/main?recursive=true"))
                .timeout(Duration.ofSeconds(30)).header("User-Agent", "hermes").GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 200) {
            throw new IOException("Hugging Face antwortet für " + model + " mit HTTP " + response.statusCode());
        }
        return entries(response.body());
    }

    /** Reads the answer of the model tree; folders are left out, large files count with their real size. */
    static List<Entry> entries(String json) throws IOException {
        JsonElement root;
        try {
            root = JsonParser.parseString(json);
        } catch (RuntimeException unreadable) {
            throw new IOException("Die Dateiliste von Hugging Face ist nicht lesbar.");
        }
        if (!root.isJsonArray()) throw new IOException("Die Dateiliste von Hugging Face ist nicht lesbar.");
        List<Entry> entries = new ArrayList<>();
        for (JsonElement element : (JsonArray) root) {
            if (!element.isJsonObject()) continue;
            JsonObject file = element.getAsJsonObject();
            if (!file.has("path") || !file.has("type") || !"file".equals(file.get("type").getAsString())) continue;
            long size = file.has("size") ? file.get("size").getAsLong() : -1;
            if (file.has("lfs") && file.get("lfs").isJsonObject() && file.getAsJsonObject("lfs").has("size")) {
                size = file.getAsJsonObject("lfs").get("size").getAsLong();
            }
            entries.add(new Entry(file.get("path").getAsString(), size));
        }
        return entries;
    }

    /**
     * What to fetch so that the model lies under {@code folder} as it does on Hugging Face.
     *
     * @throws IOException when a path would leave the folder
     */
    public List<Downloads.File> downloads(String model, List<Entry> entries, Path folder) throws IOException {
        Path root = folder.toAbsolutePath().normalize();
        List<Downloads.File> files = new ArrayList<>();
        for (Entry entry : entries) {
            Path target = root.resolve(entry.path()).normalize();
            if (!target.startsWith(root)) throw new IOException("Datei verlässt den Modellordner: " + entry.path());
            StringBuilder path = new StringBuilder();
            for (String part : entry.path().split("/")) {
                path.append('/').append(URLEncoder.encode(part, StandardCharsets.UTF_8).replace("+", "%20"));
            }
            files.add(new Downloads.File(URI.create(origin + "/" + model + "/resolve/main" + path), target));
        }
        return files;
    }

    /** The sum of the sizes that are known. */
    public static long size(List<Entry> entries) {
        long sum = 0;
        for (Entry entry : entries) sum += Math.max(0, entry.size());
        return sum;
    }
}
