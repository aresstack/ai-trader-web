package com.aresstack.aitrader.adapter.feeds;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the way from a web page to its feed: the one the page names for feed readers in its head, otherwise a link on the
 * page that looks like one. Nothing else is taken from the page.
 */
final class FeedLinks {
    private static final Pattern TAG = Pattern.compile("<(link|a)\\b([^>]{0,4000})>", Pattern.CASE_INSENSITIVE);
    private static final Pattern ATTRIBUTE = Pattern.compile("([a-zA-Z-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'>]+))");
    private static final Pattern TYPE = Pattern.compile("(?i)application/(rss|atom|rdf)\\+xml.*");
    /** The word for a feed as a part of its own, so that "feedback" does not count. */
    private static final Pattern PATH = Pattern.compile("(?i).*(^|[/._?&=-])(rss2?|rdf|feeds?|atom\\.xml)([/._?=&-].*|$)");
    /** Blog programs offer the comments of the readers as a second feed. */
    private static final Pattern COMMENTS = Pattern.compile("(?i).*(comment|kommentar).*");

    private FeedLinks() {
    }

    static boolean page(String body) {
        String head = body.substring(0, Math.min(body.length(), 4000)).toLowerCase(Locale.ROOT);
        return head.contains("<html") || head.contains("<!doctype html") || head.contains("<head");
    }

    /**
     * @param page    text of the page
     * @param address where it stands; relative links count from there
     * @param read    addresses that were read already and led no further
     */
    static Optional<URI> in(String page, URI address, Set<URI> read) {
        List<URI> named = new ArrayList<>();
        List<URI> linked = new ArrayList<>();
        Matcher tags = TAG.matcher(page);
        while (tags.find()) {
            Map<String, String> attributes = attributes(tags.group(2));
            URI target = target(address, attributes.getOrDefault("href", ""));
            if (target == null || read.contains(target) || COMMENTS.matcher(target + " " + attributes.getOrDefault("title", "")).matches()) continue;
            if (tags.group(1).equalsIgnoreCase("link")) {
                boolean alternate = List.of(attributes.getOrDefault("rel", "").toLowerCase(Locale.ROOT).split("\\s+")).contains("alternate");
                if (alternate && TYPE.matcher(attributes.getOrDefault("type", "")).matches()) named.add(target);
            } else if (site(target).equals(site(address)) && PATH.matcher(target.getRawPath() + (target.getRawQuery() == null ? "" : "?" + target.getRawQuery())).matches()) {
                linked.add(target);
            }
        }
        return fitting(named, address).or(() -> fitting(linked, address));
    }

    /** Of several feeds the one that goes with the page: that of its department, otherwise the first. */
    private static Optional<URI> fitting(List<URI> feeds, URI page) {
        String[] parts = (page.getPath() == null ? "" : page.getPath()).toLowerCase(Locale.ROOT).split("/");
        String department = parts.length == 0 ? "" : parts[parts.length - 1].replaceFirst("\\.[a-z]+$", "");
        return feeds.stream().filter(feed -> department.length() > 2 && feed.toString().toLowerCase(Locale.ROOT).contains(department)).findFirst()
                .or(() -> feeds.stream().findFirst());
    }

    private static Map<String, String> attributes(String tag) {
        Map<String, String> attributes = new HashMap<>();
        Matcher matcher = ATTRIBUTE.matcher(tag);
        while (matcher.find()) {
            String value = matcher.group(2) != null ? matcher.group(2) : matcher.group(3) != null ? matcher.group(3) : matcher.group(4);
            attributes.putIfAbsent(matcher.group(1).toLowerCase(Locale.ROOT), value.replace("&amp;", "&").replace("&#38;", "&").strip());
        }
        return attributes;
    }

    /** The address a link leads to, always over a secure connection; null for anything but a page on the web. */
    private static URI target(URI address, String link) {
        if (link.isEmpty() || link.startsWith("#")) return null;
        try {
            String path = address.getRawPath() == null || address.getRawPath().isEmpty() ? "/" : address.getRawPath();
            // Java forgets the slash behind a bare host and the page before a bare question mark.
            URI target = address.resolve(link.startsWith("?") ? path + link : path)
                    .resolve(link.startsWith("?") ? path + link : link.replaceFirst("(?i)^feed:(//)?(?=https?:)", "").replaceFirst("(?i)^feed://", "https://"));
            String scheme = target.getScheme() == null ? "" : target.getScheme().toLowerCase(Locale.ROOT);
            if (target.getHost() == null || !scheme.equals("https") && !scheme.equals("http")) return null;
            return URI.create(target.toString().replaceFirst("(?i)^http://", "https://").replaceFirst("#.*$", ""));
        } catch (IllegalArgumentException odd) {
            return null;
        }
    }

    /** The last two parts of the host: feeds often stand on a host of their own beside the pages. */
    private static String site(URI address) {
        String host = address.getHost() == null ? "" : address.getHost().toLowerCase(Locale.ROOT);
        String[] parts = host.split("\\.");
        return parts.length < 2 ? host : parts[parts.length - 2] + "." + parts[parts.length - 1];
    }
}
