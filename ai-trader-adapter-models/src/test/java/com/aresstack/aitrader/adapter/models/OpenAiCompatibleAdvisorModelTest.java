package com.aresstack.aitrader.adapter.models;

import com.aresstack.aitrader.adapter.models.OpenAiCompatibleAdvisorModel.Access;
import com.aresstack.aitrader.application.advisors.AdvisorModel;
import com.aresstack.aitrader.application.advisors.AdvisorModelException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Against a service on the loopback interface that answers as the chat-completions protocol says. */
class OpenAiCompatibleAdvisorModelTest {
    private static final String KEY = "sk-test-0123456789";

    private HttpServer service;
    private String base;
    private volatile String authorization = "";
    private volatile String body = "";
    private volatile int status = 200;
    private volatile String answer = "";

    @BeforeEach
    void start() throws Exception {
        service = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        service.createContext("/v1/chat/completions", exchange -> {
            authorization = String.valueOf(exchange.getRequestHeaders().getFirst("Authorization"));
            body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] bytes = answer.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", status == 200 ? "text/event-stream" : "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        service.createContext("/v1/models", exchange -> {
            byte[] bytes = "{\"data\":[{\"id\":\"zeta/large\"},{\"id\":\"Alpha/fast\"}]}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        service.start();
        base = "http://127.0.0.1:" + service.getAddress().getPort() + "/v1";
    }

    @AfterEach
    void stop() {
        service.stop(0);
    }

    @Test
    void theAnswerArrivesPieceByPieceAndTheKeyTravelsOnlyInTheHeader() {
        answer = ": OPENROUTER PROCESSING\n\n"
                + "data: {\"choices\":[{\"delta\":{\"role\":\"assistant\",\"content\":\"Guten \"}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{\"content\":\"Morgen.\"}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\n"
                + "data: [DONE]\n\n";
        List<String> pieces = new ArrayList<>();
        AdvisorModel model = new OpenAiCompatibleAdvisorModel(() -> new Access(base, "alpha/fast", KEY));

        String text = model.reply(new AdvisorModel.Request("handel", "Du bist der Handelsberater.",
                List.of(new AdvisorModel.Turn(true, "Hallo"), new AdvisorModel.Turn(false, "Ja?"),
                        new AdvisorModel.Turn(true, "Guten Morgen"))), pieces::add, () -> false);

        assertEquals("Guten Morgen.", text);
        assertEquals(List.of("Guten ", "Morgen."), pieces);
        assertEquals("Bearer " + KEY, authorization);
        assertFalse(body.contains(KEY));
        assertTrue(body.contains("\"model\":\"alpha/fast\""), body);
        assertTrue(body.contains("\"stream\":true"), body);
        assertTrue(body.indexOf("Du bist der Handelsberater.") < body.indexOf("Hallo")
                && body.indexOf("Hallo") < body.indexOf("Ja?") && body.indexOf("Ja?") < body.indexOf("Guten Morgen"), body);
    }

    @Test
    void aRefusedKeyIsExplainedInGermanWithoutNamingIt() {
        status = 401;
        answer = "{\"error\":{\"message\":\"Invalid key " + KEY + "\",\"code\":401}}";
        AdvisorModel model = new OpenAiCompatibleAdvisorModel(() -> new Access(base, "alpha/fast", KEY));

        AdvisorModelException failure = assertThrows(AdvisorModelException.class,
                () -> model.reply(new AdvisorModel.Request("handel", "Brief", List.of(new AdvisorModel.Turn(true, "Hallo"))),
                        piece -> { }, () -> false));

        assertEquals("Der Dienst lehnt den Schlüssel ab. Prüfe den Eintrag in KeePass.", failure.getMessage());
    }

    @Test
    void withoutAModelTheCallSaysWhereToSetOneAndAsksNobody() {
        AdvisorModel model = new OpenAiCompatibleAdvisorModel(() -> new Access(base, "", KEY));

        AdvisorModelException failure = assertThrows(AdvisorModelException.class,
                () -> model.reply(new AdvisorModel.Request("handel", "Brief", List.of()), piece -> { }, () -> false));

        assertTrue(failure.getMessage().contains("kein Sprachmodell eingerichtet"));
        assertEquals("", authorization);
    }

    @Test
    void theModelsOfTheServiceAreListedInAlphabeticalOrder() {
        assertEquals(List.of("Alpha/fast", "zeta/large"), OpenAiCompatibleAdvisorModel.models(new Access(base, "", KEY)));
    }

    @Test
    void anAccessNeverPrintsItsKey() {
        assertFalse(new Access(base, "alpha/fast", KEY).toString().contains(KEY));
    }
}
