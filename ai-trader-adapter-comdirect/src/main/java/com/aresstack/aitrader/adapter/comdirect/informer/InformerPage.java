package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.domain.InfoSection;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.Elements;
import org.jsoup.select.NodeTraversor;
import org.jsoup.select.NodeVisitor;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * One page of the customer area as this program may use it: the tables and texts about the share,
 * without navigation, the line of indexes, the block with the price, advertising, order buttons and
 * everything about the customer. All of that is told by its words and shape, not by a certain layout.
 */
final class InformerPage {
    /** What frames the content on every page and says nothing about the share. */
    private static final String FRAME = "script, style, noscript, template, header, nav, footer, select, button, .button, a[class*=btn], "
            + "[role=navigation], [role=banner], [role=contentinfo], [role=tablist], com-tabs-page, .breadcrumb, .hidden-all, "
            + "form:has(input[type=password])";
    static final Set<String> BLOCKS = Set.of("p", "div", "li", "ul", "ol", "dl", "dt", "dd", "section", "article", "br", "tr",
            "figure", "figcaption", "blockquote", "main", "aside", "form", "fieldset", "summary", "details");
    private static final int LINES = 60;
    private static final int LENGTH = 600;
    /** Around the words of a link while the lines are put together. */
    private static final char LINK = '\u0001', END = '\u0002';
    /** A line of nothing but short links leads to other pages and says nothing itself; a headline is longer. */
    private static final Pattern WAYS = Pattern.compile("(?:[^\\p{L}\\d\\x01\\x02]*\\x01[^\\x01\\x02]{0,39}\\x02)+[^\\p{L}\\d\\x01\\x02]*");
    /** "DAX 24.100 +0,15 %": a cell of the line of indexes that runs along the top of every page. */
    private static final Pattern QUOTE = Pattern.compile("\\S.*\\s\\d[\\d.]*(?:,\\d+)?\\s+[+±-]?\\d+,\\d+\\s*%.*");
    /** Rows of the block that shows the price next to the name on every page. */
    private static final Set<String> PRICE = Set.of("börse", "stand", "kgve", "dive", "realtime", "tages-vol.", "enthaltene werte", "aktuell", "zeit", "geld", "brief");
    /** What a page adds for other reasons than the share: offers of partners and what the law wants to be said about them. */
    private static final Pattern OFFER = Pattern.compile("\\bwerbung\\b|sponsored by|basisprospekt|kleinanleger|endgültigen bedingungen|partner-derivate|hebelprodukte auf|knock-out"
            + "|wikifolio|\\bder emittent\\b|zertifikaten? geeignet|ein produkt zu erwerben|performanceangaben|markierte kurse werden", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    /** A table that speaks about analysts is no offer, whatever heading stands above it. */
    private static final Pattern SUBJECT = Pattern.compile("analyst|progn|kursziel|\\btitel\\b", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    /** Said below the prices of every page, also to customers: no sign that this page is closed to them. */
    private static final Pattern REALTIME = Pattern.compile("nur für Kunden in Realtime", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /**
     * A link of the page: its words and its full address. The address is for following, never for the log.
     *
     * @param row the words of the table row it stands in, empty outside of tables
     */
    record Link(String text, String url, String row) {
        Link(String text, String url) {
            this(text, url, "");
        }

        String place() {
            return InformerHtml.place(url);
        }
    }

    private final String url;
    private final Document document;
    private final String heading;
    private final boolean customersOnly;
    private final boolean login;
    private final boolean index;
    private final CustomerLines customer;
    private final List<InfoSection> tables = new ArrayList<>();
    private final List<InfoSection> texts = new ArrayList<>();
    private final List<Link> links = new ArrayList<>();
    private final List<String> frames = new ArrayList<>();
    private final List<String> signs = new ArrayList<>();
    private int personal;
    private int framed;

    static InformerPage of(String url, String html, List<BrowserBridge.Frame> frames) {
        return new InformerPage(url, Jsoup.parse(html, url), frames);
    }

    private InformerPage(String url, Document document, List<BrowserBridge.Frame> inner) {
        this.url = url;
        this.document = document;
        login = InformerHtml.loginWall(url, document);
        customer = new CustomerLines(document);
        Element title = document.selectFirst("h1");
        String text = title == null ? "" : InformerHtml.text(title);
        heading = customer.personal(text) ? "" : text;
        index = index(url, document);
        String all = REALTIME.matcher(document.text()).replaceAll("");
        customersOnly = !signedIn(document)
                && (all.contains("FÜR KUNDEN") || all.contains("Als comdirect Kunde erhalten Sie") || all.contains("nur für Kunden"));
        for (Element link : document.select("a[href]")) {
            String target = link.absUrl("href");
            if (!target.startsWith("http")) continue;
            Element row = link.closest("tr");
            links.add(new Link(InformerHtml.text(link), target, row == null ? "" : row.text().replace('\u00a0', ' ').replaceAll("\\s+", " ").strip()));
        }
        read(document);
        for (BrowserBridge.Frame frame : inner) {
            Document content = Jsoup.parse(frame.html(), frame.url());
            if (content.text().length() < 40) continue;
            frames.add(InformerHtml.place(frame.url()));
            read(content);
        }
    }

    /** A copy of the page without what frames it. A drawn icon keeps its name, but its words are no text of the page. */
    static Document content(Document document) {
        Document content = document.clone();
        content.select(FRAME).remove();
        for (Element icon : content.select("svg")) {
            String words = InformerHtml.text(icon);
            if (!words.isEmpty()) icon.attr("aria-label", words);
            icon.select("title, desc, text").remove();
        }
        return content;
    }

    private void read(Document document) {
        Element main = main(content(document));
        for (Element table : main.select("table")) {
            Element own = table;
            if (table.selectFirst("table table") != null) {
                // A table that lays out others would repeat their text; only its own rows are of use.
                own = table.clone();
                own.select("tr:has(table)").remove();
            }
            add(tables, InformerHtml.section(own, InformerHtml.title(table)));
            signs.addAll(PageSigns.describe(own));
        }
        for (Element list : main.select("dl")) add(tables, definitions(list));
        main.select("table, dl").remove();
        for (InfoSection section : texts(main)) add(texts, section);
    }

    private void add(List<InfoSection> target, InfoSection section) {
        if (section.isEmpty()) return;
        if (frame(section)) {
            framed++;
            return;
        }
        InfoSection kept = customer.without(section);
        personal += section.rows().size() - kept.rows().size();
        if (!kept.isEmpty()) target.add(kept);
    }

    /** What stands around the content of every page: the line of indexes, the block with the price and the partners' offers. */
    private static boolean frame(InfoSection section) {
        List<List<String>> rows = section.rows();
        if (section.columns().isEmpty() && rows.size() == 1 && rows.get(0).size() >= 4) {
            long quotes = rows.get(0).stream().filter(cell -> QUOTE.matcher(cell).matches()).count();
            if (quotes >= 3 && quotes * 2 >= rows.get(0).size()) return true;
        }
        long prices = rows.stream().filter(row -> row.size() > 1).map(row -> row.get(0).toLowerCase(Locale.GERMAN).replaceAll(":$", "")).filter(PRICE::contains).count();
        return prices >= 2 || OFFER.matcher(section.title()).find() && !SUBJECT.matcher(section.columns() + " " + rows).find()
                && AnalystReading.consensus(List.of(section), List.of()) == null;
    }

    /** True for the page of an index: it says so behind its name or in the path that leads to it. */
    static boolean index(String url, Document document) {
        if (InformerHtml.place(url).contains("/inf/indizes")) return true;
        Element title = document.selectFirst("h1");
        if (title != null && InformerHtml.text(title).matches("(?i).*\\S\\s+Index")) return true;
        for (Element path : document.select("[class*=breadcrumb], [id*=breadcrumb], [aria-label*=breadcrumb]")) {
            if (path.text().matches("(?s).*\\bIndizes\\b.*") && !path.text().matches("(?s).*\\bAktien\\b.*")) return true;
        }
        // "Index   WKN: 000002" below the name.
        for (Element kind : document.getElementsMatchingOwnText("^\\s*Index\\s*$")) {
            if (kind.parent() != null && kind.parent().text().matches("Index\\s+WKN\\b.*")) return true;
        }
        return false;
    }

    /** With a session every page offers to end it. */
    private static boolean signedIn(Document document) {
        for (Element element : document.select("a, button, [role=button], input[type=submit]")) {
            if (InformerHtml.text(element).matches("(?i)(logout|abmelden|ausloggen)")) return true;
        }
        return false;
    }

    /** The page's main part when it names one, otherwise all that is left without the frame. */
    private static Element main(Document document) {
        for (String selector : List.of("main", "[role=main]", "#main", "#content", "#inhalt")) {
            Element candidate = document.selectFirst(selector);
            if (candidate != null && candidate.text().length() > 200) return candidate;
        }
        return document.body();
    }

    /** A definition list reads like a table of two columns. */
    private static InfoSection definitions(Element list) {
        List<List<String>> rows = new ArrayList<>();
        for (Element term : list.select("dt")) {
            Element value = term.nextElementSibling();
            if (value != null && value.tagName().equals("dd")) rows.add(List.of(InformerHtml.text(term), InformerHtml.text(value)));
        }
        return new InfoSection(InformerHtml.title(list), List.of(), rows);
    }

    /** Everything outside the tables, line by line under its heading. */
    private static List<InfoSection> texts(Element main) {
        List<InfoSection> sections = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        String[] title = {""};
        NodeTraversor.traverse(new NodeVisitor() {
            private Element inHeading;

            @Override public void head(Node node, int depth) {
                if (inHeading != null) return;
                if (node instanceof TextNode words) {
                    // A line break of the source is no line of the page.
                    String shown = words.getWholeText().replaceAll("\\s+", " ");
                    boolean link = !shown.isBlank() && words.parent() instanceof Element parent && parent.closest("a[href]") != null;
                    text.append(link ? LINK + shown.strip() + END + " " : shown);
                } else if (node instanceof Element element) {
                    if (element.tagName().matches("h[1-6]")) {
                        flush(sections, title[0], text);
                        title[0] = InformerHtml.text(element);
                        inHeading = element;
                    } else {
                        // Two neighbouring elements are two words, even without a blank between them.
                        text.append(BLOCKS.contains(element.tagName()) ? '\n' : ' ');
                    }
                }
            }

            @Override public void tail(Node node, int depth) {
                if (node == inHeading) inHeading = null;
                else if (inHeading == null && node instanceof Element element && BLOCKS.contains(element.tagName())) text.append('\n');
            }
        }, main);
        flush(sections, title[0], text);
        return sections;
    }

    private static void flush(List<InfoSection> sections, String title, StringBuilder text) {
        Set<String> lines = new LinkedHashSet<>();
        for (String raw : text.toString().split("\n")) {
            if (WAYS.matcher(raw.strip()).matches()) continue;
            String line = raw.replaceAll("[\\x01\\x02\u00ad]", "").replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
            if (line.length() < 2 || OFFER.matcher(line).find()) continue;
            if (lines.size() == LINES) break;
            lines.add(line.length() > LENGTH ? line.substring(0, LENGTH) + " …" : line);
        }
        text.setLength(0);
        if (!lines.isEmpty()) sections.add(new InfoSection(title, List.of(), lines.stream().map(List::of).toList()));
    }

    /** The whole page as the browser showed it, frame included. */
    Document document() {
        return document;
    }

    /** What on this page is about the customer. */
    CustomerLines customer() {
        return customer;
    }

    String url() {
        return url;
    }

    String place() {
        return InformerHtml.place(url);
    }

    String heading() {
        return heading;
    }

    /** The page is the login instead of what was asked for. */
    boolean login() {
        return login;
    }

    /** The page tells visitors that this part is for customers, so the login does not count here. */
    boolean customersOnly() {
        return customersOnly;
    }

    List<InfoSection> tables() {
        return List.copyOf(tables);
    }

    List<InfoSection> texts() {
        return List.copyOf(texts);
    }

    List<Link> links() {
        return List.copyOf(links);
    }

    /** Host and path of the frames whose content was read as well. */
    List<String> frames() {
        return List.copyOf(frames);
    }

    /** True for the page of an index. */
    boolean index() {
        return index;
    }

    /** How the page names the arrows and dots of its lists, for the log. */
    List<String> signs() {
        return List.copyOf(signs);
    }

    /** How many parts around the content were left out: indexes, price and offers. */
    int framed() {
        return framed;
    }

    /** How many lines and rows about the customer were left out. */
    int personal() {
        return personal;
    }
}
