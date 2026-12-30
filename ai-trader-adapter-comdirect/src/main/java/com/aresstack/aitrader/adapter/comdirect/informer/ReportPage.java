package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.application.company.AgencyText;
import com.aresstack.aitrader.application.company.AnalystHouses;
import com.aresstack.aitrader.application.company.AnalystLists;
import com.aresstack.aitrader.application.company.AnalystWords;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystReport;
import com.aresstack.aitrader.domain.HouseRecord;
import com.aresstack.aitrader.domain.InfoSection;
import com.aresstack.aitrader.domain.OtherCall;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.NodeTraversor;
import org.jsoup.select.NodeVisitor;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The page behind the headline of a call: the report itself, how often its house was right so far, the house's other
 * calls, and the ways from there to the comparison of all houses and to the page's help.
 *
 * <p>Everything is found by its words. The report is what stands below the headline down to the line that names its
 * source, wherever the page puts it; a page that shows another call yields none.
 */
final class ReportPage {
    /** A line this long is a sentence; shorter ones are names, days and labels. */
    private static final int SENTENCE = 80;
    /** No report is longer; what follows would be the rest of the page. */
    private static final int LONGEST = 12_000;
    private static final int CALLS = 10;
    /** A row of a list is short; a row that lays out the whole page is not. */
    private static final int ROW = 400;
    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    /** "Analysten-Bewertung - 14.12.26 09:51" above the report. */
    private static final Pattern HEAD = Pattern.compile("Analysten-?\\s?Bewertung\\s*[-–]\\s*(\\d{2}\\.\\d{2}\\.\\d{2,4})(?:\\s+(\\d{1,2}):(\\d{2}))?", FLAGS);
    private static final Pattern SOURCE = Pattern.compile("^Quelle\\s*:?\\s*(.{0,80})$");
    private static final Pattern LAST = Pattern.compile("\\s*\\bQuelle:\\s*([^.:]{2,60})$");
    /** Where the report is over when no source is named. */
    private static final Pattern NEXT = Pattern.compile("^(?:Auswahl Analyse|Analyst im Fokus|Überblick|Weitere (?:Analysen|News|Nachrichten|Meldungen)|Hinweis: Für weitere Informationen"
            + "|Zusammenfassung der Analyse)");
    private static final Pattern RATE = Pattern.compile("eingetroffen|trefferquote", FLAGS);
    private static final Pattern COUNT = Pattern.compile("anzahl (?:der )?(?:progn|analysen|empfehl)", FLAGS);
    private static final Pattern OTHERS = Pattern.compile("weitere analysen (?:dieses|des|von|der)\\b", FLAGS);
    private static final Pattern COMPARISON = Pattern.compile("analysten-?\\s?vergleich|vergleich der analysten", FLAGS);
    private static final Pattern HELP = Pattern.compile("\\bhilfe|\\bhelp\\b|^\\?$|erklärung|erläuterung|glossar|legende", FLAGS);
    private static final Pattern ISIN = Pattern.compile("[A-Z]{2}[A-Z0-9]{9}\\d");

    private final InformerPage page;
    private final AnalystRating rating;
    private boolean told;
    private String text = "";
    private String disclosure = "";
    private String source = "";
    private LocalDate date;
    private LocalTime time;
    private String focus = "";
    private final HouseRecord house;
    private String comparison = "";
    /** How the button to the comparison is built when it has no address, for the log. */
    private String button = "";
    private final List<String> help = new ArrayList<>();
    private final String explanation;

    /** A piece of the page that stands in lines of its own. */
    private record Block(String text, boolean heading, boolean row) { }

    ReportPage(InformerPage page, AnalystRating rating, Instant now) {
        this.page = page;
        this.rating = rating;
        List<Block> blocks = blocks(page.document());
        head(blocks);
        find(blocks);
        house = house(blocks, now);
        ways();
        explanation = Explanation.of(page, text);
    }

    // ── Report ─────────────────────────────────────────────────

    private static List<Block> blocks(Document document) {
        Element body = InformerPage.content(document).body();
        List<Block> blocks = new ArrayList<>();
        NodeTraversor.traverse(new NodeVisitor() {
            private final StringBuilder text = new StringBuilder();
            private Element owner = body;

            @Override public void head(Node node, int depth) {
                if (node instanceof TextNode words) {
                    if (text.toString().isBlank() && words.parent() instanceof Element parent) owner = parent;
                    text.append(words.getWholeText());
                } else if (opens(node)) {
                    end();
                }
            }

            @Override public void tail(Node node, int depth) {
                if (opens(node)) end();
            }

            private void end() {
                String line = clean(text.toString());
                text.setLength(0);
                if (line.isEmpty()) return;
                Element row = owner.closest("tr");
                boolean listed = row != null && row.text().length() < ROW && AnalystLists.day(row.text()) != null;
                blocks.add(new Block(line, owner.closest("h1, h2, h3, h4, h5, h6") != null, listed));
            }
        }, body);
        return blocks;
    }

    private static boolean opens(Node node) {
        return node instanceof Element element && (InformerPage.BLOCKS.contains(element.tagName()) || element.tagName().matches("h[1-6]|t(?:able|body|head|foot|d|h)"));
    }

    private static String clean(String text) {
        return text.replace("\u00ad", "").replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
    }

    private void head(List<Block> blocks) {
        for (Block block : blocks) {
            Matcher head = HEAD.matcher(block.text());
            if (!head.find()) continue;
            date = AnalystLists.day(head.group(1));
            if (head.group(2) != null && Integer.parseInt(head.group(2)) < 24 && Integer.parseInt(head.group(3)) < 60) {
                time = LocalTime.of(Integer.parseInt(head.group(2)), Integer.parseInt(head.group(3)));
            }
            return;
        }
    }

    private void find(List<Block> blocks) {
        // The same headline of another day is another call.
        if (date != null && rating.date() != null && !date.equals(rating.date())) return;
        String headline = rating.note();
        String wanted = letters(headline);
        if (wanted.length() < 12) return;
        for (int i = 0; i < blocks.size(); i++) {
            Block block = blocks.get(i);
            if (block.row()) continue;
            if (block.text().startsWith(headline) && block.text().length() > headline.length() + SENTENCE) {
                told = true;
                below(blocks, i + 1, block.text().substring(headline.length()).strip(), wanted);
            } else if (same(letters(block.text()), wanted)) {
                told = true;
                below(blocks, i + 1, "", wanted);
            }
        }
        if (told || date == null || time == null || !time.equals(rating.time())) return;
        // Written in another way than in the list, but of the same day and minute.
        for (int i = 0; i < blocks.size(); i++) {
            if (!HEAD.matcher(blocks.get(i).text()).find()) continue;
            told = true;
            below(blocks, i + 1, "", wanted);
            return;
        }
    }

    /** What stands below a headline, kept when it is more than what stood below it elsewhere on the page. */
    private void below(List<Block> blocks, int from, String first, String headline) {
        List<String> lines = new ArrayList<>();
        if (!first.isEmpty()) lines.add(first);
        String named = "";
        int length = first.length();
        for (int i = from; i < blocks.size() && length < LONGEST; i++) {
            Block block = blocks.get(i);
            Matcher line = SOURCE.matcher(block.text());
            if (line.matches()) {
                named = !line.group(1).isBlank() ? line.group(1) : i + 1 < blocks.size() ? blocks.get(i + 1).text() : "";
                if (lines.isEmpty()) continue;
                break;
            }
            if (same(letters(block.text()), headline)) continue;
            if (block.heading() || block.row() || NEXT.matcher(block.text()).find()) break;
            if (block.text().length() < SENTENCE) {
                // A day, a place or a name may stand between the headline and the report.
                if (lines.isEmpty() || page.customer().personal(block.text())) continue;
            }
            lines.add(block.text());
            length += block.text().length();
        }
        if (length <= text.length() + disclosure.length()) return;
        if (named.isEmpty()) {
            Matcher last = LAST.matcher(lines.getLast());
            if (last.find()) {
                named = last.group(1);
                lines.set(lines.size() - 1, lines.getLast().substring(0, last.start()));
            }
        }
        AgencyText parts = AgencyText.of(lines);
        text = parts.text();
        disclosure = parts.disclosure();
        source = named.length() > 80 ? "" : AnalystHouses.written(named);
    }

    /** One of them may be cut off or carry the agency's mark in front. */
    private static boolean same(String text, String wanted) {
        return !text.isEmpty() && (text.equals(wanted) || text.endsWith(wanted) && text.length() < wanted.length() + 30 || text.length() >= 30 && wanted.startsWith(text));
    }

    private static String letters(String text) {
        return text.toLowerCase(Locale.GERMAN).replaceAll("[^\\p{L}\\d]+", "");
    }

    // ── House ──────────────────────────────────────────────────

    private HouseRecord house(List<Block> blocks, Instant now) {
        Integer forecasts = null;
        BigDecimal rate = null;
        List<InfoSection> parts = new ArrayList<>(page.tables());
        for (InfoSection lines : page.texts()) parts.add(AnalystReading.pairs(lines));
        // A table that lays out the whole page has everything in a few cells; its pieces are lines again.
        parts.add(AnalystReading.pairs(new InfoSection("", List.of(), blocks.stream().map(block -> List.of(block.text())).toList())));
        for (InfoSection part : parts) {
            for (List<String> row : part.rows()) {
                if (row.size() < 2) continue;
                String label = row.get(0);
                if (RATE.matcher(label).find()) rate = rate == null ? percent(row.get(1)) : rate;
                else if (COUNT.matcher(label).find()) forecasts = forecasts == null ? whole(row.get(1)) : forecasts;
                else if (focus.isEmpty() && label.matches("(?i)analyst(?:enhaus)?:?") && !InformerHtml.placeholder(row.get(1))) focus = AnalystHouses.name(row.get(1));
            }
        }
        List<OtherCall> others = others();
        if (rate == null && forecasts == null && others.isEmpty()) return HouseRecord.UNKNOWN;
        return new HouseRecord(rating.house().isEmpty() ? focus : rating.house(), forecasts, rate, others, now);
    }

    static BigDecimal percent(String text) {
        return InformerHtml.figure(text).filter(figure -> figure.unit().startsWith("%") && figure.value().signum() >= 0 && figure.value().compareTo(BigDecimal.valueOf(100)) <= 0)
                .map(InformerHtml.Figure::value).orElse(null);
    }

    static Integer whole(String text) {
        return InformerHtml.figure(text).filter(figure -> figure.unit().isEmpty() && figure.value().signum() >= 0 && figure.value().stripTrailingZeros().scale() <= 0
                && figure.value().compareTo(BigDecimal.valueOf(1_000_000)) < 0).map(figure -> figure.value().intValueExact()).orElse(null);
    }

    /** The house's calls on other shares: a day and a headline each, below the words that announce them. */
    private List<OtherCall> others() {
        List<OtherCall> calls = new ArrayList<>();
        boolean open = false;
        LocalDate day = null;
        for (Element element : page.document().body().getAllElements()) {
            String own = clean(element.ownText());
            if (!open) {
                open = OTHERS.matcher(own).find();
                continue;
            }
            if (element.tagName().matches("h[1-6]") || NEXT.matcher(own).find() || calls.size() == CALLS) break;
            LocalDate named = AnalystLists.day(own);
            if (named != null) day = named;
            if (!element.tagName().equals("a")) continue;
            String title = InformerHtml.text(element);
            // The buttons below the list are links as well.
            if (title.length() < 10 || COMPARISON.matcher(title).find() || title.matches("(?i)mehr\\b.*")) continue;
            String address = element.absUrl("href");
            calls.add(AnalystWords.other(day, title, code(address), InformerHtml.shareable(address)));
        }
        return calls;
    }

    private static String code(String address) {
        String isin = InformerHtml.parameter(address, "ISIN");
        if (ISIN.matcher(isin).matches()) return isin;
        String wkn = InformerHtml.parameter(address, "WKN");
        return wkn.matches("[A-Z0-9]{6}") ? wkn : "";
    }

    // ── Ways on ────────────────────────────────────────────────

    private void ways() {
        for (Element element : page.document().select("a, button, input[type=submit], input[type=button]")) {
            String words = element.tagName().equals("input") ? element.attr("value") : InformerHtml.text(element);
            String named = words + " " + element.attr("title") + " " + element.attr("aria-label");
            String address = element.absUrl("href");
            if (comparison.isEmpty() && COMPARISON.matcher(named).find()) {
                comparison = InformerAnalysis.message(address, page.url()) ? address : form(element);
                if (comparison.isEmpty()) button = element.tagName() + "[" + String.join(" ", element.attributes().asList().stream().map(org.jsoup.nodes.Attribute::getKey).toList()) + "]";
            } else if (help.size() < 2 && element.closest("header, footer, nav") == null && InformerAnalysis.message(address, page.url()) && !help.contains(address)
                    && (HELP.matcher(words).find() || HELP.matcher(named).find() || HELP.matcher(String.join(" ", element.classNames()).replace('-', ' ')).find()
                    || InformerHtml.place(address).toLowerCase(Locale.ROOT).matches(".*(?:hilfe|help).*"))) {
                help.add(address);
            }
        }
    }

    /** Where a button leads that sends a form: its address with the hidden fields. */
    private String form(Element element) {
        Element form = element.closest("form[action]");
        if (form == null || form.attr("method").equalsIgnoreCase("post")) return "";
        List<String> fields = new ArrayList<>();
        for (Element field : form.select("input[type=hidden][name]")) {
            fields.add(java.net.URLEncoder.encode(field.attr("name"), java.nio.charset.StandardCharsets.UTF_8) + "="
                    + java.net.URLEncoder.encode(field.attr("value"), java.nio.charset.StandardCharsets.UTF_8));
        }
        String action = form.absUrl("action");
        String address = action + (fields.isEmpty() ? "" : (action.contains("?") ? "&" : "?") + String.join("&", fields));
        return InformerAnalysis.message(address, page.url()) ? address : "";
    }

    // ── Result ─────────────────────────────────────────────────

    InformerPage page() {
        return page;
    }

    /** The page is the login, or tells that it is for customers only. */
    boolean closed() {
        return page.login() || !told && house == HouseRecord.UNKNOWN && page.customersOnly();
    }

    /** True when the page shows this very call. */
    boolean told() {
        return told;
    }

    /** True when it says something: the reason, or how often the very house of the call was right. */
    boolean useful() {
        return told && !text.isEmpty() || house.counted() && (told || focus.equals(rating.house()));
    }

    AnalystReport report(Instant now) {
        return new AnalystReport(rating.note(), text, disclosure, source, date == null ? rating.date() : date, time == null ? rating.time() : time, house, now);
    }

    HouseRecord house() {
        return house;
    }

    /** The address of the comparison of all houses, for following; empty when the page does not lead there. */
    String comparison() {
        return comparison;
    }

    /** Pages that may explain what is counted, for following. */
    List<String> help() {
        return List.copyOf(help);
    }

    /** What the page says about how forecasts are counted as come true; empty when it says nothing. */
    String explanation() {
        return explanation;
    }

    /** What was found on the page, for the log: never the text itself. */
    String describe() {
        StringBuilder line = new StringBuilder(page.place()).append(": ");
        line.append(told ? "Schlagzeile gefunden" : "Schlagzeile nicht gefunden").append(date == null ? ", ohne Zeitpunkt" : ", mit Zeitpunkt")
                .append(text.isEmpty() ? ", kein Text" : ", Text " + text.length() + " Zeichen").append(source.isEmpty() ? ", ohne Quelle" : ", mit Quelle");
        line.append(". Haus: ").append(house.forecasts() == null ? "Anzahl der Prognosen fehlt" : house.forecasts() + " Prognosen")
                .append(house.hitRate() == null ? ", Trefferquote fehlt" : ", " + house.hitRate().toPlainString().replace('.', ',') + " % eingetroffen")
                .append(", ").append(house.others().size()).append(" weitere Analysen")
                .append(!focus.isEmpty() && !focus.equals(rating.house()) ? ", die Seite nennt das Haus anders als die Liste" : "");
        line.append(". Vergleich der Häuser: ").append(!comparison.isEmpty() ? InformerHtml.place(comparison) + " (" + InformerHtml.asked(comparison) + ")"
                : button.isEmpty() ? "kein Verweis" : "Knopf ohne Adresse " + button);
        line.append(". Hilfe: ").append(help.isEmpty() ? "kein Verweis" : String.join(", ", help.stream().map(InformerHtml::place).toList()));
        return line.append(". Erklärung der Quote: ").append(explanation.isEmpty() ? "nicht gefunden." : "gefunden.").toString();
    }
}
