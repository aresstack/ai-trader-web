package com.aresstack.aitrader.adapter.comdirect;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Keeps the comdirect web session alive while AiTrader is open. The ProTrader server ends the
 * TBMX stream with "Session closed by User" when the web session behind it idles out (observed
 * after about ten minutes); the WebSocket echo probes do not count as activity. The browser
 * page would normally refresh the session with authenticated requests, so this does the same:
 * one authenticated GET of the ProTrader page per interval, with the session cookies the login
 * produced. Cookies never reach the log; only status codes and timing do.
 */
public final class SessionKeepAlive implements AutoCloseable {
    private static final System.Logger LOG = System.getLogger("com.aresstack.aitrader.adapter.comdirect.session");

    /** Outcome of one keep-alive request, for diagnostics and the UI. */
    public record Result(Instant at, int status, boolean sessionLost, long millis, String detail) { }

    private final HttpClient http;
    private final URI target;
    private final String cookieHeader;
    private final Duration interval;
    private final Consumer<Result> listener;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("comdirect-keep-alive").factory());
    private volatile Instant lastSuccess;

    public SessionKeepAlive(URI target, String cookieHeader, Duration interval, Consumer<Result> listener) {
        this(HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(15)).build(),
                target, cookieHeader, interval, listener);
    }

    SessionKeepAlive(HttpClient http, URI target, String cookieHeader, Duration interval, Consumer<Result> listener) {
        this.http = http;
        this.target = target;
        this.cookieHeader = cookieHeader;
        this.interval = interval;
        this.listener = listener == null ? result -> { } : listener;
    }

    public void start() {
        LOG.log(System.Logger.Level.INFO, "Session keep-alive every {0} s against {1}", interval.toSeconds(), target.getHost() + target.getPath());
        scheduler.scheduleWithFixedDelay(this::touch, interval.toMillis(), interval.toMillis(), TimeUnit.MILLISECONDS);
    }

    public Instant lastSuccess() {
        return lastSuccess;
    }

    /** One authenticated request; a redirect to a login page means the session is already gone. */
    Result touch() {
        long started = System.nanoTime();
        Result result;
        try {
            HttpRequest request = HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(20))
                    .header("Cookie", cookieHeader).header("Accept", "text/html,application/json;q=0.9,*/*;q=0.8")
                    .header("User-Agent", "Mozilla/5.0 AiTrader").GET().build();
            HttpResponse<Void> response = http.send(request, HttpResponse.BodyHandlers.discarding());
            long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            String location = response.headers().firstValue("Location").orElse("");
            boolean lost = response.statusCode() == 401 || response.statusCode() == 403
                    || (response.statusCode() / 100 == 3 && location.toLowerCase().contains("login"));
            result = new Result(Instant.now(), response.statusCode(), lost, millis,
                    lost ? "redirected to login" : response.statusCode() / 100 == 3 ? "redirect to " + hostOf(location) : "ok");
            if (!lost && response.statusCode() < 400) lastSuccess = result.at();
            LOG.log(lost ? System.Logger.Level.WARNING : System.Logger.Level.INFO, "Session keep-alive HTTP {0} in {1} ms{2}",
                    response.statusCode(), millis, lost ? " - session lost" : "");
        } catch (Exception failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            result = new Result(Instant.now(), 0, false, millis, failure.getClass().getSimpleName());
            LOG.log(System.Logger.Level.WARNING, "Session keep-alive failed after {0} ms: {1}", millis, failure.getClass().getSimpleName());
        }
        listener.accept(result);
        return result;
    }

    private static String hostOf(String location) {
        try {
            String host = URI.create(location).getHost();
            return host == null ? "same host" : host;
        } catch (IllegalArgumentException invalid) {
            return "unknown";
        }
    }

    @Override public void close() {
        scheduler.shutdownNow();
        LOG.log(System.Logger.Level.INFO, "Session keep-alive stopped");
    }
}
