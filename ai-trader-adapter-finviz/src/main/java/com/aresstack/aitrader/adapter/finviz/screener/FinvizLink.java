package com.aresstack.aitrader.adapter.finviz.screener;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The parts of a Finviz screener link that define a screener: filters ({@code f}), view
 * ({@code v}) and order ({@code o}). Everything else, in particular the personal {@code preset},
 * is not needed to restore the screener and is dropped.
 */
record FinvizLink(List<String> filters, String view, String order) {
    static final String SCREENER = "https://finviz.com/screener/stocks";

    FinvizLink {
        filters = List.copyOf(filters);
        view = view == null ? "" : view;
        order = order == null ? "" : order;
    }

    static FinvizLink parse(String link) {
        if (link == null || link.isBlank()) throw new IllegalArgumentException("Bitte einen Finviz-Screener-Link einfügen.");
        URI uri;
        try {
            uri = URI.create(link.strip().replace("\\", "").replace(" ", "%20"));
        } catch (IllegalArgumentException malformed) {
            throw new IllegalArgumentException("Der Link ist keine gültige Adresse.");
        }
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
        if (!(host.equals("finviz.com") || host.endsWith(".finviz.com")) || !path.contains("screener")) {
            throw new IllegalArgumentException("Das ist kein Finviz-Screener-Link.");
        }
        Map<String, String> query = new LinkedHashMap<>();
        if (uri.getRawQuery() != null) {
            for (String pair : uri.getRawQuery().split("&")) {
                int equals = pair.indexOf('=');
                if (equals <= 0) continue;
                query.put(pair.substring(0, equals), URLDecoder.decode(pair.substring(equals + 1), StandardCharsets.UTF_8));
            }
        }
        List<String> filters = new ArrayList<>();
        for (String code : query.getOrDefault("f", "").split(",")) if (!code.isBlank()) filters.add(code.strip());
        return new FinvizLink(filters, query.getOrDefault("v", ""), query.getOrDefault("o", ""));
    }

    /** Query of filters, view and order, shared by the browser link and the export address. */
    String query() {
        List<String> parts = new ArrayList<>();
        if (!view.isEmpty()) parts.add("v=" + encode(view));
        if (!filters.isEmpty()) parts.add("f=" + encode(String.join(",", filters)));
        if (!order.isEmpty()) parts.add("o=" + encode(order));
        return String.join("&", parts);
    }

    String browserLink() {
        String query = query();
        return query.isEmpty() ? SCREENER : SCREENER + "?" + query;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
