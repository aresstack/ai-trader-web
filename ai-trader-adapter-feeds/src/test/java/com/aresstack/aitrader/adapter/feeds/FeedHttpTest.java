package com.aresstack.aitrader.adapter.feeds;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Asks a server of its own on this computer; nothing outside. */
class FeedHttpTest {
    @Test
    void theAnswerTellsWhereItCameFromAndOnlyAPageMayBeAPage() throws Exception {
        List<String> accepted = new CopyOnWriteArrayList<>();
        List<String> agents = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/alt", exchange -> {
            exchange.getResponseHeaders().add("Location", "/neu/seite.html");
            exchange.sendResponseHeaders(301, -1);
            exchange.close();
        });
        server.createContext("/neu", exchange -> {
            accepted.add(exchange.getRequestHeaders().getFirst("Accept"));
            agents.add(exchange.getRequestHeaders().getFirst("User-Agent"));
            byte[] body = "<html>Märkte</html>".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            String host = "http://127.0.0.1:" + server.getAddress().getPort();
            FeedHttp http = new FeedHttp(address -> "Probe").pause("127.0.0.1", java.time.Duration.ZERO);
            FeedNews.Response page = http.page(URI.create(host + "/alt"));
            assertEquals(200, page.status());
            assertEquals(URI.create(host + "/neu/seite.html"), page.from());
            assertEquals("<html>Märkte</html>", page.body());
            http.get(URI.create(host + "/neu/feed"));
            assertTrue(accepted.get(0).contains("text/html"));
            assertFalse(accepted.get(1).contains("text/html"));
            assertEquals(List.of("Probe", "Probe"), agents);
        } finally {
            server.stop(0);
        }
    }
}
