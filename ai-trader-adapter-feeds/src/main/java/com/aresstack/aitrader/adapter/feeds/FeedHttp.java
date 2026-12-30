package com.aresstack.aitrader.adapter.feeds;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Plain GET for feeds. The client names itself, asks one host at most once per second and reads
 * nothing but the address it was given.
 */
public final class FeedHttp implements FeedNews.Transport {
    private static final long PAUSE_MILLIS = 1_000;
    private static final int MAX_CHARS = 5_000_000;
    private static final String FEEDS = "application/rss+xml, application/atom+xml, application/xml, text/xml";
    private final Function<URI, String> userAgent;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL).build();
    private final Map<String, Object> hostLocks = new ConcurrentHashMap<>();
    private final Map<String, Long> lastRequest = new ConcurrentHashMap<>();

    private final Map<String, Long> pauses = new ConcurrentHashMap<>();

    /** A host that asks for more room between two requests than the usual second. */
    public FeedHttp pause(String host, Duration between) {
        pauses.put(host, between.toMillis());
        return this;
    }

    /** @param userAgent name sent to a host; some publishers ask for a contact in it */
    public FeedHttp(Function<URI, String> userAgent) {
        this.userAgent = userAgent == null ? address -> "AiTrader" : userAgent;
    }

    @Override public FeedNews.Response get(URI address) throws IOException, InterruptedException {
        return get(address, FEEDS);
    }

    @Override public FeedNews.Response page(URI address) throws IOException, InterruptedException {
        return get(address, FEEDS + ", text/html;q=0.8, application/xhtml+xml;q=0.8");
    }

    private FeedNews.Response get(URI address, String accepted) throws IOException, InterruptedException {
        String host = address.getHost() == null ? "" : address.getHost();
        synchronized (hostLocks.computeIfAbsent(host, key -> new Object())) {
            long wait = lastRequest.getOrDefault(host, 0L) + pauses.getOrDefault(host, PAUSE_MILLIS) - System.currentTimeMillis();
            if (wait > 0) Thread.sleep(wait);
            lastRequest.put(host, System.currentTimeMillis());
            String agent = userAgent.apply(address);
            HttpRequest request = HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(20))
                    .header("User-Agent", agent == null || agent.isBlank() ? "AiTrader" : agent)
                    .header("Accept", accepted)
                    .header("Accept-Encoding", "identity").GET().build();
            HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            byte[] body = response.body() == null ? new byte[0] : response.body();
            if (body.length > MAX_CHARS) throw new IOException("Feed ist zu groß.");
            return new FeedNews.Response(response.statusCode(),
                    decode(body, response.headers().firstValue("Content-Type").orElse("")), response.uri());
        }
    }

    /**
     * Text of a feed in the encoding it names: a byte order mark first, then the HTTP header, then
     * the XML declaration, UTF-8 when none of them says anything.
     */
    static String decode(byte[] body, String contentType) {
        if (body.length >= 3 && (body[0] & 0xFF) == 0xEF && (body[1] & 0xFF) == 0xBB && (body[2] & 0xFF) == 0xBF) {
            return new String(body, 3, body.length - 3, StandardCharsets.UTF_8);
        }
        if (body.length >= 2 && (body[0] & 0xFF) == 0xFE && (body[1] & 0xFF) == 0xFF) return new String(body, StandardCharsets.UTF_16);
        if (body.length >= 2 && (body[0] & 0xFF) == 0xFF && (body[1] & 0xFF) == 0xFE) return new String(body, StandardCharsets.UTF_16);
        Charset named = charset(CHARSET.matcher(contentType == null ? "" : contentType));
        if (named == null) {
            String head = new String(body, 0, Math.min(body.length, 200), StandardCharsets.ISO_8859_1);
            named = charset(ENCODING.matcher(head));
        }
        return new String(body, named == null ? StandardCharsets.UTF_8 : named);
    }

    private static final Pattern CHARSET = Pattern.compile("charset\\s*=\\s*\"?([A-Za-z0-9._:-]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern ENCODING = Pattern.compile("^\\s*<\\?xml[^>]*encoding\\s*=\\s*[\"']([A-Za-z0-9._:-]+)[\"']");

    private static Charset charset(Matcher matcher) {
        if (!matcher.find()) return null;
        try {
            return Charset.forName(matcher.group(1));
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }
}
