package com.aresstack.aitrader.adapter.models;

import com.aresstack.aitrader.adapter.models.OpenRouterKey.Reading;
import com.aresstack.aitrader.adapter.models.OpenRouterKey.State;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Against a service on the loopback interface that answers as OpenRouter's request about a key is documented. */
class OpenRouterKeyTest {
    private HttpServer service;
    private String base;
    private volatile String authorization = "";
    private volatile int status = 200;
    private volatile String answer = "{\"data\":{\"label\":\"synthetic\",\"limit\":null,\"limit_remaining\":null,\"usage\":3.5,\"is_free_tier\":false,"
            + "\"is_management_key\":false}}";

    @BeforeEach
    void start() throws Exception {
        service = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        service.createContext("/api/v1/key", exchange -> {
            authorization = String.valueOf(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] bytes = answer.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        service.start();
        base = "http://127.0.0.1:" + service.getAddress().getPort() + "/api/v1";
    }

    @AfterEach
    void stop() {
        service.stop(0);
    }

    @Test
    void aKeyWithoutLimitWorks() {
        Reading reading = OpenRouterKey.read(base, " synthetic-key ");

        assertEquals(State.WORKS, reading.state());
        assertNull(reading.left());
        assertTrue(reading.paid());
        assertEquals("Bearer synthetic-key", authorization);
    }

    @Test
    void theLimitOfAKeyIsToldAndCanBeUsedUp() {
        answer = "{\"data\":{\"limit\":10,\"limit_remaining\":2.25,\"usage\":7.75,\"is_free_tier\":false}}";
        assertEquals(new Reading(State.WORKS, 2.25, true), OpenRouterKey.read(base, "synthetic-key"));

        answer = "{\"data\":{\"limit\":10,\"limit_remaining\":0,\"usage\":10,\"is_free_tier\":false}}";
        assertEquals(State.USED_UP, OpenRouterKey.read(base, "synthetic-key").state());
    }

    @Test
    void anAccountThatNeverPaidIsToldApart() {
        answer = "{\"data\":{\"limit_remaining\":null,\"usage\":0,\"is_free_tier\":true}}";
        Reading reading = OpenRouterKey.read(base, "synthetic-key");

        assertEquals(State.WORKS, reading.state());
        assertFalse(reading.paid());
    }

    @Test
    void aKeyThatAnswersNothingIsNamedByItsReason() {
        assertEquals(State.NO_KEY, OpenRouterKey.read(base, " ").state());
        assertEquals(State.NO_KEY, OpenRouterKey.read(base, null).state());

        answer = "{\"data\":{\"usage\":0,\"is_management_key\":true}}";
        assertEquals(State.MANAGEMENT, OpenRouterKey.read(base, "synthetic-key").state());

        status = 401;
        answer = "{\"error\":{\"message\":\"No auth credentials found\"}}";
        assertEquals(State.REFUSED, OpenRouterKey.read(base, "synthetic-key").state());
    }

    @Test
    void whateverElseComesBackSaysNothingAboutTheKey() {
        answer = "not json";
        assertEquals(State.UNREACHABLE, OpenRouterKey.read(base, "synthetic-key").state());
        answer = "[]";
        assertEquals(State.UNREACHABLE, OpenRouterKey.read(base, "synthetic-key").state());
        answer = "{\"data\":\"synthetic\"}";
        assertEquals(State.UNREACHABLE, OpenRouterKey.read(base, "synthetic-key").state());
        status = 500;
        assertEquals(State.UNREACHABLE, OpenRouterKey.read(base, "synthetic-key").state());
        assertEquals(State.UNREACHABLE, OpenRouterKey.read("http://127.0.0.1:1/api/v1", "synthetic-key").state());
        assertEquals(State.UNREACHABLE, OpenRouterKey.read("not an address", "synthetic-key").state());
    }
}
