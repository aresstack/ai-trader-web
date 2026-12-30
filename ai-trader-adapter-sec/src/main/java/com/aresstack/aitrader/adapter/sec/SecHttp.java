package com.aresstack.aitrader.adapter.sec;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.function.Supplier;
import java.util.zip.GZIPInputStream;

/**
 * The one place where the application talks to the SEC. EDGAR is public; the SEC asks automated
 * clients to name themselves in the User-Agent and to stay below ten requests per second. This
 * client sends at most one request every 250 ms.
 */
public final class SecHttp {
    /** One GET request. */
    public interface Transport {
        Response get(URI address) throws IOException, InterruptedException;
    }

    public record Response(int status, String body) {
    }

    private static final String PROGRAM = "AiTrader";
    private static final long PAUSE_MILLIS = 250;
    private final Supplier<String> contact;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL).build();
    private long lastRequest;

    /**
     * @param contact what the user entered as contact for the User-Agent, e.g. a name and mail address;
     *                may be empty, the SEC can then refuse the request
     */
    public SecHttp(Supplier<String> contact) {
        this.contact = contact;
    }

    public synchronized Response get(URI address) throws IOException, InterruptedException {
        long wait = lastRequest + PAUSE_MILLIS - System.currentTimeMillis();
        if (wait > 0) Thread.sleep(wait);
        lastRequest = System.currentTimeMillis();
        HttpRequest request = HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(45))
                .header("User-Agent", userAgent(contact.get())).header("Accept-Encoding", "gzip").GET().build();
        HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
        return new Response(response.statusCode(), text(response));
    }

    /** The figures of all companies are twenty times as long unpacked, so the SEC is asked for packed answers. */
    private static String text(HttpResponse<byte[]> response) throws IOException {
        byte[] body = response.body();
        if (response.headers().firstValue("Content-Encoding").filter("gzip"::equalsIgnoreCase).isPresent()) {
            try (GZIPInputStream unpacked = new GZIPInputStream(new ByteArrayInputStream(body))) {
                body = unpacked.readAllBytes();
            }
        }
        Charset charset = response.headers().firstValue("Content-Type").map(String::toLowerCase)
                .filter(type -> type.contains("charset=iso-8859-1")).isPresent() ? StandardCharsets.ISO_8859_1 : StandardCharsets.UTF_8;
        return new String(body, charset);
    }

    /** Whether requests name a contact; without one the SEC hands out filings and figures, but not its lists and documents. */
    public boolean hasContact() {
        return !userAgent(contact.get()).equals(PROGRAM);
    }

    static String userAgent(String contact) {
        String value = contact == null ? "" : contact.replaceAll("[\\r\\n]+", " ").strip();
        return value.isEmpty() ? PROGRAM : PROGRAM + " " + value;
    }
}
