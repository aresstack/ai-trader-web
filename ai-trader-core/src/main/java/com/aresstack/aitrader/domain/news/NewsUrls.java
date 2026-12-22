package com.aresstack.aitrader.domain.news;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Article addresses without pure tracking parameters, so the same article is recognised again. */
public final class NewsUrls {
    private static final Set<String> TRACKING = Set.of("fbclid", "gclid", "dclid", "msclkid", "yclid", "igshid",
            "mc_cid", "mc_eid", "cmpid", "cid", "ncid", "icid", "ocid", "sref", "srnd", "mod", "ref", "ref_src",
            "guccounter", "guce_referrer", "guce_referrer_sig", "tsrc", "partner", "campaign_id", "emc", "smid",
            "taid", "feedtype", "feedname", "rpc", "_hsenc", "_hsmi", "spm", "src", "source", "siteid", "yptr");

    private NewsUrls() {
    }

    /**
     * Lower-case scheme and host without {@code www.}, no fragment, no trailing slash, tracking
     * parameters removed, remaining parameters in their original order. Content parameters such as
     * an article id are kept. An address that cannot be parsed is returned trimmed.
     */
    public static String canonical(String url) {
        if (url == null) return "";
        String text = url.strip();
        try {
            URI uri = URI.create(text);
            if (uri.getHost() == null) return text;
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            if (host.startsWith("www.")) host = host.substring(4);
            String path = uri.getRawPath() == null ? "" : uri.getRawPath();
            while (path.endsWith("/")) path = path.substring(0, path.length() - 1);
            List<String> kept = new ArrayList<>();
            if (uri.getRawQuery() != null) {
                for (String part : uri.getRawQuery().split("&")) {
                    if (part.isEmpty()) continue;
                    String name = part.contains("=") ? part.substring(0, part.indexOf('=')) : part;
                    if (!tracking(name)) kept.add(part);
                }
            }
            String port = uri.getPort() < 0 ? "" : ":" + uri.getPort();
            return "https://" + host + port + path + (kept.isEmpty() ? "" : "?" + String.join("&", kept));
        } catch (IllegalArgumentException malformed) {
            return text;
        }
    }

    private static boolean tracking(String name) {
        String key = name.toLowerCase(Locale.ROOT);
        return key.startsWith("utm_") || TRACKING.contains(key);
    }
}
