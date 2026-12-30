package com.aresstack.aitrader.adapter.mcp;

import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What an assistant outside the application sees of a tool, and what of its call reaches the tool. */
class McpDeskServerTest {
    private static final HttpClient HTTP = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();
    private String url, session;

    @Test
    void aToolIsOfferedWithItsSchemaAndItsArgumentsArriveAsTheyWereSent() throws Exception {
        List<Map<String, Object>> calls = new ArrayList<>();
        DeskToolbox toolbox = new DeskToolbox();
        toolbox.register(new DeskTool("view_steps", "Shows steps.", List.of(
                new DeskTool.Parameter("title", "What it is about.", DeskTool.Kind.TEXT, false),
                new DeskTool.Parameter("rows", "How many.", DeskTool.Kind.NUMBER, false),
                DeskTool.Parameter.list("steps", "The steps.", true, List.of(
                        new DeskTool.Parameter("say", "A sentence.", DeskTool.Kind.TEXT, true),
                        new DeskTool.Parameter("user", "The user does it.", DeskTool.Kind.FLAG, false)))), arguments -> {
            calls.add(arguments);
            return DeskToolResult.text("Gezeigt: 2 Schritte.");
        }));
        int port;
        try (ServerSocket free = new ServerSocket(0)) {
            port = free.getLocalPort();
        }
        try (McpDeskServer server = McpDeskServer.start(toolbox, port, "abcdefghijklmnop1234")) {
            url = server.url();
            ask("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-03-26\",\"capabilities\":{},"
                    + "\"clientInfo\":{\"name\":\"test\",\"version\":\"1\"}}}");
            ask("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");
            String offered = ask("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\",\"params\":{}}");
            assertTrue(offered.contains("view_steps") && offered.contains("\"array\"") && offered.contains("The user does it."), offered);

            String answer = ask("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\",\"params\":{\"name\":\"view_steps\",\"arguments\":"
                    + "{\"title\":\"Zeitraum\",\"rows\":3,\"steps\":[{\"say\":\"Hier.\",\"user\":true},{\"say\":\"Da.\"}]}}}");
            assertTrue(answer.contains("Gezeigt: 2 Schritte."), answer);
        }
        assertEquals(1, calls.size());
        assertEquals("Zeitraum", calls.get(0).get("title"));
        assertEquals(3, ((Number) calls.get(0).get("rows")).intValue());
        assertEquals(List.of(Map.of("say", "Hier.", "user", true), Map.of("say", "Da.")), calls.get(0).get("steps"));
    }

    /** Whoever starts the program twice gets a second program without the server, not one that ends at once. */
    @Test
    void aTakenPortIsFoundOutBeforeTheServerStarts() throws Exception {
        int port;
        try (ServerSocket taken = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            port = taken.getLocalPort();
            var failure = assertThrows(IllegalStateException.class, () -> McpDeskServer.requireFree(port));
            assertTrue(failure.getMessage().contains("127.0.0.1:" + port), failure.getMessage());
        }
        McpDeskServer.requireFree(port);
        McpDeskServer.requireFree(port);
    }

    private String ask(String body) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url)).header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream").POST(HttpRequest.BodyPublishers.ofString(body));
        if (session != null) request.header("Mcp-Session-Id", session);
        HttpResponse<String> response = HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
        response.headers().firstValue("Mcp-Session-Id").ifPresent(id -> session = id);
        assertTrue(response.statusCode() < 300, response.statusCode() + " " + response.body());
        return response.body();
    }
}
