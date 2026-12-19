package com.aresstack.aitrader.adapter.comdirect;

import java.util.List;
import java.util.Objects;

/**
 * The cookies of the comdirect web session the broker login produced, kept in memory only so
 * the Informer can read customer-only pages with the same authorisation. Never persisted,
 * never logged; {@link #toString()} deliberately hides the values.
 *
 * @param capturedAt epoch millis of the login, for display
 */
public record CustomerWebSession(List<Cookie> cookies, long capturedAt) {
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
