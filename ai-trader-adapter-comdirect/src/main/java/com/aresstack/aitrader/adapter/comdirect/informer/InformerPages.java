package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.sources.Unreached;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Reads public pages of the comdirect Informer for every part of the program that needs one: a single request at a
 * time, a pause between two of them, and a rest for everybody once the site has refused one. So the site sees one
 * quiet visitor, however many windows want something from it.
 *
 * <p>The requests are plain ones without login, cookies or browser. A refusal is the site's answer and is never
 * tried another way.
 */
public final class InformerPages {
    public static final Duration PAUSE = Duration.ofSeconds(2);
    /** Nobody asks again for so long after a refusal. */
    public static final Duration REST = Duration.ofMinutes(30);

    /**
     * @param status  HTTP status; a refusal never arrives here, see {@link Refused}
     * @param address the address the answer finally came from, after redirects
     */
    public record Page(int status, String body, URI address) {
        public Page {
            body = body == null ? "" : body;
        }

        public boolean found() {
            return status == 200;
        }
    }

    /** One GET request that follows redirects. */
    public interface Transport {
        Page get(URI address) throws IOException, InterruptedException;
    }

    /** Waits between two requests; replaced in tests. */
    public interface Pause {
        void await(Duration time) throws InterruptedException;
    }

    /** The site refused this request or an earlier one and the rest is not over yet; the message is meant for the user. */
    public static final class Refused extends IllegalStateException {
        Refused(String message) {
            super(message);
        }
    }

    private final Transport transport;
    private final Clock clock;
    private final Pause pause;
    /** Fair, so a long list of one reader lets the single page of another in between. */
    private final ReentrantLock turn = new ReentrantLock(true);
    private Instant last;
    private Instant restsUntil;

    public InformerPages(Clock clock) {
        this(InformerPages::get, clock, time -> Thread.sleep(time.toMillis()));
    }

    public InformerPages(Transport transport, Clock clock, Pause pause) {
        this.transport = Objects.requireNonNull(transport, "transport");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.pause = Objects.requireNonNull(pause, "pause");
    }

    /** The one reader of the program; whoever needs it first makes it. */
    public static synchronized InformerPages of(ResearchServices services, Clock clock) {
        return services.find(InformerPages.class).orElseGet(() -> {
            InformerPages pages = new InformerPages(clock);
            services.provide(InformerPages.class, pages);
            return pages;
        });
    }

    /**
     * Waits for its turn and reads the page.
     *
     * @throws Refused               when the site refuses, or has refused somebody less than {@link #REST} ago
     * @throws IllegalStateException when no answer came; the message says why in words for the user
     */
    public Page read(URI address) {
        turn.lock();
        boolean asked = false;
        try {
            Instant now = clock.instant();
            if (restsUntil != null && now.isBefore(restsUntil)) {
                throw new Refused("comdirect hat den Abruf abgelehnt; der nächste Versuch folgt frühestens in "
                        + Math.max(1, Duration.between(now, restsUntil).toMinutes()) + " Minuten.");
            }
            if (last != null) {
                Duration left = PAUSE.minus(Duration.between(last, now));
                // A clock set back must not make anybody wait for hours.
                if (left.isPositive()) pause.await(left.compareTo(PAUSE) > 0 ? PAUSE : left);
            }
            asked = true;
            Page page = transport.get(address);
            if (page.status() == 403 || page.status() == 429) {
                restsUntil = clock.instant().plus(REST);
                throw new Refused("comdirect lehnt den Abruf ab (HTTP " + page.status() + ").");
            }
            return page;
        } catch (IOException unreachable) {
            throw new IllegalStateException(Unreached.describe("comdirect", unreachable));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Der Abruf wurde abgebrochen.");
        } finally {
            if (asked) last = clock.instant();
            turn.unlock();
        }
    }

    private static Page get(URI address) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(45)).header("User-Agent", "AiTrader")
                .header("Accept", "text/html").header("Accept-Language", "de").GET().build();
        HttpResponse<String> response = Client.SHARED.send(request, HttpResponse.BodyHandlers.ofString());
        return new Page(response.statusCode(), response.body(), response.uri());
    }

    /** Made with the first request only. */
    private static final class Client {
        static final HttpClient SHARED = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build();
    }
}
