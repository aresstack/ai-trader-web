package com.aresstack.aitrader.adapter.models;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;

/**
 * The credit an OpenRouter account still has: what was bought minus what was used, as OpenRouter's credits
 * request names the two. That request answers only to a management key (one with the right to read the billing);
 * the key the models are asked with is refused there, and what OpenRouter tells about such a key is the limit of
 * the key, not the account's credit. So nothing but the answer of the credits request is ever given as credit.
 */
public final class OpenRouterCredits {
    /** The page on which credit is bought, as OpenRouter's own help names it. */
    public static final String TOP_UP_PAGE = "https://openrouter.ai/settings/credits";
    /** The page on which management keys are created. */
    public static final String KEY_PAGE = "https://openrouter.ai/settings/management-keys";

    public enum State {
        /** The credit is known. */
        KNOWN,
        /** There is no key to ask with. */
        NO_KEY,
        /** OpenRouter knows the key but it may not read the credit: it is not a management key with that right. */
        NOT_ALLOWED,
        /** OpenRouter does not know the key. */
        REFUSED,
        /** OpenRouter was not reached or answered something else. */
        UNREACHABLE
    }

    /**
     * @param bought everything ever bought, in US dollars; only meaningful when the state is KNOWN
     * @param used   everything ever used
     */
    public record Reading(State state, double bought, double used) {
        public static Reading of(State state) {
            return new Reading(state, 0, 0);
        }

        public boolean known() {
            return state == State.KNOWN;
        }

        public double remaining() {
            return bought - used;
        }
    }

    private static final Duration PATIENCE = Duration.ofSeconds(15);

    private OpenRouterCredits() {
    }

    /** Whether the service behind this address is OpenRouter, the only one whose credit can be asked here. */
    public static boolean offeredBy(String address) {
        try {
            String host = URI.create(address == null ? "" : address.strip()).getHost();
            if (host == null) return false;
            String name = host.toLowerCase(Locale.ROOT);
            return name.equals("openrouter.ai") || name.endsWith(".openrouter.ai");
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }

    /**
     * Asks for the credit. Blocks, so not on the UI thread.
     *
     * @param baseUrl the address of the service as in the model settings, e.g. https://openrouter.ai/api/v1
     * @param key     a management key that may read the billing
     */
    public static Reading read(String baseUrl, String key) {
        if (key == null || key.isBlank()) return Reading.of(State.NO_KEY);
        try {
            String base = baseUrl.strip();
            while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
            HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/credits")).timeout(PATIENCE)
                    .header("Authorization", "Bearer " + key.strip()).header("Accept", "application/json").GET().build();
            HttpResponse<String> answer = HttpClient.newBuilder().connectTimeout(PATIENCE).build()
                    .send(request, HttpResponse.BodyHandlers.ofString());
            if (answer.statusCode() == 403) return Reading.of(State.NOT_ALLOWED);
            if (answer.statusCode() == 401) return Reading.of(State.REFUSED);
            if (answer.statusCode() != 200) return Reading.of(State.UNREACHABLE);
            JsonElement document = JsonParser.parseString(answer.body());
            JsonObject data = document.isJsonObject() ? document.getAsJsonObject().getAsJsonObject("data") : null;
            // Both figures or nothing: half an answer is not a credit.
            if (data == null || !number(data, "total_credits") || !number(data, "total_usage")) {
                return Reading.of(State.UNREACHABLE);
            }
            return new Reading(State.KNOWN, data.get("total_credits").getAsDouble(), data.get("total_usage").getAsDouble());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return Reading.of(State.UNREACHABLE);
        } catch (Exception failure) {
            return Reading.of(State.UNREACHABLE);
        }
    }

    private static boolean number(JsonObject data, String name) {
        JsonElement value = data.get(name);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber();
    }
}
