package com.aresstack.aitrader.adapter.feeds;

import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsLink;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Reads RSS 2.0, RSS 1.0 and Atom. Title, link and time are taken over, never an article text; for a
 * subscription also the publisher an aggregating feed names per item and the short teaser the feed carries.
 */
final class FeedReader {
    private FeedReader() {
    }

    /**
     * @param address  address the feed was read from; relative links are resolved against it
     * @param provider id stored with every item
     * @param symbol   ticker the feed was asked for; null or empty for a general feed
     */
    static List<ExternalNewsItem> read(String xml, String address, String provider, FeedSource source, String symbol,
                                       Instant now) {
        return read(xml, address, provider, source, symbol, now, false);
    }

    /**
     * @param teaser also take over the item's own publisher (the {@code source} element of an aggregating feed,
     *               whose name such feeds repeat at the end of the title) and its short description
     */
    static List<ExternalNewsItem> read(String xml, String address, String provider, FeedSource source, String symbol,
                                       Instant now, boolean teaser) {
        Document document = parse(xml);
        Element root = document.getDocumentElement();
        String kind = local(root);
        List<Element> entries = new ArrayList<>();
        boolean atom = kind.equals("feed");
        if (!atom && !kind.equals("rss") && !kind.equals("rdf")) {
            throw new IllegalStateException("Die Adresse liefert keinen RSS- oder Atom-Feed.");
        }
        collect(root, atom ? "entry" : "item", entries);
        List<NewsLink> links = symbol == null || symbol.isBlank() ? List.of(NewsLink.market())
                : List.of(NewsLink.company(symbol.strip().toUpperCase(Locale.ROOT), true));
        List<ExternalNewsItem> result = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Element entry : entries) {
            String title = clean(text(entry, "title"));
            String link = atom ? atomLink(entry) : text(entry, "link").strip();
            if (link.isEmpty() && !atom) link = permalink(entry);
            link = absolute(link, entry, address);
            if (title.isEmpty() || !(link.startsWith("https://") || link.startsWith("http://")) || !seen.add(link)) continue;
            Instant published = atom ? time(first(text(entry, "published"), text(entry, "updated")))
                    : time(first(text(entry, "pubDate"), text(entry, "date")));
            // A time in the future is a broken clock at the publisher; the item then counts as undated.
            if (published != null && published.isAfter(now.plusSeconds(3600))) published = null;
            String publisher = source.label();
            String summary = "";
            if (teaser) {
                String named = clean(text(entry, "source"));
                if (!named.isEmpty()) {
                    publisher = named;
                    if (title.endsWith(" - " + named) && title.length() > named.length() + 3) {
                        title = title.substring(0, title.length() - named.length() - 3).strip();
                    }
                }
                summary = teaser(first(text(entry, "description"), text(entry, "summary")), title);
            }
            result.add(new ExternalNewsItem(provider, NewsKind.NEWS, title, publisher, source.language(), link,
                    published, null, now, links, summary));
        }
        return result;
    }

    /** What a feed calls itself, an empty text when it says nothing; no value when this is no feed. */
    static Optional<String> title(String xml) {
        Element root;
        try {
            root = parse(xml).getDocumentElement();
        } catch (IllegalStateException otherText) {
            return Optional.empty();
        }
        return switch (local(root)) {
            case "feed" -> Optional.of(clean(text(root, "title")));
            case "rss", "rdf" -> Optional.of(child(root, "channel").map(channel -> clean(text(channel, "title"))).orElse(""));
            default -> Optional.empty();
        };
    }

    /** A relative link resolved against the nearest {@code xml:base}, itself resolved against the feed address. */
    private static String absolute(String link, Element entry, String address) {
        if (link.isEmpty() || link.startsWith("https://") || link.startsWith("http://")) return link;
        try {
            java.net.URI base = java.net.URI.create(address);
            java.util.ArrayDeque<String> bases = new java.util.ArrayDeque<>();
            for (Node node = entry; node instanceof Element element; node = node.getParentNode()) {
                String value = element.getAttributeNS(XMLConstants.XML_NS_URI, "base");
                if (!value.isBlank()) bases.push(value.strip());
            }
            for (String value : bases) base = base.resolve(value);
            return base.resolve(link).toString();
        } catch (IllegalArgumentException malformed) {
            return link;
        }
    }

    private static Document parse(String xml) {
        if (xml == null || xml.isBlank()) throw new IllegalStateException("Der Feed ist leer.");
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            // Feeds come from the network: no document types, no external entities.
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            var builder = factory.newDocumentBuilder();
            builder.setErrorHandler(null);
            String body = xml.charAt(0) == '\uFEFF' ? xml.substring(1) : xml;
            return builder.parse(new InputSource(new StringReader(body.stripLeading())));
        } catch (Exception unreadable) {
            throw new IllegalStateException("Der Feed ist nicht lesbar.");
        }
    }

    private static void collect(Element parent, String name, List<Element> into) {
        NodeList children = parent.getChildNodes();
        for (int index = 0; index < children.getLength(); index++) {
            if (!(children.item(index) instanceof Element child)) continue;
            if (local(child).equals(name)) into.add(child);
            else if (local(child).equals("channel")) collect(child, name, into);
        }
    }

    private static String local(Node node) {
        String name = node.getLocalName() == null ? node.getNodeName() : node.getLocalName();
        return name.toLowerCase(Locale.ROOT);
    }

    /** Text of the first direct child with that name, whatever its namespace. */
    private static String text(Element parent, String name) {
        return child(parent, name).map(Element::getTextContent).orElse("");
    }

    private static Optional<Element> child(Element parent, String name) {
        NodeList children = parent.getChildNodes();
        for (int index = 0; index < children.getLength(); index++) {
            if (children.item(index) instanceof Element child && local(child).equals(name.toLowerCase(Locale.ROOT))) return Optional.of(child);
        }
        return Optional.empty();
    }

    private static String atomLink(Element entry) {
        String fallback = "";
        NodeList children = entry.getChildNodes();
        for (int index = 0; index < children.getLength(); index++) {
            if (!(children.item(index) instanceof Element child) || !local(child).equals("link")) continue;
            String rel = child.getAttribute("rel");
            String href = child.getAttribute("href").strip();
            if (rel.isEmpty() || rel.equals("alternate")) return href;
            if (fallback.isEmpty()) fallback = href;
        }
        return fallback;
    }

    private static String permalink(Element item) {
        NodeList children = item.getChildNodes();
        for (int index = 0; index < children.getLength(); index++) {
            if (children.item(index) instanceof Element child && local(child).equals("guid")
                    && !"false".equalsIgnoreCase(child.getAttribute("isPermaLink"))) {
                return child.getTextContent() == null ? "" : child.getTextContent().strip();
            }
        }
        return "";
    }

    private static String first(String preferred, String other) {
        return preferred.isBlank() ? other : preferred;
    }

    /** Titles sometimes carry markup or line breaks. */
    private static String clean(String title) {
        return title.replaceAll("<[^>]{1,200}>", " ").replaceAll("\\s+", " ").strip();
    }

    /** The feed's short text about an item without markup, cut after a few sentences; empty when it only repeats the title. */
    static String teaser(String description, String title) {
        String plain = description.replaceAll("(?s)<[^>]{1,2000}>", " ").replace("&nbsp;", " ").replace("&amp;", "&")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")
                .replaceAll("\\s+", " ").strip();
        if (plain.isEmpty() || plain.startsWith(title) || title.startsWith(plain)) return "";
        return plain.length() <= TEASER ? plain : plain.substring(0, TEASER).stripTrailing() + " …";
    }

    private static final int TEASER = 400;

    static Instant time(String value) {
        String text = value == null ? "" : value.strip();
        if (text.isEmpty()) return null;
        try {
            return OffsetDateTime.parse(text).toInstant();
        } catch (DateTimeParseException notIso) {
            // RSS writes RFC 1123, often with a zone name instead of an offset.
        }
        String normal = text.replaceAll("\\s+", " ").replaceFirst(" (UT|UTC|Z)$", " GMT")
                .replaceFirst(" EST$", " -0500").replaceFirst(" EDT$", " -0400")
                .replaceFirst(" CST$", " -0600").replaceFirst(" CDT$", " -0500")
                .replaceFirst(" PST$", " -0800").replaceFirst(" PDT$", " -0700");
        try {
            return ZonedDateTime.parse(normal, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
        } catch (DateTimeParseException unknown) {
            return null;
        }
    }
}
