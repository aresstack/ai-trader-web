package com.aresstack.aitrader.adapter.models;

import com.aresstack.aitrader.application.background.ModelPrice;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * What the models of a service charge. OpenRouter puts the prices into its list of models, in US dollars for one
 * token; that list is open to everybody, so no key is sent. A service on this computer or in the own network costs
 * nothing. Of any other service nothing is known, and {@link ModelPrice#UNKNOWN} says so.
 *
 * <p>The list is asked for once a day; when it cannot be reached, the last one stays valid and the next question
 * tries again after ten minutes.
 */
final class ModelPrices {
    private static final Duration PATIENCE = Duration.ofSeconds(20);
    private static final Duration VALID = Duration.ofDays(1);
    private static final Duration AGAIN = Duration.ofMinutes(10);

    private final Clock clock;
    private String asked = "";
    private Instant next = Instant.MIN;
    private Map<String, ModelPrice> prices = Map.of();

    ModelPrices(Clock clock) {
        this.clock = clock;
    }

    /** The price of a model at a service. Blocks when the list has to be fetched. */
    synchronized ModelPrice of(String baseUrl, String model) {
        if (atHome(baseUrl)) return ModelPrice.FREE;
        Instant now = clock.instant();
        if (!asked.equals(baseUrl)) {
            asked = baseUrl;
            prices = Map.of();
            next = Instant.MIN;
        }
        if (!now.isBefore(next)) {
            Map<String, ModelPrice> read = read(baseUrl);
            if (!read.isEmpty()) prices = read;
            next = now.plus(read.isEmpty() ? AGAIN : VALID);
        }
        ModelPrice price = prices.get(model.toLowerCase(Locale.ROOT));
        if (price == null) {
            // "vendor/model:variant": the variant is a way of routing the same model, unless the list has its own entry.
            int variant = model.indexOf(':');
            if (variant > 0) price = prices.get(model.substring(0, variant).toLowerCase(Locale.ROOT));
        }
        return price == null ? ModelPrice.UNKNOWN : price;
    }

    /** Whether a service runs on this computer or in the own network, where nobody writes a bill. */
    static boolean atHome(String baseUrl) {
        try {
            String host = URI.create(baseUrl.strip()).getHost();
            if (host == null) return false;
            String name = host.toLowerCase(Locale.ROOT);
            if (name.equals("localhost") || name.endsWith(".localhost") || name.endsWith(".local") || name.endsWith(".fritz.box")) return true;
            // Only a written-out address is looked at, no name is resolved for this.
            boolean address = name.startsWith("[") || name.matches("[0-9.]+");
            if (!address) return !name.contains(".");
            InetAddress ip = InetAddress.getByName(name);
            return ip.isLoopbackAddress() || ip.isSiteLocalAddress() || ip.isLinkLocalAddress();
        } catch (Exception malformed) {
            return false;
        }
    }

    private static Map<String, ModelPrice> read(String baseUrl) {
        try {
            String base = baseUrl.strip();
            while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
            HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/models")).timeout(PATIENCE)
                    .header("Accept", "application/json").GET().build();
            HttpResponse<String> answer = HttpClient.newBuilder().connectTimeout(PATIENCE).build()
                    .send(request, HttpResponse.BodyHandlers.ofString());
            return answer.statusCode() == 200 ? parse(answer.body()) : Map.of();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return Map.of();
        } catch (Exception failure) {
            return Map.of();
        }
    }

    static Map<String, ModelPrice> parse(String json) {
        JsonElement document = JsonParser.parseString(json);
        if (!document.isJsonObject() || !document.getAsJsonObject().has("data")
                || !document.getAsJsonObject().get("data").isJsonArray()) return Map.of();
        Map<String, ModelPrice> prices = new HashMap<>();
        for (JsonElement entry : document.getAsJsonObject().getAsJsonArray("data")) {
            if (!entry.isJsonObject()) continue;
            JsonObject model = entry.getAsJsonObject();
            if (!model.has("id") || !model.has("pricing") || !model.get("pricing").isJsonObject()) continue;
            JsonObject pricing = model.getAsJsonObject("pricing");
            double question = perMillion(pricing.get("prompt"));
            double answer = perMillion(pricing.get("completion"));
            // "-1" stands for a price that depends on where the question goes: not known before.
            if (Double.isNaN(question) || Double.isNaN(answer) || question < 0 || answer < 0) continue;
            prices.put(model.get("id").getAsString().toLowerCase(Locale.ROOT), new ModelPrice(question, answer));
        }
        return prices;
    }

    private static double perMillion(JsonElement price) {
        try {
            return price == null || !price.isJsonPrimitive() ? Double.NaN : Double.parseDouble(price.getAsString()) * 1_000_000;
        } catch (NumberFormatException unreadable) {
            return Double.NaN;
        }
    }
}
