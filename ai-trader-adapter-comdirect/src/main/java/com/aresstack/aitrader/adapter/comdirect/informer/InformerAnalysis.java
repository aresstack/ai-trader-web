package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.application.company.AnalystLists;
import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.InfoSection;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Reads the analysts' ratings comdirect shows its customers only. One page tells everything: the
 * provider's count and a list of headlines, one per call. When that page has moved or changed, the
 * walk starts at the share's own page, follows the links about analysis it offers, and keeps what
 * it does not recognise word for word.
 *
 * <p>Of every page it leaves a line of what was there: the place, the headings, the tables with
 * their columns and what was recognised. Such a line is made for the log. It carries no address
 * parameter, nothing about the session and nothing the page says about the customer.
 */
final class InformerAnalysis {
    static final String KNOWN = "/inf/aktien/detail/analyse/analystenbewertung.html";
    private static final String CUSTOMER = "https://kunde.comdirect.de";
    private static final int PAGES = 6;
    private static final Duration FILL = Duration.ofSeconds(6);
    private static final Pattern ABOUT = Pattern.compile("analys|kursziel|empfehlung|einstufung|bewertung|konsens|prognose|erwartung|rating|research|screener"
            + "|kaufen|halten|verkaufen|chance|risik|potenzial|ausblick|schätzung|urteil|votum", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private final BrowserBridge browser;
    private final String isin;
    private final Set<String> notations = new HashSet<>();
    private final Set<String> visited = new HashSet<>();
    private final List<InformerPage.Link> open = new ArrayList<>();
    private final List<String> trail = new ArrayList<>();
    private final List<String> report = new ArrayList<>();
    private final List<AnalystRating> ratings = new ArrayList<>();
    private final List<InfoSection> sections = new ArrayList<>();
    private final Map<String, String> addresses = new HashMap<>();
    private InfoSection list;
    private AnalystConsensus consensus;
    private String name = "";
    private String url;
    private int read;
    private int refused;
    private boolean index;
    private boolean nobody;

    InformerAnalysis(BrowserBridge browser, String isin) {
        this.browser = browser;
        this.isin = isin;
        url = InformerSecurityInfo.BASE + KNOWN + "?ISIN=" + isin;
    }

    InformerAnalysis walk() {
        visit(new InformerPage.Link("Analystenbewertungen", url));
        // Every other page only helps when this one has moved or changed; behind a login they are all closed.
        if (index || nobody || refused > 0 || consensus != null || !ratings.isEmpty()) return this;
        follow();
        return this;
    }

    private void follow() {
        InformerPage start = open(InformerSecurityInfo.BASE + "/inf/aktien/" + isin);
        if (start.login()) {
            report.add("Übersicht " + start.place() + ": Anmeldeseite");
            return;
        }
        var document = org.jsoup.Jsoup.parse(browser.content(), browser.currentUrl());
        for (var option : document.select("select[name=ID_NOTATION] option[value]")) notations.add(option.attr("value").strip());
        String notation = InformerSecurityInfo.overview(document).notationId();
        if (!notation.isEmpty()) notations.add(notation);
        if (name.isEmpty()) name = title(start.heading());
        if (start.index()) {
            index = true;
            return;
        }
        collect(start);
        report.add("Übersicht " + start.place() + ": " + (open.isEmpty() ? "keine Verweise auf Analyseseiten"
                : open.size() + " Verweise auf Analyseseiten: " + links(open)));
        while (!open.isEmpty() && read + refused < PAGES) {
            open.sort(Comparator.comparingInt(InformerAnalysis::rank));
            InformerPage.Link next = open.remove(0);
            visit(next);
        }
        if (!open.isEmpty()) report.add("Nicht mehr gelesen: " + links(open));
    }

    private void visit(InformerPage.Link link) {
        InformerPage page = open(link.url());
        if (rank(link) == 0 && (page.login() || page.tables().isEmpty() && about(page.texts()).isEmpty())) {
            // The public host may not know the session although the customers' host does.
            page = open(CUSTOMER + KNOWN + "?ISIN=" + isin);
        }
        if (page.login()) {
            refused++;
            report.add(InformerHtml.place(link.url()) + ": Anmeldeseite " + page.place());
            return;
        }
        List<InfoSection> tables = page.tables();
        List<InfoSection> texts = page.texts();
        List<String> outcome = new ArrayList<>();
        int before = ratings.size();
        boolean listed = false;
        AnalystConsensus found = AnalystReading.consensus(tables, texts);
        if (found != null) {
            if (consensus == null) consensus = found;
            outcome.add("Urteil des Anbieters");
        }
        for (InfoSection table : tables) {
            List<AnalystRating> read = AnalystReading.ratings(table);
            if (read.isEmpty()) {
                read = headlines(page, table);
                listed |= !read.isEmpty();
            }
            add(read);
        }
        if (ratings.size() > before) outcome.add((ratings.size() - before) + " einzelne Bewertungen");
        boolean recognised = !outcome.isEmpty();
        if (!recognised && page.index()) {
            read++;
            index = true;
            if (name.isEmpty()) name = title(page.heading());
            report.add(page.place() + ": Seite eines Index, für den comdirect keine Analysen führt");
            return;
        }
        if (!recognised && page.customersOnly()) {
            refused++;
            report.add(page.place() + ": nur der Hinweis, dass dieser Teil Kunden vorbehalten ist");
            return;
        }
        read++;
        if (recognised || rank(link) == 0) url = InformerHtml.shareable(page.url());
        // A page that is gone has a heading as well.
        if (name.isEmpty() && (recognised || page.heading().endsWith(" Aktie"))) name = title(page.heading());
        if (!recognised && AnalystReading.nobody(tables)) {
            nobody = true;
            report.add(page.place() + ": alle Zählungen leer, niemand bewertet diese Aktie");
            return;
        }
        String from = rank(link) == 0 || link.text().isBlank() ? "" : link.text() + " · ";
        for (InfoSection table : tables) if (!told(table)) sections.add(new InfoSection(from + table.title(), table.columns(), table.rows()));
        // Next to the list the page only says how to use it.
        if (!listed) for (InfoSection text : about(texts)) sections.add(new InfoSection(from + text.title(), text.columns(), text.rows()));
        collect(page);
        report.add(describe(page, recognised ? "erkannt " + String.join(" und ", outcome) : "keine Bewertung erkannt"));
        if (list != null && !page.signs().isEmpty()) {
            report.add("Trend-Symbole: " + String.join("; ", page.signs()) + (consensus == null ? "" : ". Zählung des Anbieters: " + consensus.buy() + " kaufen, "
                    + consensus.hold() + " halten, " + consensus.sell() + " verkaufen"));
        }
    }

    // ── Headlines ──────────────────────────────────────────────

    /** The ratings of a list of headlines, each with the address of its report. */
    private List<AnalystRating> headlines(InformerPage page, InfoSection table) {
        // One address for every row, in the order of the ratings made of them.
        List<String> found = new ArrayList<>();
        List<AnalystRating> read = AnalystLists.ratings(table, (headline, when) -> {
            found.add(report(page, headline, row -> !when.isBlank() && row.contains(when)));
            return InformerHtml.shareable(found.getLast());
        }, consensus);
        if (read.isEmpty()) return read;
        if (list == null) list = table;
        for (int i = 0; i < read.size(); i++) if (!found.get(i).isEmpty()) addresses.put(InformerReports.call(read.get(i)), found.get(i));
        long targets = read.stream().filter(rating -> rating.targetPrice() != null).count();
        long advices = read.stream().filter(rating -> rating.recommendation() != AnalystRating.Recommendation.OTHER).count();
        long linked = read.stream().filter(rating -> !rating.link().isEmpty()).count();
        long different = read.stream().map(AnalystRating::link).filter(link -> !link.isEmpty()).distinct().count();
        report.add("Liste der Schlagzeilen: " + read.size() + " Zeilen, " + advices + " Urteile, " + targets + " Kursziele, " + linked + " mit Verweis"
                + (different < linked ? " (nur " + different + " verschiedene)" : "")
                + found.stream().filter(address -> !address.isEmpty()).findFirst().map(address -> " auf " + InformerHtml.place(address) + " (" + InformerHtml.asked(address) + ")").orElse(""));
        if (linked < read.size()) {
            report.add("Titel ohne Verweis stehen so auf der Seite: " + read.stream().filter(rating -> rating.link().isEmpty()).limit(1)
                    .map(rating -> built(page, rating.note())).findFirst().orElse(""));
        }
        List<String> open = read.stream().filter(rating -> rating.recommendation() == AnalystRating.Recommendation.OTHER || rating.targetPrice() == null)
                .map(rating -> "„" + mask(rating.note()) + "“").limit(6).toList();
        if (!open.isEmpty()) report.add("Ohne Urteil oder Kursziel im Titel: " + String.join(", ", open));
        return read;
    }

    /**
     * Where a headline of the list leads.
     *
     * @param row tells its row from another one, because the same headline may stand there once more for another day
     */
    static String report(InformerPage page, String headline, Predicate<String> row) {
        List<InformerPage.Link> links = page.links().stream().filter(link -> link.text().endsWith(headline) || link.text().length() > 20 && headline.contains(link.text()))
                .filter(link -> message(link.url(), page.url())).toList();
        return links.stream().filter(link -> row.test(link.row())).findFirst()
                .or(() -> links.stream().map(InformerPage.Link::url).distinct().count() == 1 ? links.stream().findFirst() : Optional.empty())
                .map(InformerPage.Link::url).orElse("");
    }

    /**
     * A page of its own on the broker's site. The report behind a call may share the path of the list and differ only
     * in what the address asks for; a link that opens something within the list leads nowhere.
     */
    static boolean message(String address, String page) {
        return InformerHtml.place(address).matches("(?:[a-z0-9-]+\\.)*comdirect\\.de/inf/.*")
                && !address.replaceAll("#.*$", "").equals(page.replaceAll("#.*$", ""));
    }

    /** The elements around a headline and what they are equipped with, names only: how a page opens its report without a link. */
    private static String built(InformerPage page, String headline) {
        for (var element : page.document().getAllElements()) {
            if (!element.ownText().replace('\u00a0', ' ').replaceAll("\\s+", " ").strip().contains(headline)) continue;
            List<String> parts = new ArrayList<>();
            for (var part = element; part != null && parts.size() < 3 && !part.tagName().equals("tr"); part = part.parent()) {
                parts.add(part.tagName() + "[" + part.attributes().asList().stream().map(org.jsoup.nodes.Attribute::getKey).collect(java.util.stream.Collectors.joining(" ")) + "]");
            }
            return String.join(" in ", parts);
        }
        return "nicht gefunden";
    }

    /** What the snapshot says in fields of its own is not kept a second time. */
    private boolean told(InfoSection table) {
        return table == list || AnalystReading.counts(table);
    }

    /** The texts that speak about analysis; prices, conditions of use and the like stay out. */
    private static List<InfoSection> about(List<InfoSection> texts) {
        return texts.stream().filter(text -> ABOUT.matcher(text.title() + " " + text.rows()).find()).toList();
    }

    /** What a page of the customer area looked like, for the log: its place, its parts and what came of them. */
    static String describe(InformerPage page, String outcome) {
        List<InfoSection> texts = page.texts();
        StringBuilder line = new StringBuilder(page.place()).append(": ").append(outcome);
        line.append(". Tabellen: ").append(page.tables().isEmpty() ? "keine" : page.tables().stream().map(InformerAnalysis::shape)
                .collect(java.util.stream.Collectors.joining("; ")));
        line.append(". Texte: ").append(texts.isEmpty() ? "keine" : texts.stream().map(InformerAnalysis::textShape)
                .collect(java.util.stream.Collectors.joining("; ")) + " (davon zu Analysen " + about(texts).size() + ")");
        if (!page.frames().isEmpty()) line.append(". Eingebettet: ").append(String.join(", ", page.frames()));
        if (page.framed() > 0) line.append(". ").append(page.framed()).append(" Teile um den Inhalt herum ausgelassen (Indizes, Kurs, Werbung)");
        if (page.personal() > 0) line.append(". ").append(page.personal()).append(" Zeilen mit persönlichen Angaben ausgelassen");
        return line.append('.').toString();
    }

    /** Ratings that another page already brought are not counted twice. */
    private void add(List<AnalystRating> found) {
        for (AnalystRating rating : found) {
            boolean known = ratings.stream().anyMatch(kept -> kept.house().equals(rating.house()) && java.util.Objects.equals(kept.date(), rating.date())
                    && kept.rawRecommendation().equals(rating.rawRecommendation()));
            if (!known) ratings.add(rating);
        }
    }

    private InformerPage open(String address) {
        visited.add(key(address));
        browser.navigate(address);
        browser.settle(FILL);
        String landed = browser.currentUrl();
        visited.add(key(landed));
        InformerPage page = InformerPage.of(landed, browser.content(), browser.frames());
        String from = InformerHtml.place(address);
        String to = InformerHtml.place(landed);
        trail.add((from.equals(to) ? from : from + " → " + to) + (page.login() ? " (Anmeldeseite)" : ""));
        return page;
    }

    /** The page's links about analysis of this very share that were not read yet. */
    private void collect(InformerPage page) {
        for (InformerPage.Link link : page.links()) {
            if (rank(link) < 0 || !sameShare(link.url()) || visited.contains(key(link.url()))) continue;
            if (open.stream().anyMatch(known -> key(known.url()).equals(key(link.url())))) continue;
            open.add(link);
        }
    }

    /** How much a link promises analysts: 0 for their ratings, higher for less, -1 for something else. */
    static int rank(InformerPage.Link link) {
        String path = link.place().toLowerCase(Locale.ROOT);
        String words = path + " " + link.text().toLowerCase(Locale.ROOT);
        if (!path.contains("comdirect.de/inf/")) return -1;
        // Read with the company's figures, or no analysis of the share.
        if (words.contains("jahresbilanz") || words.contains("bilanzprognose") || path.contains("/chart") || path.contains("selector")
                || path.endsWith(".pdf") || path.contains("watchlist") || path.contains("order")) return -1;
        if (path.contains("analystenbewertung")) return 0;
        if (words.contains("analyst") || words.contains("kursziel") || words.contains("empfehlung")) return 1;
        if (words.contains("research") || words.contains("rating") || words.contains("screener")) return 2;
        if (words.contains("prognose") || words.contains("schätzung")) return 3;
        return words.contains("analyse") ? 4 : -1;
    }

    /** A page of another share or a general list does not belong to this one. */
    private boolean sameShare(String address) {
        String query = query(address);
        boolean named = false;
        for (String part : query.split("&")) {
            int equals = part.indexOf('=');
            if (equals < 0) continue;
            String key = part.substring(0, equals).toUpperCase(Locale.ROOT);
            String value = part.substring(equals + 1);
            if (key.equals("ISIN")) {
                if (!value.equalsIgnoreCase(isin)) return false;
                named = true;
            } else if (key.equals("ID_NOTATION")) {
                if (!notations.contains(value)) return false;
                named = true;
            }
        }
        return named || address.contains(isin);
    }

    private static String query(String address) {
        int start = address.indexOf('?');
        if (start < 0) return "";
        int end = address.indexOf('#', start);
        String query = end < 0 ? address.substring(start + 1) : address.substring(start + 1, end);
        try {
            return URLDecoder.decode(query, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException malformed) {
            return query;
        }
    }

    /** Pages are told apart by their path: the same page of another venue has the same analysts. */
    private static String key(String address) {
        try {
            String path = URI.create(address.strip()).getPath();
            return path == null ? address : path;
        } catch (IllegalArgumentException malformed) {
            return InformerHtml.place(address);
        }
    }

    private static String title(String heading) {
        return heading.replaceAll("\\s+(?:Aktie|Index)$", "");
    }

    private static String links(List<InformerPage.Link> links) {
        return links.stream().map(link -> key(link.url()) + (link.text().isBlank() ? "" : " „" + mask(link.text()) + "“"))
                .distinct().limit(12).collect(java.util.stream.Collectors.joining(", "));
    }

    /** Title, columns and row labels of a table: enough to read it next time, nothing of its values. */
    private static String shape(InfoSection table) {
        StringBuilder text = new StringBuilder("„").append(mask(table.title())).append("“");
        if (!table.columns().isEmpty()) {
            text.append(" [").append(table.columns().stream().map(InformerAnalysis::mask).collect(java.util.stream.Collectors.joining(" | "))).append(']');
        }
        text.append(' ').append(table.rows().size()).append(" Zeilen");
        List<String> labels = table.rows().stream().filter(row -> row.size() > 1).map(row -> row.get(0))
                .filter(label -> !label.isBlank() && !label.matches(".*\\d.*")).map(InformerAnalysis::mask).distinct().limit(8).toList();
        if (table.rows().size() <= 20 && !labels.isEmpty()) text.append(" (").append(String.join(", ", labels)).append(')');
        return text.toString();
    }

    private static String textShape(InfoSection text) {
        return "„" + mask(text.title()) + "“ " + text.rows().size() + " Zeilen";
    }

    /** Short and without longer numbers, whatever a page puts into a heading. */
    private static String mask(String text) {
        String masked = text.replaceAll("\\d{5,}", "…");
        return masked.length() > 60 ? masked.substring(0, 60) + "…" : masked;
    }

    List<String> report() {
        return List.copyOf(report);
    }

    List<String> trail() {
        return List.copyOf(trail);
    }

    List<AnalystRating> ratings() {
        return List.copyOf(ratings);
    }

    AnalystConsensus consensus() {
        return consensus;
    }

    /** What was not understood, word for word. */
    List<InfoSection> sections() {
        return List.copyOf(sections);
    }

    /** For every call, as {@link InformerReports#call} names it, the address of its report as this very login may open it. */
    Map<String, String> addresses() {
        return Map.copyOf(addresses);
    }

    String name() {
        return name;
    }

    /** The page the ratings came from. */
    String url() {
        return url;
    }

    /** True when what was asked for is an index: there are no analysts for it, and nothing is missing. */
    boolean index() {
        return index;
    }

    /** True when the page counts nobody who rates this share. */
    boolean nobody() {
        return nobody;
    }

    /** True when at least one page behind the login could be read. */
    boolean accepted() {
        return read > 0;
    }
}
