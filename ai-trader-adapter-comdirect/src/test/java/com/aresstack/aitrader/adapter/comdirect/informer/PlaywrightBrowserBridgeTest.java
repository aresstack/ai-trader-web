package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.adapter.browser.GivenBrowser;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A real browser against pages of this machine: content that a script fills in late and content in a
 * frame. Runs where {@code AITRADER_BROWSER} names a Chromium, nothing leaves the machine.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_BROWSER", matches = ".+")
class PlaywrightBrowserBridgeTest {
    private HttpServer server;
    private String base;

    @BeforeEach void serve() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        page("/late", """
                <body><h1>Beispiel SE Aktie</h1><div id="target">Wird geladen</div>
                <script>setTimeout(() => { document.getElementById('target').innerHTML =
                  '<h2>Empfehlungen</h2><table><tr><td>Kaufen</td><td>12</td></tr><tr><td>Verkaufen</td><td>1</td></tr></table>'; }, 700)</script></body>""");
        page("/framed", "<body><h1>Beispiel SE Aktie</h1><iframe src='/inner'></iframe></body>");
        page("/inner", "<body><h2>Analyse</h2><p>Der Text eines anderen Anbieters, der in die Seite eingebettet ist.</p></body>");
        server.start();
        base = "http://localhost:" + server.getAddress().getPort();
    }

    private void page(String path, String html) {
        server.createContext(path, exchange -> {
            byte[] body = ("<!DOCTYPE html><html><head><meta charset='utf-8'></head>" + html + "</html>").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
            exchange.sendResponseHeaders(200, body.length);
            try (var out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
    }

    /** A page in an older encoding that says so only at its top, as many German pages do. */
    private void latin(String path, String html, String contentType) {
        server.createContext(path, exchange -> {
            byte[] body = html.getBytes(StandardCharsets.ISO_8859_1);
            exchange.getResponseHeaders().add("Content-Type", contentType);
            exchange.sendResponseHeaders(200, body.length);
            try (var out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
    }

    @Test void readsAPageWithoutShowingItInTheEncodingItNames() {
        latin("/named", "<p>Fälligkeit</p>", "text/html; charset=ISO-8859-1");
        latin("/top", "<html><head><meta charset=\"iso-8859-15\"></head><p>Fälligkeit</p></html>", "text/html");
        page("/modern", "<body><p>Fälligkeit</p></body>");
        try (BrowserBridge browser = browser()) {
            for (String path : new String[]{"/named", "/top", "/modern"}) assertTrue(browser.fetch(base + path).contains("Fälligkeit"), path);
        }
    }

    @AfterEach void stop() {
        server.stop(0);
    }

    private static BrowserBridge browser() {
        return new PlaywrightBrowserBridge(true, null, () -> new GivenBrowser(Path.of(System.getenv("AITRADER_BROWSER"))));
    }

    @Test void waitsForWhatAScriptFillsInAndReadsFrames() {
        try (BrowserBridge browser = browser()) {
            browser.navigate(base + "/late");
            browser.settle(Duration.ofSeconds(6));
            InformerPage late = InformerPage.of(browser.currentUrl(), browser.content(), browser.frames());
            assertEquals(1, late.tables().size(), "the table came 0.7 seconds after the page");
            assertEquals(12, AnalystReading.consensus(late.tables(), late.texts()).buy());
            browser.navigate(base + "/framed");
            browser.settle(Duration.ofSeconds(6));
            InformerPage framed = InformerPage.of(browser.currentUrl(), browser.content(), browser.frames());
            assertEquals(1, framed.frames().size());
            assertTrue(framed.texts().toString().contains("eines anderen Anbieters"), framed.texts().toString());
        }
    }
}
