package com.aresstack.aitrader.adapter.comdirect.informer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * A browser that answers from HTML fixtures instead of the network: a URL is mapped to a
 * resource name, and a "login" target to a redirect, so readers can be tested without a
 * browser or the provider. Every visited URL is recorded.
 */
final class FixtureBrowser implements BrowserBridge {
    private final Function<String, String> resources;
    private final Map<String, String> fetches;
    final List<String> visited = new ArrayList<>();
    private String url = "";
    private String html = "";

    /**
     * @param resources maps a requested URL to a fixture name, to {@code "login:<url>"} for a login redirect, or null for 404
     * @param fetches   plain GET answers by URL prefix
     */
    FixtureBrowser(Function<String, String> resources, Map<String, String> fetches) {
        this.resources = resources;
        this.fetches = fetches;
    }

    @Override public void navigate(String target) {
        visited.add(target);
        String resource = resources.apply(target);
        if (resource == null) {
            url = target;
            html = "<html><body><h1>Seite nicht gefunden</h1></body></html>";
            return;
        }
        if (resource.startsWith("login:")) {
            url = "https://kunde.comdirect.de/lp/wt/login?page=" + resource.substring(6);
            html = "<html><body><form>Login</form></body></html>";
            return;
        }
        if (resource.startsWith("customer:")) {
            // With a session the Informer answers from the customer host, same path.
            url = target.replace("https://www.comdirect.de", "https://kunde.comdirect.de");
            html = load(resource.substring(9));
            return;
        }
        url = target;
        html = load(resource);
    }

    static String load(String name) {
        try (InputStream in = FixtureBrowser.class.getResourceAsStream("/informer/html/" + name)) {
            if (in == null) throw new IllegalStateException("fixture missing: " + name);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new IllegalStateException(failure);
        }
    }

    @Override public String evaluate(String expression) {
        throw new UnsupportedOperationException("The fixture browser serves HTML only.");
    }

    @Override public String content() {
        return html;
    }

    @Override public String currentUrl() {
        return url;
    }

    @Override public String fetch(String target) {
        visited.add(target);
        for (Map.Entry<String, String> entry : fetches.entrySet()) {
            if (target.startsWith(entry.getKey())) return entry.getValue();
        }
        return "";
    }
}
