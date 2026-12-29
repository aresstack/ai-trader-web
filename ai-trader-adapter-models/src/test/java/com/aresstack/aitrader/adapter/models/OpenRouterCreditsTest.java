package com.aresstack.aitrader.adapter.models;

import com.aresstack.aitrader.adapter.models.OpenRouterCredits.State;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Against a service on the loopback interface that answers as OpenRouter's credits request is documented. */
class OpenRouterCreditsTest {
    private HttpServer service;
    private String base;
    private volatile String authorization = "";
    private volatile int status = 200;
    private volatile String answer = "{\"data\":{\"total_credits\":100.5,\"total_usage\":25.75}}";

    @BeforeEach
    void start() throws Exception {
        service = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        service.createContext("/api/v1/credits", exchange -> {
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
    void theCreditIsWhatWasBoughtMinusWhatWasUsed() {
        var reading = OpenRouterCredits.read(base + "/", " synthetic-management-key ");

        assertEquals(State.KNOWN, reading.state());
        assertEquals(74.75, reading.remaining(), 1e-9);
        assertEquals("Bearer synthetic-management-key", authorization);
    }

    @Test
    void aKeyThatMayNotReadTheBillingIsToldApartFromAnUnknownOne() {
        status = 403;
        answer = "{\"error\":{\"message\":\"Only management keys can perform this operation\"}}";
        assertEquals(State.NOT_ALLOWED, OpenRouterCredits.read(base, "synthetic-key").state());

        status = 401;
        assertEquals(State.REFUSED, OpenRouterCredits.read(base, "synthetic-key").state());
    }

    @Test
    void nothingIsGivenAsCreditThatIsNone() {
        assertEquals(State.NO_KEY, OpenRouterCredits.read(base, " ").state());

        answer = "{\"data\":{\"total_credits\":100.5}}";
        assertFalse(OpenRouterCredits.read(base, "synthetic-key").known(), "half an answer");
        answer = "{\"data\":{\"limit_remaining\":12.0,\"usage\":3.0}}";
        assertFalse(OpenRouterCredits.read(base, "synthetic-key").known(), "the limit of a key is not the credit");
        answer = "not json";
        assertEquals(State.UNREACHABLE, OpenRouterCredits.read(base, "synthetic-key").state());
        status = 500;
        assertEquals(State.UNREACHABLE, OpenRouterCredits.read(base, "synthetic-key").state());
        assertEquals(State.UNREACHABLE, OpenRouterCredits.read("http://127.0.0.1:1/api/v1", "synthetic-key").state());
    }

    @Test
    void onlyOpenRouterIsAsked() {
        assertTrue(OpenRouterCredits.offeredBy("https://openrouter.ai/api/v1"));
        assertFalse(OpenRouterCredits.offeredBy("http://localhost:11434/v1"));
        assertFalse(OpenRouterCredits.offeredBy("https://notopenrouter.ai/api/v1"));
        assertFalse(OpenRouterCredits.offeredBy("not an address"));
        assertFalse(OpenRouterCredits.offeredBy(null));
    }
}
