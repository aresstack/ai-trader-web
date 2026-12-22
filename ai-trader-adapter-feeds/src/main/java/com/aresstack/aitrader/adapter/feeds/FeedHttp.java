package com.aresstack.aitrader.adapter.feeds;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Plain GET for feeds. The client names itself, asks one host at most once per second and reads
 * nothing but the feed address it was given.
 */
public final class FeedHttp implements FeedNews.Transport {
    private static final long PAUSE_MILLIS = 1_000;
    private static final int MAX_CHARS = 5_000_000;
    private final Function<URI, String> userAgent;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL).build();
    private final Map<String, Object> hostLocks = new ConcurrentHashMap<>();
    private final Map<String, Long> lastRequest = new ConcurrentHashMap<>();

    /** @param userAgent name sent to a host; some publishers ask for a contact in it */
    public FeedHttp(Function<URI, String> userAgent) {
        this.userAgent = userAgent == null ? address -> "AiTrader" : userAgent;
    }

    @Override public FeedNews.Response get(URI address) throws IOException, InterruptedException {
        String host = address.getHost() == null ? "" : address.getHost();
        synchronized (hostLocks.computeIfAbsent(host, key -> new Object())) {
            long wait = lastRequest.getOrDefault(host, 0L) + PAUSE_MILLIS - System.currentTimeMillis();
            if (wait > 0) Thread.sleep(wait);
            lastRequest.put(host, System.currentTimeMillis());
            String agent = userAgent.apply(address);
            HttpRequest request = HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(20))
                    .header("User-Agent", agent == null || agent.isBlank() ? "AiTrader" : agent)
                    .header("Accept", "application/rss+xml, application/atom+xml, application/xml, text/xml")
                    .header("Accept-Encoding", "identity").GET().build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            String body = response.body() == null ? "" : response.body();
            if (body.length() > MAX_CHARS) throw new IOException("Feed ist zu groß.");
            return new FeedNews.Response(response.statusCode(), body);
        }
    }
}
