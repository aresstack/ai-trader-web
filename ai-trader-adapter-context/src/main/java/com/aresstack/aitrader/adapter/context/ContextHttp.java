package com.aresstack.aitrader.adapter.context;

import com.aresstack.aitrader.application.sources.Unreached;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The one HTTP client of the context sources. It names the application, keeps the pause a provider asks for
 * between two requests to its host and never writes an address to a log, because some providers want the
 * access key inside it.
 */
public final class ContextHttp {
    /** One request; {@code body} null means GET. */
    public record Request(URI address, Map<String, String> headers, String body) {
        public Request {
            headers = headers == null ? Map.of() : Map.copyOf(headers);
        }

        public static Request get(URI address) {
            return new Request(address, Map.of(), null);
        }

        public static Request get(URI address, Map<String, String> headers) {
            return new Request(address, headers, null);
        }
    }

    /** @param headers response headers with lower-case names, first value each */
    public record Response(int status, String body, Map<String, String> headers) {
        public Response(int status, String body) {
            this(status, body, Map.of());
        }

        public Response {
            body = body == null ? "" : body;
            headers = headers == null ? Map.of() : Map.copyOf(headers);
        }
    }

    public interface Transport {
        Response send(Request request) throws IOException, InterruptedException;
    }

    private static final int MAX_BYTES = 8_000_000;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL).build();
    private final Map<String, Long> pauses = new ConcurrentHashMap<>();
    private final Map<String, Object> locks = new ConcurrentHashMap<>();
    private final Map<String, Long> last = new ConcurrentHashMap<>();

    /** At least this long between two requests to the host; without an entry one second. */
    public ContextHttp pause(String host, Duration between) {
        pauses.put(host, between.toMillis());
        return this;
    }

    public Response send(Request request) throws IOException, InterruptedException {
        String host = request.address().getHost() == null ? "" : request.address().getHost();
        synchronized (locks.computeIfAbsent(host, key -> new Object())) {
            long wait = last.getOrDefault(host, 0L) + pauses.getOrDefault(host, 1_000L) - System.currentTimeMillis();
            if (wait > 0) Thread.sleep(wait);
            last.put(host, System.currentTimeMillis());
            HttpRequest.Builder builder = HttpRequest.newBuilder(request.address()).timeout(Duration.ofSeconds(60))
                    .header("User-Agent", "AiTrader").header("Accept-Encoding", "identity");
            request.headers().forEach(builder::header);
            if (request.body() == null) builder.GET();
            else builder.POST(HttpRequest.BodyPublishers.ofString(request.body(), StandardCharsets.UTF_8));
            HttpResponse<byte[]> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
            byte[] body = response.body() == null ? new byte[0] : response.body();
            if (body.length > MAX_BYTES) throw new IOException("Antwort ist zu groß.");
            Map<String, String> headers = new LinkedHashMap<>();
            response.headers().map().forEach((name, values) -> {
                if (!values.isEmpty()) headers.put(name.toLowerCase(java.util.Locale.ROOT), values.get(0));
            });
            return new Response(response.statusCode(), new String(body, StandardCharsets.UTF_8), headers);
        }
    }

    /** Sends and turns every transport failure into a message for the reader that names the provider, not the address. */
    static Response ask(Transport transport, Request request, String provider) {
        try {
            return transport.send(request);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(provider + ": Abruf abgebrochen.");
        } catch (IOException | RuntimeException failure) {
            throw new IllegalStateException(Unreached.describe(provider, failure));
        }
    }

    static String encode(String value) {
        return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
