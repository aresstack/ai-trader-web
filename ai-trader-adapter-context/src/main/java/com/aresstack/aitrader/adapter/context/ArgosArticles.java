package com.aresstack.aitrader.adapter.context;

import com.aresstack.aitrader.application.context.ArticleReader;
import com.aresstack.aitrader.application.sources.NotCovered;
import com.aresstack.aitrader.application.sources.SourceNeed;
import com.aresstack.aitrader.application.sources.SourceTrouble;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Reads one article through Argos, the user's own browser service: Argos opens the page in its browser like a
 * person and hands back the readable text. This class speaks the Model Context Protocol over HTTP to the
 * address the user runs Argos at. Before a page is opened, the publisher's robots.txt is asked; a page it
 * excludes is not opened. Whatever the page shows is returned as it is: a paywall stays a paywall.
 */
public final class ArgosArticles implements ArticleReader {
    public static final String KEY_ENTRY = "Argos";
    static final int MAX_CHARS = 12_000;
    private static final String PROTOCOL = "2025-03-26";

    private final ContextHttp.Transport transport;
    private final Supplier<String> address;
    private final Supplier<Optional<String>> token;
    private final RobotsRules robots;
    private final Resolver resolver;
    private final ObjectMapper json = new ObjectMapper();
    private int nextId = 1;

    /**
     * @param address where Argos listens, e.g. {@code http://127.0.0.1:8085/}; blank when not set up
     * @param token   the bearer token Argos expects; empty when it runs without sign-in on this computer
     */
    public ArgosArticles(ContextHttp.Transport transport, Supplier<String> address, Supplier<Optional<String>> token, RobotsRules robots) {
        this(transport, address, token, robots, java.net.InetAddress::getAllByName);
    }

    /** Looks a host name up; the system's lookup outside tests. */
    public interface Resolver {
        java.net.InetAddress[] resolve(String host) throws java.net.UnknownHostException;
    }

    ArgosArticles(ContextHttp.Transport transport, Supplier<String> address, Supplier<Optional<String>> token, RobotsRules robots,
                  Resolver resolver) {
        this.transport = transport;
        this.address = address;
        this.token = token;
        this.robots = robots;
        this.resolver = resolver;
    }

    @Override public synchronized Article read(String url) {
        URI page = page(url);
        String server = address.get();
        if (server == null || server.isBlank()) {
            throw SourceTrouble.waiting(SourceNeed.Kind.SETUP, "Argos ist nicht eingerichtet: in den Einstellungen unter „Zugänge“ fehlt die Adresse, unter der es läuft");
        }
        // Before this program asks the host for anything: its name must lead to the public internet.
        publicHost(page.getHost());
        robots.check(page);
        Session session = open(server);
        ObjectNode call = json.createObjectNode();
        call.put("name", session.tool());
        call.putObject("arguments").put("url", page.toString());
        JsonNode answer = result(send(session.endpoint(), session.headers(), request("tools/call", call)));
        StringBuilder text = new StringBuilder();
        for (JsonNode part : answer.path("content")) {
            if ("text".equals(part.path("type").asText(""))) text.append(part.path("text").asText("")).append('\n');
        }
        String read = text.toString().strip();
        if (answer.path("isError").asBoolean(false)) {
            throw new IllegalStateException("Argos konnte die Seite nicht lesen: " + (read.length() > 200 ? read.substring(0, 200) + " …" : read));
        }
        if (read.isEmpty()) throw new IllegalStateException("Argos hat auf der Seite keinen lesbaren Text gefunden");
        boolean cut = read.length() > MAX_CHARS;
        return new Article(page.toString(), "", cut ? read.substring(0, MAX_CHARS) : read,
                "Text so, wie die Seite ihn frei zeigt; hinter einer Bezahlschranke steht nur der Anfang. Nichts davon wird gespeichert."
                        + (cut ? " Gekürzt auf die ersten " + MAX_CHARS + " Zeichen." : ""));
    }

    /**
     * Whether Argos answers and can open a page, without opening one.
     *
     * @throws IllegalStateException with the reason when it does not
     */
    public synchronized boolean reachable() {
        String server = address.get();
        if (server == null || server.isBlank()) throw SourceTrouble.waiting(SourceNeed.Kind.SETUP, "Argos ist nicht eingerichtet");
        return !open(server).tool().isEmpty();
    }

    /** @param tool the tool that opens a page */
    private record Session(URI endpoint, Map<String, String> headers, String tool) {
    }

    private Session open(String server) {
        URI endpoint;
        try {
            endpoint = URI.create(server.strip());
        } catch (IllegalArgumentException malformed) {
            throw SourceTrouble.waiting(SourceNeed.Kind.SETUP, "Die Adresse von Argos ist keine gültige Adresse");
        }
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("Accept", "application/json, text/event-stream");
        token.get().filter(value -> !value.isBlank()).ifPresent(value -> headers.put("Authorization", "Bearer " + value.strip()));

        ObjectNode start = json.createObjectNode();
        start.put("protocolVersion", PROTOCOL);
        start.putObject("capabilities");
        start.putObject("clientInfo").put("name", "AiTrader").put("version", "1");
        ContextHttp.Response opened = send(endpoint, headers, request("initialize", start));
        result(opened);
        String session = opened.headers().get("mcp-session-id");
        if (session != null) headers.put("Mcp-Session-Id", session);
        ObjectNode ready = json.createObjectNode();
        ready.put("jsonrpc", "2.0").put("method", "notifications/initialized");
        send(endpoint, headers, ready);

        // Argos offers its tools in profiles: the plain one opens with web_open, the convenience one with web_open_url.
        JsonNode tools = result(send(endpoint, headers, request("tools/list", json.createObjectNode()))).path("tools");
        String tool = null;
        for (JsonNode offered : tools) {
            String name = offered.path("name").asText("");
            if (name.equals("web_open")) tool = name;
            else if (name.equals("web_open_url") && tool == null) tool = name;
        }
        if (tool == null) throw new IllegalStateException("Dieses Argos bietet kein Werkzeug zum Öffnen einer Seite an");
        return new Session(endpoint, headers, tool);
    }

    /** Only public https pages: an advisor passes on a link it read somewhere, and that must not reach a local service. */
    static URI page(String url) {
        URI page;
        try {
            page = URI.create(url == null ? "" : url.strip());
        } catch (IllegalArgumentException malformed) {
            throw new NotCovered("Das ist keine gültige Adresse");
        }
        String host = page.getHost() == null ? "" : page.getHost().toLowerCase(Locale.ROOT);
        if (!"https".equalsIgnoreCase(page.getScheme()) || host.isEmpty()) throw new NotCovered("Gelesen werden nur https-Adressen");
        if (page.getUserInfo() != null || host.equals("localhost") || host.endsWith(".local") || host.endsWith(".internal")
                || host.matches("[0-9.]+") || host.contains(":") || !host.contains(".")) {
            throw new NotCovered("Gelesen werden nur öffentliche Seiten von Verlagen");
        }
        return page;
    }

    /**
     * A name that looks public can still point to this computer or the home network. Such a link would make the
     * program fetch robots.txt there, so every address the name resolves to has to be a public one.
     */
    private void publicHost(String host) {
        java.net.InetAddress[] found;
        try {
            found = resolver.resolve(host);
        } catch (java.net.UnknownHostException | RuntimeException unknown) {
            throw new NotCovered("Die Adresse der Seite ist nicht auffindbar");
        }
        if (found == null || found.length == 0) throw new NotCovered("Die Adresse der Seite ist nicht auffindbar");
        for (java.net.InetAddress target : found) {
            if (!publicAddress(target)) throw new NotCovered("Gelesen werden nur öffentliche Seiten von Verlagen");
        }
    }

    static boolean publicAddress(java.net.InetAddress target) {
        if (target.isAnyLocalAddress() || target.isLoopbackAddress() || target.isLinkLocalAddress() || target.isSiteLocalAddress()
                || target.isMulticastAddress()) {
            return false;
        }
        byte[] bytes = target.getAddress();
        if (bytes.length == 4) {
            int first = bytes[0] & 0xff;
            int second = bytes[1] & 0xff;
            // "This network", carrier-grade NAT, benchmarking and the reserved top block.
            return first != 0 && !(first == 100 && second >= 64 && second <= 127) && !(first == 198 && (second == 18 || second == 19))
                    && first < 240;
        }
        // Unique local addresses (fc00::/7) and IPv4 addresses wrapped in IPv6.
        if ((bytes[0] & 0xfe) == 0xfc) return false;
        boolean mapped = true;
        for (int index = 0; index < 10; index++) mapped &= bytes[index] == 0;
        if (mapped && (bytes[10] & 0xff) == 0xff && (bytes[11] & 0xff) == 0xff) {
            try {
                return publicAddress(java.net.InetAddress.getByAddress(java.util.Arrays.copyOfRange(bytes, 12, 16)));
            } catch (java.net.UnknownHostException impossible) {
                return false;
            }
        }
        return true;
    }

    private ObjectNode request(String method, ObjectNode params) {
        ObjectNode request = json.createObjectNode();
        request.put("jsonrpc", "2.0").put("id", nextId++).put("method", method);
        request.set("params", params);
        return request;
    }

    private ContextHttp.Response send(URI endpoint, Map<String, String> headers, ObjectNode body) {
        ContextHttp.Response response = ContextHttp.ask(transport, new ContextHttp.Request(endpoint, headers, body.toString()), "Argos");
        if (response.status() == 401 || response.status() == 403) {
            throw SourceTrouble.refused(SourceNeed.Kind.KEY, "Argos verlangt eine Anmeldung: im KeePass fehlt der Eintrag „" + KEY_ENTRY
                    + "“ mit einem gültigen Zugangstoken, oder das Token ist abgelaufen");
        }
        if (response.status() >= 400) throw new IllegalStateException("Argos antwortet mit Status " + response.status());
        return response;
    }

    /** The result of a JSON-RPC answer, which arrives as plain JSON or as the last data line of an event stream. */
    private JsonNode result(ContextHttp.Response response) {
        String body = response.body().strip();
        if (!body.startsWith("{")) {
            String last = "";
            for (String line : body.split("\\R")) if (line.startsWith("data:")) last = line.substring(5).strip();
            body = last;
        }
        try {
            JsonNode root = json.readTree(body);
            if (root.has("error")) {
                throw new IllegalStateException("Argos meldet: " + root.path("error").path("message").asText("Fehler"));
            }
            return root.path("result");
        } catch (IOException unreadable) {
            throw new IllegalStateException("Antwort von Argos ist nicht lesbar");
        }
    }
}
