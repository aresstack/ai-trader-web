package com.aresstack.aitrader.adapter.comdirect.informer;

/**
 * The browser as the Python collectors see it: navigate to a URL and evaluate a read-only
 * JavaScript expression whose JSON result comes back as text. This is the seam that replaced
 * the Argos MCP client of the original scripts.
 */
public interface BrowserBridge extends AutoCloseable {
    void navigate(String url);

    /** Evaluate an expression such as {@code async () => {...}} and return its result as JSON. */
    String evaluate(String expression);

    @Override default void close() {
    }
}
