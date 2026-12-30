package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.application.sources.Unreached;
import com.microsoft.playwright.PlaywrightException;

import javax.net.ssl.SSLException;
import java.net.ConnectException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Optional;

/**
 * What went wrong with the browser that reads the pages, in the user's words. The browser library's own texts are
 * several lines of English with the addresses in them; of those only the kind of failure goes to the log.
 */
public final class BrowserTrouble {
    private static final System.Logger LOG = System.getLogger("com.aresstack.aitrader.adapter.comdirect.informer");

    private BrowserTrouble() {
    }

    /** @param browser the name the user knows it by */
    static IllegalStateException start(String browser, PlaywrightException failure) {
        LOG.log(System.Logger.Level.WARNING, "Browser für die comdirect-Seiten nicht gestartet: {0}", shortly(failure));
        return new IllegalStateException(browser + (missing(failure) ? " wurde nicht gefunden" : " ließ sich nicht starten")
                + ", damit liest das Programm die Seiten von comdirect. Einen anderen Browser wählst du in den Einstellungen unter „Anmeldung“.", failure);
    }

    static IllegalStateException open(PlaywrightException failure) {
        return new IllegalStateException(Unreached.describe("comdirect", network(text(failure))), failure);
    }

    /** Whether the browser is not installed at all. */
    public static boolean missing(PlaywrightException failure) {
        return holds(text(failure), "is not found at", "Executable doesn't exist");
    }

    /** Why comdirect did not answer the browser; empty when the failure is another one. */
    public static Optional<String> unreached(PlaywrightException failure) {
        return Optional.ofNullable(network(text(failure))).map(cause -> Unreached.describe("comdirect", cause));
    }

    /** The kind of failure for the log, without an address. */
    public static String shortly(PlaywrightException failure) {
        return firstLine(text(failure));
    }

    /** The browser's name of a failure as the Java failure everybody else reports it with; null when it says nothing known. */
    private static Exception network(String text) {
        if (holds(text, "ERR_NAME_NOT_RESOLVED", "ERR_INTERNET_DISCONNECTED", "ERR_ADDRESS_UNREACHABLE")) return new UnknownHostException();
        if (holds(text, "ERR_TIMED_OUT", "ERR_CONNECTION_TIMED_OUT", "Timeout ")) return new SocketTimeoutException();
        if (holds(text, "ERR_SSL", "ERR_CERT")) return new SSLException("");
        if (holds(text, "ERR_CONNECTION_REFUSED", "ERR_PROXY", "ERR_TUNNEL")) return new ConnectException();
        if (holds(text, "ERR_CONNECTION_RESET", "ERR_CONNECTION_CLOSED", "ERR_CONNECTION_ABORTED", "ERR_EMPTY_RESPONSE",
                "ERR_HTTP2", "ERR_QUIC", "ERR_NETWORK_CHANGED")) return new SocketException();
        return null;
    }

    private static boolean holds(String text, String... names) {
        for (String name : names) if (text.contains(name)) return true;
        return false;
    }

    private static String text(PlaywrightException failure) {
        return failure.getMessage() == null ? "" : failure.getMessage();
    }

    /** The line that says something: the library starts with the name of its record. */
    private static String firstLine(String text) {
        for (String line : text.split("\\R")) {
            String clean = line.replaceFirst("^\\s*(Error \\{|message=')", "").replaceAll("https?://\\S+", "…").strip();
            if (!clean.isEmpty()) return clean.length() > 200 ? clean.substring(0, 200) + " …" : clean;
        }
        return "ohne Angabe";
    }
}
