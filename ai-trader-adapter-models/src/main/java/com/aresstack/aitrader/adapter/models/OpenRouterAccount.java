package com.aresstack.aitrader.adapter.models;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** One question to OpenRouter about an account or a key, answered with a small JSON object under "data". */
final class OpenRouterAccount {
    private static final Duration PATIENCE = Duration.ofSeconds(15);

    /**
     * @param status the HTTP status; 0 when nothing came back
     * @param data   what stands under "data"; an empty object when the answer has none
     */
    record Answer(int status, JsonObject data) {
        /** The number of this name; null when the answer names none. */
        Double number(String name) {
            JsonElement value = data.get(name);
            return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber() ? value.getAsDouble() : null;
        }

        boolean yes(String name) {
            JsonElement value = data.get(name);
            return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean() && value.getAsBoolean();
        }
    }

    private OpenRouterAccount() {
    }

    /**
     * Blocks, so not on the UI thread.
     *
     * @param baseUrl the address of the service as in the model settings, e.g. https://openrouter.ai/api/v1
     * @param path    what is asked for below that address, e.g. "credits"
     */
    static Answer ask(String baseUrl, String path, String key) {
        try {
            String base = baseUrl.strip();
            while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
            HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/" + path)).timeout(PATIENCE)
                    .header("Authorization", "Bearer " + key.strip()).header("Accept", "application/json").GET().build();
            HttpResponse<String> answer = HttpClient.newBuilder().connectTimeout(PATIENCE).build()
                    .send(request, HttpResponse.BodyHandlers.ofString());
            return new Answer(answer.statusCode(), answer.statusCode() == 200 ? data(answer.body()) : new JsonObject());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return new Answer(0, new JsonObject());
        } catch (Exception failure) {
            return new Answer(0, new JsonObject());
        }
    }

    private static JsonObject data(String body) {
        JsonElement document = JsonParser.parseString(body);
        JsonElement data = document.isJsonObject() ? document.getAsJsonObject().get("data") : null;
        return data != null && data.isJsonObject() ? data.getAsJsonObject() : new JsonObject();
    }
}
