package com.aresstack.aitrader.adapter.comdirect.informer;

/**
 * The browser as the collectors see it: navigate to a URL, evaluate a read-only JavaScript
 * expression whose JSON result comes back as text, or take the rendered HTML to parse it
 * here. This is the seam that replaced the Argos MCP client of the original scripts; the Java
 * readers use the same seam, so there is one browser for everything.
 */
public interface BrowserBridge extends AutoCloseable {
    void navigate(String url);

    /** Evaluate an expression such as {@code async () => {...}} and return its result as JSON. */
    String evaluate(String expression);

    /** The current page's HTML after rendering. */
    default String content() {
        return evaluate("() => document.documentElement.outerHTML").replaceAll("^\"|\"$", "");
    }

    /** The URL the browser ended up on, which tells a login redirect from the page asked for. */
    default String currentUrl() {
        return evaluate("() => location.href").replaceAll("^\"|\"$", "");
    }

    /** Plain GET of a URL with the browser's cookies, for snippet endpoints that answer XML or text. */
    default String fetch(String url) {
        navigate(url);
        return evaluate("() => document.body ? document.body.innerText : ''").replaceAll("^\"|\"$", "");
    }

    @Override default void close() {
    }
}
