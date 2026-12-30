package com.aresstack.aitrader.application.sources;

import javax.net.ssl.SSLException;
import java.io.EOFException;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.util.Locale;

/**
 * Why a request got no answer at all, in words the user can do something with. The exception's own text is never
 * used: it is English, often empty, and may hold the address with everything in it.
 */
public final class Unreached {
    /** The provider answered, but not with what was asked for. */
    public static final class Refused extends IOException {
        private final int status;

        /** @param status the HTTP status of the answer */
        public Refused(int status) {
            super("HTTP " + status);
            this.status = status;
        }

        public int status() {
            return status;
        }
    }

    private Unreached() {
    }

    /** @param provider the provider with its article, e.g. "Die SEC" */
    public static String describe(String provider, Throwable failure) {
        if (failure instanceof Refused refused) return provider + " hat den Abruf abgelehnt (" + refused.getMessage() + ").";
        String cause = cause(failure);
        return provider + " ist nicht erreichbar" + (cause.isEmpty() ? "" : " (" + cause + ")") + ".";
    }

    /** Empty when the failure tells nothing the user could use. */
    public static String cause(Throwable failure) {
        // The name that was not found hides behind a refused connection, so it is looked for first.
        if (within(failure, UnknownHostException.class) || within(failure, UnresolvedAddressException.class)) {
            return "Adresse nicht gefunden, vielleicht besteht keine Internetverbindung";
        }
        if (within(failure, HttpConnectTimeoutException.class)) return "keine Verbindung in der erlaubten Zeit";
        if (within(failure, HttpTimeoutException.class) || within(failure, SocketTimeoutException.class)) return "keine Antwort in der erlaubten Zeit";
        if (within(failure, SSLException.class)) return "die sichere Verbindung kam nicht zustande";
        if (within(failure, ConnectException.class)) return "die Verbindung wurde nicht angenommen";
        if (within(failure, SocketException.class) || within(failure, EOFException.class) || brokenOff(failure)) return "die Verbindung brach ab";
        return "";
    }

    private static boolean within(Throwable failure, Class<? extends Throwable> kind) {
        int depth = 0;
        for (Throwable step = failure; step != null && depth < 10; step = step.getCause(), depth++) if (kind.isInstance(step)) return true;
        return false;
    }

    /** Java's client reports a connection the other side closed as a plain exception with one of these texts. */
    private static boolean brokenOff(Throwable failure) {
        int depth = 0;
        for (Throwable step = failure; step != null && depth < 10; step = step.getCause(), depth++) {
            String text = step.getMessage() == null ? "" : step.getMessage().toLowerCase(Locale.ROOT);
            if (text.contains("connection reset") || text.contains("received no bytes") || text.contains("eof reached")
                    || text.contains("goaway") || text.contains("stream was reset") || text.contains("rst_stream")) return true;
        }
        return false;
    }
}
