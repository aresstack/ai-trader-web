package com.aresstack.aitrader.adapter.finviz.shared;

/**
 * The user's own Finviz export access. Finviz offers the screener export to Elite members under
 * "API and Exports"; the free website is meant for the browser and is never read by a program.
 *
 * @param exportAddress address of the screener export without parameters
 * @param token         the member's personal export token; empty without a subscription
 */
public record FinvizAccess(String exportAddress, String token) {
    public static final String DEFAULT_EXPORT = "https://elite.finviz.com/export.ashx";

    public FinvizAccess {
        exportAddress = exportAddress == null || exportAddress.isBlank() ? DEFAULT_EXPORT : exportAddress.strip();
        token = token == null ? "" : token.strip();
    }

    public static FinvizAccess none() {
        return new FinvizAccess(DEFAULT_EXPORT, "");
    }

    public boolean available() {
        return !token.isEmpty();
    }

    @Override public String toString() {
        return "FinvizAccess[" + exportAddress + ", token " + (token.isEmpty() ? "fehlt" : "gesetzt") + "]";
    }
}
