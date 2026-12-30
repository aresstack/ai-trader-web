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
import java.util.Set;

/**
 * One page of the customer area as this program may use it: the tables and texts about the share,
 * without navigation, order buttons and everything about the customer. The page's layout behind
 * the login was never seen, so nothing here expects a certain one.
 */
final class InformerPage {
    /** What frames the content on every page and says nothing about the share. */
    private static final String FRAME = "script, style, noscript, template, svg, header, nav, footer, select, button, .button, a[class*=btn], "
            + "[role=navigation], [role=banner], [role=contentinfo], [role=tablist], com-tabs-page, .breadcrumb, .hidden-all, "
            + "form:has(input[type=password])";
    private static final Set<String> BLOCKS = Set.of("p", "div", "li", "ul", "ol", "dl", "dt", "dd", "section", "article", "br", "tr",
            "figure", "figcaption", "blockquote", "main", "aside", "form", "fieldset", "summary", "details");
    private static final int LINES = 60;
    private static final int LENGTH = 600;

    /** A link of the page: its words and its full address. The address is for following, never for the log. */
    record Link(String text, String url) {
        String place() {
            return InformerHtml.place(url);
        }
    }

    private final String url;
    private final String heading;
    private final boolean customersOnly;
    private final boolean login;
    private final CustomerLines customer;
    private final List<InfoSection> tables = new ArrayList<>();
    private final List<InfoSection> texts = new ArrayList<>();
    private final List<Link> links = new ArrayList<>();
    private final List<String> frames = new ArrayList<>();
    private int personal;

    static InformerPage of(String url, String html, List<BrowserBridge.Frame> frames) {
        return new InformerPage(url, Jsoup.parse(html, url), frames);
    }

    private InformerPage(String url, Document document, List<BrowserBridge.Frame> inner) {
        this.url = url;
        login = InformerHtml.loginWall(url, document);
        customer = new CustomerLines(document);
        Element title = document.selectFirst("h1");
        String text = title == null ? "" : InformerHtml.text(title);
        heading = customer.personal(text) ? "" : text;
        String all = document.text();
        customersOnly = all.contains("FÜR KUNDEN") || all.contains("Als comdirect Kunde erhalten Sie") || all.contains("nur für Kunden");
        for (Element link : document.select("a[href]")) {
            String target = link.absUrl("href");
            if (!target.startsWith("http")) continue;
            links.add(new Link(InformerHtml.text(link), target));
        }
        read(document);
        for (BrowserBridge.Frame frame : inner) {
            Document content = Jsoup.parse(frame.html(), frame.url());
            if (content.text().length() < 40) continue;
            frames.add(InformerHtml.place(frame.url()));
            read(content);
        }
    }

    private void read(Document document) {
        Document content = document.clone();
        content.select(FRAME).remove();
        Element main = main(content);
        for (Element table : main.select("table")) {
            // A table that only lays out other tables would repeat their text.
            if (table.selectFirst("table table") != null) continue;
            add(tables, InformerHtml.section(table));
        }
        for (Element list : main.select("dl")) add(tables, definitions(list));
        main.select("table, dl").remove();
        for (InfoSection section : texts(main)) add(texts, section);
    }

    private void add(List<InfoSection> target, InfoSection section) {
        if (section.isEmpty()) return;
        InfoSection kept = customer.without(section);
        personal += section.rows().size() - kept.rows().size();
        if (!kept.isEmpty()) target.add(kept);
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
                    text.append(words.getWholeText().replaceAll("\\s+", " "));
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
            String line = raw.replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
            if (line.length() < 2) continue;
            if (lines.size() == LINES) break;
            lines.add(line.length() > LENGTH ? line.substring(0, LENGTH) + " …" : line);
        }
        text.setLength(0);
        if (!lines.isEmpty()) sections.add(new InfoSection(title, List.of(), lines.stream().map(List::of).toList()));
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

    /** How many lines and rows about the customer were left out. */
    int personal() {
        return personal;
    }
}
