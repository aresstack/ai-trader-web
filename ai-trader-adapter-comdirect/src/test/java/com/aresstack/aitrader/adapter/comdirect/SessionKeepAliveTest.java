package com.aresstack.aitrader.adapter.comdirect;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class SessionKeepAliveTest {
    @Test void sendsAuthenticatedRequestsPeriodicallyAndDetectsALostSession() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        List<String> cookies = new CopyOnWriteArrayList<>();
        AtomicInteger hits = new AtomicInteger();
        server.createContext("/ptr/", exchange -> {
            cookies.add(exchange.getRequestHeaders().getFirst("Cookie"));
            int hit = hits.incrementAndGet();
            if (hit >= 3) {
                exchange.getResponseHeaders().add("Location", "https://kunde.comdirect.de/lp/wt/login?reason=timeout");
                exchange.sendResponseHeaders(302, -1);
            } else {
                exchange.sendResponseHeaders(200, -1);
            }
            exchange.close();
        });
        server.start();
        List<SessionKeepAlive.Result> results = new CopyOnWriteArrayList<>();
        try (SessionKeepAlive keepAlive = new SessionKeepAlive(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/ptr/"),
                "JSESSIONID=secret; qSession=abc", Duration.ofMillis(150), results::add)) {
            keepAlive.start();
            long deadline = System.currentTimeMillis() + 5_000;
            while (results.size() < 3 && System.currentTimeMillis() < deadline) Thread.sleep(50);
            assertTrue(results.size() >= 3, "three keep-alive requests within the window");
            assertEquals(200, results.get(0).status());
            assertFalse(results.get(0).sessionLost());
            assertNotNull(keepAlive.lastSuccess(), "successful touches are remembered");
            SessionKeepAlive.Result lost = results.get(2);
            assertEquals(302, lost.status());
            assertTrue(lost.sessionLost(), "redirect to login means the session is gone");
            assertTrue(cookies.stream().allMatch("JSESSIONID=secret; qSession=abc"::equals), "every request carries the session cookies");
        } finally {
            server.stop(0);
        }
    }

    @Test void reportsUnreachableServersWithoutThrowing() {
        try (SessionKeepAlive keepAlive = new SessionKeepAlive(URI.create("http://127.0.0.1:1/ptr/"), "x=y", Duration.ofMinutes(5), null)) {
            SessionKeepAlive.Result result = keepAlive.touch();
            assertEquals(0, result.status());
            assertFalse(result.sessionLost());
            assertFalse(result.detail().isBlank());
        }
    }
}
