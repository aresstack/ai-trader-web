package com.aresstack.aitrader.adapter.finviz.shared;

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

    /** Finviz allows a member account 10 export requests in any 5 seconds, over all endpoints together. */
    private static final int BUDGET_REQUESTS = 8;
    private static final long BUDGET_WINDOW_MILLIS = 5_000;
    private static final java.util.ArrayDeque<Long> RECENT = new java.util.ArrayDeque<>();

    /** Waits until another request fits the account's budget; every reader in this module shares it. */
    static void awaitBudget() throws InterruptedException {
        while (true) {
            long wait;
            synchronized (RECENT) {
                long now = System.currentTimeMillis();
                while (!RECENT.isEmpty() && now - RECENT.peekFirst() >= BUDGET_WINDOW_MILLIS) RECENT.removeFirst();
                if (RECENT.size() < BUDGET_REQUESTS) {
                    RECENT.addLast(now);
                    return;
                }
                wait = BUDGET_WINDOW_MILLIS - (now - RECENT.peekFirst());
            }
            Thread.sleep(Math.max(wait, 50));
        }
    }

    /**
     * A plain HTTPS GET that identifies the application, keeps to the shared request budget and
     * gives up after 45 seconds.
     */
    public static Response get(URI address) throws IOException, InterruptedException {
        awaitBudget();
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build();
        HttpRequest request = HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(45)).header("User-Agent", "AiTrader").GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        return new Response(response.statusCode(), response.body());
    }
}
