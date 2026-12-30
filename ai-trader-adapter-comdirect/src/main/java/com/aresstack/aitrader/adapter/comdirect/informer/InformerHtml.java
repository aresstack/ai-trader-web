package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.domain.InfoSection;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reading helpers for the Informer's server-rendered pages: tables as labelled sections, row
 * label/value pairs, and German numbers with their unit text. Truncated labels carry the full
 * text in a {@code title} attribute, which wins over the shortened cell text.
 */
final class InformerHtml {
    /** Names of parameters that belong to the login or the customer and not to the page. */
    private static final Pattern PRIVATE = Pattern.compile(".*(?:sess|token|ticket|auth(?!or)|login|passw|secret|csrf|cookie|signat|kunde|konto|depot|user|zugang|customer|account).*"
            + "|(?:.*_)?sid|state|execution|key|pin|tan", Pattern.CASE_INSENSITIVE);
    /** What a page names its things by: numbers, codes and words, no long mixture as a session has it. */
    private static final Pattern PLAIN_VALUE = Pattern.compile("(?=.{1,80}$)(?!(?=.*\\d)(?=.*\\p{L})[\\p{L}\\d]{24,}$)[\\p{L}\\d_.,:+%/-]+");
    private static final Pattern NUMBER = Pattern.compile("^([+-]?)\\s*(\\d{1,3}(?:\\.\\d{3})*(?:,\\d+)?|\\d+(?:,\\d+)?)(?![\\d.,]*\\d)\\s*(.*)$");

    private InformerHtml() {
    }

    /** A number as the provider shows it, split into its value and the unit text that follows. */
    record Figure(BigDecimal value, String unit) { }

    /** Visible text with non-breaking spaces normalised; a {@code title} attribute replaces truncated text. */
    static String text(Element element) {
        if (element == null) return "";
        Element titled = element.selectFirst("[title]");
        String text = titled != null && titled.hasAttr("title") && !titled.attr("title").isBlank()
                && element.text().contains("..") ? titled.attr("title") : element.text();
        // Long words carry invisible marks where they may be split.
        return text.replace("\u00ad", "").replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
    }

    /** Parse "211,53 Mrd. EUR", "+2,23 %", "110.650", "--"; empty for placeholders. */
    static Optional<Figure> figure(String raw) {
        if (raw == null) return Optional.empty();
        String text = raw.replace(' ', ' ').strip();
        if (text.isEmpty() || text.equals("--") || text.equals("-") || text.equals("n.a.") || text.equals("k.A.")) return Optional.empty();
        Matcher matcher = NUMBER.matcher(text);
        if (!matcher.matches()) return Optional.empty();
        String digits = matcher.group(2).replace(".", "").replace(',', '.');
        BigDecimal value = new BigDecimal(digits);
        if (matcher.group(1).equals("-")) value = value.negate();
        return Optional.of(new Figure(value, matcher.group(3).strip()));
    }

    /** True when the text is a placeholder the provider uses for "no figure". */
    static boolean placeholder(String text) {
        String stripped = text == null ? "" : text.strip();
        return stripped.isEmpty() || stripped.equals("--") || stripped.equals("-");
    }

    /** Label/value pairs of a two-column table whose first cell is the label. */
    static Map<String, String> pairs(Element table) {
        Map<String, String> pairs = new LinkedHashMap<>();
        if (table == null) return pairs;
        for (Element row : table.select("tr")) {
            Elements cells = row.select("> th, > td");
            if (cells.size() < 2) continue;
            String label = text(cells.get(0)).replaceAll(":$", "");
            if (label.isEmpty() || pairs.containsKey(label)) continue;
            pairs.put(label, text(cells.get(1)));
        }
        return pairs;
    }

    /** Every table of the document as a section titled by its nearest preceding heading or caption. */
    static List<InfoSection> sections(Document document) {
        List<InfoSection> sections = new ArrayList<>();
        for (Element table : document.select("table")) {
            InfoSection section = section(table);
            if (!section.isEmpty()) sections.add(section);
        }
        return sections;
    }

    static InfoSection section(Element table) {
        return section(table, title(table));
    }

    static InfoSection section(Element table, String title) {
        List<String> columns = new ArrayList<>();
        Element head = table.selectFirst("thead");
        if (head != null) {
            for (Element cell : head.select("th, td")) {
                if (cell.hasClass("hidden-all")) continue;
                columns.add(once(text(cell)));
            }
        }
        List<List<String>> rows = new ArrayList<>();
        List<Element> bodyRows = List.copyOf(table.selectFirst("tbody") != null ? table.selectFirst("tbody").select("> tr") : table.select("> tr"));
        if (columns.isEmpty() && bodyRows.size() > 1) {
            // Without a head of its own a table names its columns in a first row of header cells or at every cell.
            Elements first = bodyRows.get(0).select("> th, > td");
            if (first.size() > 1 && first.stream().allMatch(cell -> cell.tagName().equals("th"))) {
                for (Element cell : first) {
                    if (!cell.hasClass("hidden-all")) columns.add(once(text(cell)));
                }
                bodyRows = bodyRows.subList(1, bodyRows.size());
            } else if (first.size() > 1 && first.stream().allMatch(cell -> !cell.attr("data-label").isBlank())) {
                for (Element cell : first) columns.add(cell.attr("data-label").strip());
            }
        }
        for (Element row : bodyRows) {
            List<String> cells = new ArrayList<>();
            for (Element cell : row.select("> th, > td")) {
                // Mobile duplicates of the row label are hidden on the desktop and would double the label.
                if (cell.hasClass("table__column-mobile-toggle") || cell.hasClass("hidden-all")) continue;
                String text = text(cell);
                // A direction is a picture on these pages; in the snapshot it has to be a sign.
                if (text.length() <= 2 && cells.size() < columns.size() && PageSigns.column(columns.get(cells.size()))) text = PageSigns.sign(cell);
                cells.add(text);
            }
            if (cells.stream().anyMatch(cell -> !cell.isEmpty())) rows.add(cells);
        }
        return new InfoSection(title, columns, rows);
    }

    /** A head that is a link for sorting says its word twice, once of it for narrow screens. */
    private static String once(String text) {
        int half = text.length() / 2;
        return text.length() % 2 == 1 && text.charAt(half) == ' ' && text.substring(0, half).equals(text.substring(half + 1)) ? text.substring(0, half) : text;
    }

    /**
     * The table that belongs to a heading of a page with many: the first one behind it, unless another heading stands
     * in between, or the one whose own head it is.
     */
    static Optional<Element> tableOf(Document document, Pattern heading) {
        boolean open = false;
        for (Element element : document.getAllElements()) {
            String tag = element.tagName();
            if (tag.equals("table") && open) return Optional.of(element);
            boolean names = heading.matcher(text(element)).matches();
            if (names && (tag.equals("th") || tag.equals("caption") || element.closest("thead") != null)) {
                Element table = element.closest("table");
                if (table != null) return Optional.of(table);
            }
            if (tag.matches("h[1-6]")) open = names;
            else if (names && element.closest("table") == null) open = true;
        }
        return Optional.empty();
    }

    /** The heading that introduces a table: a caption, a heading inside the header, or the previous h2/h3/h4. */
    static String title(Element table) {
        Element caption = table.selectFirst("caption");
        if (caption != null && !text(caption).isEmpty()) return text(caption);
        Element headHeading = table.selectFirst("thead h2, thead h3, thead h4");
        if (headHeading != null) return text(headHeading);
        Element cursor = table;
        for (int depth = 0; cursor != null && depth < 6; depth++) {
            Element previous = cursor.previousElementSibling();
            while (previous != null) {
                if (previous.tagName().matches("h[1-6]")) return text(previous);
                Element nested = previous.selectFirst("h1, h2, h3, h4, h5, h6");
                if (nested != null && !previous.tagName().equals("table")) return text(nested);
                previous = previous.previousElementSibling();
            }
            cursor = cursor.parent();
        }
        return "";
    }

    /** The table that follows a heading whose text contains the given words. */
    static Optional<Element> tableUnder(Document document, String headingContains) {
        for (Element heading : document.select("h1, h2, h3, h4, th, caption, span, div, p")) {
            if (!heading.ownText().contains(headingContains)) continue;
            Element table = heading.tagName().equals("th") || heading.tagName().equals("caption") ? heading.closest("table")
                    : nextTable(heading);
            if (table != null) return Optional.of(table);
        }
        return Optional.empty();
    }

    private static Element nextTable(Element heading) {
        Element cursor = heading;
        for (int depth = 0; cursor != null && depth < 4; depth++) {
            Element next = cursor.nextElementSibling();
            while (next != null) {
                if (next.tagName().equals("table")) return next;
                Element nested = next.selectFirst("table");
                if (nested != null) return nested;
                next = next.nextElementSibling();
            }
            cursor = cursor.parent();
        }
        return null;
    }

    /**
     * True when the browser landed on the customer login instead of the page asked for. The
     * customer host alone is no sign of that: with a session the Informer itself is served from
     * {@code kunde.comdirect.de/inf/…}. Only a login path counts.
     */
    static boolean loginRedirect(String url) {
        if (url == null) return false;
        String path = path(url).toLowerCase();
        if (path.startsWith("/inf/")) return false;
        return path.contains("/lp/wt/login") || path.contains("login") || path.contains("anmeld");
    }

    /** True when the address or the page itself is a login: a password field and nothing of the Informer. */
    static boolean loginWall(String url, Document document) {
        if (loginRedirect(url)) return true;
        return document != null && document.selectFirst("input[type=password]") != null
                && document.selectFirst("table") == null;
    }

    /** Host and path of an address for a diagnosis; what follows them may carry session data and is dropped. */
    static String place(String url) {
        if (url == null || url.isBlank()) return "(keine Adresse)";
        String place;
        try {
            java.net.URI uri = java.net.URI.create(url.strip());
            place = (uri.getHost() == null ? "" : uri.getHost()) + (uri.getRawPath() == null ? "" : uri.getRawPath());
        } catch (IllegalArgumentException malformed) {
            place = url.replaceAll("[?#].*$", "").replaceFirst("^https?://", "");
        }
        return place.replaceAll(";.*$", "");
    }

    /**
     * An address to keep and to open later in the user's own browser: the public host, which asks for a login where
     * one is needed, and no parameter that belongs to the login or the customer.
     */
    static String shareable(String url) {
        if (url == null || !url.startsWith("http")) return "";
        String place = place(url).replaceFirst("^kunde\\.comdirect\\.de/", "www.comdirect.de/");
        List<String> kept = parameters(url).stream().filter(InformerHtml::harmless).toList();
        return "https://" + place + (kept.isEmpty() ? "" : "?" + String.join("&", kept));
    }

    /** What an address asks a page for, for the log: names only, and of those that belong to the login only how many there are. */
    static String asked(String url) {
        List<String> all = parameters(url);
        List<String> kept = all.stream().filter(InformerHtml::harmless).map(part -> part.substring(0, part.indexOf('='))).distinct().toList();
        long hidden = all.stream().filter(part -> !harmless(part)).count();
        return (kept.isEmpty() ? "ohne Parameter" : "Parameter " + String.join(", ", kept)) + (hidden == 0 ? "" : ", " + hidden + " weitere");
    }

    /** The value of a parameter as it stands in the address; empty when it is not there. */
    static String parameter(String url, String name) {
        return parameters(url).stream().filter(part -> part.toUpperCase(Locale.ROOT).startsWith(name.toUpperCase(Locale.ROOT) + "="))
                .map(part -> part.substring(name.length() + 1)).findFirst().orElse("");
    }

    private static List<String> parameters(String url) {
        int start = url == null ? -1 : url.indexOf('?');
        if (start < 0) return List.of();
        return java.util.Arrays.stream(url.substring(start + 1).replaceAll("#.*$", "").split("&")).filter(part -> part.indexOf('=') > 0).toList();
    }

    private static boolean harmless(String parameter) {
        int equals = parameter.indexOf('=');
        String name = parameter.substring(0, equals);
        return name.matches("[\\w.-]{1,40}") && !PRIVATE.matcher(name).matches() && PLAIN_VALUE.matcher(parameter.substring(equals + 1)).matches();
    }

    private static String path(String url) {
        try {
            String path = java.net.URI.create(url.strip()).getRawPath();
            return path == null ? "" : path;
        } catch (IllegalArgumentException malformed) {
            return url;
        }
    }
}
