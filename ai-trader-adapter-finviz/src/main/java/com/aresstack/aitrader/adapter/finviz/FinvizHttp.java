package com.aresstack.aitrader.adapter.finviz;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * The one place where the application talks to Finviz over the network. Readers take a
 * {@link Transport} so tests can replace it and every request stays countable.
 */
public final class FinvizHttp {
    /** One GET request. */
    public interface Transport {
        Response get(URI address) throws IOException, InterruptedException;
    }

    public record Response(int status, String body) {
    }

    private FinvizHttp() {
    }

    /** A plain HTTPS GET that identifies the application and gives up after 45 seconds. */
    public static Response get(URI address) throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build();
        HttpRequest request = HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(45)).header("User-Agent", "AiTrader").GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        return new Response(response.statusCode(), response.body());
    }
}
