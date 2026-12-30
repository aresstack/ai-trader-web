package com.aresstack.aitrader.adapter.models;

import com.aresstack.aitrader.adapter.models.OpenAiCompatibleAdvisorModel.Access;
import com.aresstack.aitrader.application.advisors.AdvisorModel;
import com.aresstack.aitrader.application.advisors.AdvisorModelException;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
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
    /** Answers in the order of the requests; once empty, {@link #answer} is given. */
    private final java.util.Queue<String> answers = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private final List<String> bodies = new java.util.concurrent.CopyOnWriteArrayList<>();

    @BeforeEach
    void start() throws Exception {
        service = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        service.createContext("/v1/chat/completions", exchange -> {
            authorization = String.valueOf(exchange.getRequestHeaders().getFirst("Authorization"));
            body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            bodies.add(body);
            String next = answers.poll();
            byte[] bytes = (next == null ? answer : next).getBytes(StandardCharsets.UTF_8);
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
    void theModelLooksThingsUpWithTheDesksToolsBeforeItAnswers() {
        answers.add("data: {\"choices\":[{\"delta\":{\"role\":\"assistant\",\"content\":\"Ich sehe nach.\"}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"call_1\",\"type\":\"function\","
                + "\"function\":{\"name\":\"view_read\",\"arguments\":\"{\\\"panel\\\":\\\"news\\\",\\\"rows\\\":3}\"}}]}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"tool_calls\"}]}\n\ndata: [DONE]\n\n");
        answers.add("data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"call_2\",\"type\":\"function\","
                + "\"function\":{\"name\":\"view_point\",\"arguments\":\"{}\"}}]}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"tool_calls\"}]}\n\ndata: [DONE]\n\n");
        answers.add("data: {\"choices\":[{\"delta\":{\"content\":\"Zwei Meldungen, beide gut.\"}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n");
        List<java.util.Map<String, Object>> calls = new ArrayList<>();
        List<DeskTool> tools = List.of(
                new DeskTool("view_read", "Reads a window.",
                        List.of(new DeskTool.Parameter("panel", "The window.",
                                        DeskTool.Kind.TEXT, true),
                                new DeskTool.Parameter("rows", "Most rows.",
                                        DeskTool.Kind.NUMBER, false)),
                        arguments -> {
                            calls.add(arguments);
                            return DeskToolResult.text("1: Großauftrag | 2: Dividende");
                        }),
                DeskTool.of("view_point", "Points.", arguments -> {
                    throw new IllegalArgumentException("Worauf soll ich zeigen?");
                }));
        List<String> pieces = new ArrayList<>();
        AdvisorModel model = new OpenAiCompatibleAdvisorModel(() -> new Access(base, "alpha/fast", KEY), () -> tools, null);

        String text = model.reply(new AdvisorModel.Request("politik", "Brief", List.of(new AdvisorModel.Turn(true, "Was gibt es Neues?"))),
                pieces::add, () -> false);

        assertEquals("Ich sehe nach.\n\nZwei Meldungen, beide gut.", text);
        assertEquals(List.of("Ich sehe nach.", "\n\n", "Zwei Meldungen, beide gut."), pieces);
        assertEquals(1, calls.size());
        assertEquals("news", calls.get(0).get("panel"));
        assertEquals(3.0, calls.get(0).get("rows"));
        assertEquals(3, bodies.size());
        assertTrue(bodies.get(0).contains("\"name\":\"view_read\"") && bodies.get(0).contains("\"required\":[\"panel\"]"), bodies.get(0));
        assertTrue(bodies.get(1).contains("Großauftrag") && bodies.get(1).contains("call_1"), bodies.get(1));
        // A tool that fails tells the model why, and the answer still comes.
        assertTrue(bodies.get(2).contains("Fehler: Worauf soll ich zeigen?"), bodies.get(2));
    }

    @Test
    void aTopicTheModelOpensBringsItsToolsAlongAndCostsNoneOfItsRounds() {
        // Ten times looking up is the most; opening the topic before does not count.
        answers.add(calls("tools_open", "{\\\"topics\\\":\\\"chart\\\"}"));
        for (int i = 0; i < 10; i++) answers.add(calls("chart_draw", "{}"));
        answers.add("data: {\"choices\":[{\"delta\":{\"content\":\"Gezeichnet.\"}}]}\n\ndata: [DONE]\n\n");
        var toolbox = new com.aresstack.aitrader.application.tools.DeskToolbox()
                .topic(com.aresstack.aitrader.application.tools.ToolTopic.of("chart", "draw into a chart", "Im Chart erklärst du am Bild."))
                .register(DeskTool.of("view_read", "Reads a window.", arguments -> DeskToolResult.text("")))
                .register(DeskTool.of("chart_draw", "Draws.", arguments -> DeskToolResult.text("Die Linie steht.")));
        var choice = new com.aresstack.aitrader.application.advisors.AdvisorTools(() -> toolbox, tool -> true);
        AdvisorModel model = new OpenAiCompatibleAdvisorModel(() -> new Access(base, "alpha/fast", KEY), choice::offer, null);

        String text = model.reply(new AdvisorModel.Request("test", "Lies mit view_read.", List.of(new AdvisorModel.Turn(true, "Hallo"))), piece -> { }, () -> false);

        assertEquals("Gezeichnet.", text);
        assertEquals(12, bodies.size());
        assertFalse(bodies.get(0).contains("\"name\":\"chart_draw\""), bodies.get(0));
        assertTrue(bodies.get(0).contains("chart: draw into a chart") && bodies.get(0).contains("tools_open öffnet weitere"), bodies.get(0));
        assertTrue(bodies.get(1).contains("\"name\":\"chart_draw\"") && bodies.get(1).contains("Im Chart erklärst du am Bild."), bodies.get(1));
        assertTrue(bodies.get(2).contains("Die Linie steht."), bodies.get(2));
        assertTrue(bodies.get(10).contains("\"name\":\"tools_open\",\"description\""), bodies.get(10));
        assertFalse(bodies.get(11).contains("\"description\""), "after ten rounds the model has to speak: " + bodies.get(11));
    }

    private static String calls(String tool, String arguments) {
        return "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"call_" + System.nanoTime() + "\",\"type\":\"function\",\"function\":{\"name\":\""
                + tool + "\",\"arguments\":\"" + arguments + "\"}}]}}]}\n\ndata: {\"choices\":[{\"delta\":{},\"finish_reason\":\"tool_calls\"}]}\n\ndata: [DONE]\n\n";
    }

    @Test
    void aListOfStepsReachesTheToolAsItsEntries() {
        answers.add("data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"call_1\",\"type\":\"function\","
                + "\"function\":{\"name\":\"view_steps\",\"arguments\":\"{\\\"steps\\\":[{\\\"say\\\":\\\"Hier.\\\",\\\"user\\\":true,"
                + "\\\"note\\\":null},{\\\"say\\\":\\\"Da.\\\",\\\"arguments\\\":{\\\"x\\\":1}}],\\\"other\\\":[1,2]}\"}}]}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"tool_calls\"}]}\n\ndata: [DONE]\n\n");
        answers.add("data: {\"choices\":[{\"delta\":{\"content\":\"Gezeigt.\"}}]}\n\ndata: [DONE]\n\n");
        List<java.util.Map<String, Object>> calls = new ArrayList<>();
        DeskTool steps = new DeskTool("view_steps", "Shows steps.", List.of(DeskTool.Parameter.list("steps", "The steps.", true,
                List.of(new DeskTool.Parameter("say", "A sentence.", DeskTool.Kind.TEXT, true)))), arguments -> {
            calls.add(arguments);
            return DeskToolResult.text("ok");
        });
        new OpenAiCompatibleAdvisorModel(() -> new Access(base, "alpha/fast", KEY), () -> List.of(steps), null).reply(
                new AdvisorModel.Request("handel", "Brief", List.of(new AdvisorModel.Turn(true, "Zeig es mir."))), piece -> { }, () -> false);

        assertEquals(List.of(java.util.Map.of("say", "Hier.", "user", true), java.util.Map.of("say", "Da.", "arguments", "{\"x\":1}")),
                calls.get(0).get("steps"));
        // What no parameter calls a list stays as it was sent.
        assertEquals("[1,2]", calls.get(0).get("other"));
        assertTrue(bodies.get(0).contains("\"steps\":{\"type\":\"array\",\"items\":{\"type\":\"object\""), bodies.get(0));
    }

    @Test
    void aListWrittenAsTextIsReadAsTheListItIs() {
        answers.add(calls("ideas_record", "{\\\"reasons\\\":\\\"[{\\\\\\\"text\\\\\\\":\\\\\\\"Hier.\\\\\\\"}]\\\",\\\"against\\\":\\\"[teuer]\\\"}"));
        answers.add("data: {\"choices\":[{\"delta\":{\"content\":\"Eingetragen.\"}}]}\n\ndata: [DONE]\n\n");
        List<java.util.Map<String, Object>> calls = new ArrayList<>();
        DeskTool record = new DeskTool("ideas_record", "Records an idea.", List.of(DeskTool.Parameter.list("reasons", "The reasons.", true,
                List.of(new DeskTool.Parameter("text", "A sentence.", DeskTool.Kind.TEXT, true))), new DeskTool.Parameter("against", "Objections.", DeskTool.Kind.TEXT, true)), arguments -> {
            calls.add(arguments);
            return DeskToolResult.text("ok");
        });
        new OpenAiCompatibleAdvisorModel(() -> new Access(base, "alpha/fast", KEY), () -> List.of(record), null).reply(
                new AdvisorModel.Request("handel", "Brief", List.of(new AdvisorModel.Turn(true, "Trag es ein."))), piece -> { }, () -> false);

        assertEquals(List.of(java.util.Map.of("text", "Hier.")), calls.get(0).get("reasons"));
        assertEquals("[teuer]", calls.get(0).get("against"));
    }

    @Test
    void aRefusedKeyIsExplainedInGermanWithoutNamingIt() {
        status = 401;
        answer = "{\"error\":{\"message\":\"Invalid key " + KEY + "\",\"code\":401}}";
        AdvisorModel model = new OpenAiCompatibleAdvisorModel(() -> new Access(base, "alpha/fast", KEY));

        AdvisorModelException failure = assertThrows(AdvisorModelException.class,
                () -> model.reply(new AdvisorModel.Request("handel", "Brief", List.of(new AdvisorModel.Turn(true, "Hallo"))),
                        piece -> { }, () -> false));

        assertEquals("Der Dienst lehnt den Schlüssel ab. Einen neuen fügst du in den Einstellungen unter „Zugänge“ ein.", failure.getMessage());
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
