package com.aresstack.aitrader.adapter.comdirect;

import java.util.List;
import java.util.Objects;

/**
 * The cookies of the comdirect web session the broker login produced, kept in memory only so
 * the Informer can read customer-only pages with the same authorisation. Never persisted,
 * never logged; {@link #toString()} deliberately hides the values.
 *
 * @param capturedAt epoch millis of the login, for display
 * @param userAgent  the login browser's user agent, so later reads look like the same browser; empty when unknown
 */
public record CustomerWebSession(List<Cookie> cookies, long capturedAt, String userAgent) {
    /** One browser cookie; {@code expires} is epoch seconds or -1 for a session cookie. */
    public record Cookie(String name, String value, String domain, String path, double expires, boolean httpOnly, boolean secure) {
        public Cookie {
            Objects.requireNonNull(name, "name");
            value = value == null ? "" : value;
            domain = domain == null ? "" : domain;
            path = path == null || path.isEmpty() ? "/" : path;
        }

        @Override public String toString() {
            return name + "@" + domain;
        }
    }

    public CustomerWebSession {
        cookies = cookies == null ? List.of() : List.copyOf(cookies);
        userAgent = userAgent == null ? "" : userAgent.strip();
    }

    public CustomerWebSession(List<Cookie> cookies, long capturedAt) {
        this(cookies, capturedAt, "");
    }

    /**
     * What a diagnosis may say about the session without revealing it: how many cookies there
     * are per domain and how old the login is. No names, no values.
     */
    public String summary() {
        java.util.Map<String, Integer> perDomain = new java.util.TreeMap<>();
        for (Cookie cookie : cookies) perDomain.merge(cookie.domain().isEmpty() ? "?" : cookie.domain(), 1, Integer::sum);
        StringBuilder text = new StringBuilder().append(cookies.size()).append(" Cookies");
        if (!perDomain.isEmpty()) {
            text.append(" (");
            perDomain.forEach((domain, count) -> text.append(domain).append(' ').append(count).append(", "));
            text.setLength(text.length() - 2);
            text.append(')');
        }
        if (capturedAt > 0) text.append(", Anmeldung vor ").append(Math.max(0, (System.currentTimeMillis() - capturedAt) / 60_000)).append(" min");
        return text.toString();
    }

    public boolean isEmpty() {
        return cookies.isEmpty();
    }

    /** True when at least one cookie applies to the given host, e.g. {@code www.comdirect.de}. */
    public boolean covers(String host) {
        return cookies.stream().anyMatch(cookie -> {
            String domain = cookie.domain().startsWith(".") ? cookie.domain().substring(1) : cookie.domain();
            return host.equals(domain) || host.endsWith("." + domain);
        });
    }

    @Override public String toString() {
        return cookies.size() + " cookies";
    }
}
