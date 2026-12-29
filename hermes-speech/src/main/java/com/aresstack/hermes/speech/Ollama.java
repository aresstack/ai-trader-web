package com.aresstack.hermes.speech;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.function.BooleanSupplier;

/**
 * The few calls Hermes makes to an Ollama server on this computer: which models it has, fetch one, and let one
 * write. Ollama keeps the model in graphics memory and unloads it by itself when it is not used.
 */
final class Ollama {
    /** Told how far a pull is; {@code total} is 0 while Ollama has not said it yet. */
    @FunctionalInterface
    interface Progress {
        void at(long done, long total);
    }

    private final String origin;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    /** @param origin e.g. {@code http://127.0.0.1:11434} */
    Ollama(String origin) {
        this.origin = origin.endsWith("/") ? origin.substring(0, origin.length() - 1) : origin;
    }

    String origin() {
        return origin;
    }

    /** True when Ollama answers and has the model. */
    boolean has(String model) throws IOException, InterruptedException {
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create(origin + "/api/tags"))
                .timeout(Duration.ofSeconds(5)).GET().build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 200) throw new IOException("Ollama antwortet mit HTTP " + response.statusCode());
        return listed(response.body(), model);
    }

    /** Ollama lists a model without a tag as {@code name:latest}. */
    static boolean listed(String tags, String model) {
        JsonElement root = JsonParser.parseString(tags);
        if (!root.isJsonObject() || !root.getAsJsonObject().has("models")) return false;
        String wanted = model.toLowerCase(java.util.Locale.ROOT);
        for (JsonElement element : root.getAsJsonObject().getAsJsonArray("models")) {
            JsonObject entry = element.getAsJsonObject();
            for (String key : new String[]{"name", "model"}) {
                if (!entry.has(key)) continue;
                String name = entry.get(key).getAsString().toLowerCase(java.util.Locale.ROOT);
                if (name.equals(wanted) || name.equals(wanted + ":latest")) return true;
            }
        }
        return false;
    }

    /**
     * Lets Ollama fetch a model and returns when it is there.
     *
     * @param stop asked between two progress lines; true ends the pull (Ollama keeps what it has and resumes later)
     * @throws IOException when Ollama reports an error or was stopped
     */
    void pull(String model, Progress progress, BooleanSupplier stop) throws IOException, InterruptedException {
        JsonObject request = new JsonObject();
        request.addProperty("model", model);
        request.addProperty("stream", true);
        HttpResponse<InputStream> response = post("/api/pull", request, Duration.ofHours(12));
        try (BufferedReader lines = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            if (response.statusCode() != 200) throw new IOException("Ollama antwortet mit HTTP " + response.statusCode());
            // Ollama reports each layer on its own; the largest one is the model.
            java.util.Map<String, long[]> layers = new java.util.HashMap<>();
            boolean success = false;
            for (String line; (line = lines.readLine()) != null; ) {
                if (stop.getAsBoolean()) throw new IOException("abgebrochen");
                if (line.isBlank()) continue;
                JsonObject state = JsonParser.parseString(line).getAsJsonObject();
                if (state.has("error")) throw new IOException(state.get("error").getAsString());
                if (state.has("digest") && state.has("total")) {
                    layers.put(state.get("digest").getAsString(), new long[]{
                            state.has("completed") ? state.get("completed").getAsLong() : 0,
                            state.get("total").getAsLong()});
                    long done = 0;
                    long total = 0;
                    for (long[] layer : layers.values()) {
                        done += layer[0];
                        total += layer[1];
                    }
                    progress.at(done, total);
                }
                if (state.has("status") && "success".equals(state.get("status").getAsString())) success = true;
            }
            if (!success) throw new IOException("Ollama hat das Laden nicht abgeschlossen.");
        }
    }

    /**
     * Lets the model continue the text exactly as given (no chat template) and returns everything it wrote.
     *
     * @param most the most tokens it may write
     */
    String write(String model, String prompt, int most) throws IOException, InterruptedException {
        JsonObject options = new JsonObject();
        // Canopy's settings for Orpheus: lively but stable, and a repeat penalty of at least 1.1.
        options.addProperty("temperature", 0.6);
        options.addProperty("top_p", 0.9);
        options.addProperty("repeat_penalty", 1.1);
        options.addProperty("num_predict", most);
        options.addProperty("num_ctx", 4096);
        JsonObject request = new JsonObject();
        request.addProperty("model", model);
        request.addProperty("prompt", prompt);
        request.addProperty("raw", true);
        request.addProperty("stream", true);
        request.addProperty("keep_alive", "15m");
        request.add("options", options);
        HttpResponse<InputStream> response = post("/api/generate", request, Duration.ofMinutes(3));
        StringBuilder written = new StringBuilder();
        try (BufferedReader lines = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            if (response.statusCode() != 200) {
                String reason = lines.readLine();
                throw new IOException("Ollama antwortet mit HTTP " + response.statusCode()
                        + (reason == null ? "" : ": " + (reason.length() > 200 ? reason.substring(0, 200) : reason)));
            }
            for (String line; (line = lines.readLine()) != null; ) {
                if (line.isBlank()) continue;
                JsonObject piece = JsonParser.parseString(line).getAsJsonObject();
                if (piece.has("error")) throw new IOException(piece.get("error").getAsString());
                if (piece.has("response")) written.append(piece.get("response").getAsString());
            }
        }
        return written.toString();
    }

    private HttpResponse<InputStream> post(String path, JsonObject body, Duration patience)
            throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(URI.create(origin + path)).timeout(patience)
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8)).build(),
                HttpResponse.BodyHandlers.ofInputStream());
    }
}
