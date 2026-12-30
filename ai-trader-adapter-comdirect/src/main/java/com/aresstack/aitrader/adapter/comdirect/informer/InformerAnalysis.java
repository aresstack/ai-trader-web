package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.InfoSection;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Walks through the analysis pages comdirect shows its customers only. Nobody could look at them
 * without a login, so the walk takes nothing for granted: it starts at the share's own page,
 * follows the links about analysis that the page itself offers, tries the address known from
 * elsewhere as well, and keeps what it does not recognise word for word.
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
    private AnalystConsensus consensus;
    private String name = "";
    private String url;
    private int read;
    private int refused;

    InformerAnalysis(BrowserBridge browser, String isin) {
        this.browser = browser;
        this.isin = isin;
        url = InformerSecurityInfo.BASE + KNOWN + "?ISIN=" + isin;
    }

    InformerAnalysis walk() {
        InformerPage start = open(InformerSecurityInfo.BASE + "/inf/aktien/" + isin);
        if (!start.login()) {
            var document = org.jsoup.Jsoup.parse(browser.content(), browser.currentUrl());
            for (var option : document.select("select[name=ID_NOTATION] option[value]")) notations.add(option.attr("value").strip());
            String notation = InformerSecurityInfo.overview(document).notationId();
            if (!notation.isEmpty()) notations.add(notation);
            name = title(start.heading());
            collect(start);
            report.add("Übersicht " + start.place() + ": " + (open.isEmpty() ? "keine Verweise auf Analyseseiten"
                    : open.size() + " Verweise auf Analyseseiten: " + links(open)));
            // The address known from elsewhere is the last resort when the page itself offers no way there.
            if (open.stream().noneMatch(link -> rank(link) == 0)) {
                open.add(new InformerPage.Link("Analystenbewertungen", InformerSecurityInfo.BASE + KNOWN + "?"
                        + (notation.isEmpty() ? "ISIN=" + isin : "ID_NOTATION=" + notation)));
            }
        } else {
            report.add("Übersicht " + start.place() + ": Anmeldeseite");
            open.add(new InformerPage.Link("Analystenbewertungen", url));
        }
        while (!open.isEmpty() && read + refused < PAGES) {
            open.sort(Comparator.comparingInt(InformerAnalysis::rank));
            InformerPage.Link next = open.remove(0);
            visit(next);
        }
        if (!open.isEmpty()) report.add("Nicht mehr gelesen: " + links(open));
        return this;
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
        for (InfoSection table : tables) add(AnalystReading.ratings(table));
        AnalystConsensus found = AnalystReading.consensus(tables, texts);
        if (found != null) {
            if (consensus == null) consensus = found;
            outcome.add("Urteil des Anbieters");
        }
        if (ratings.size() > before) outcome.add((ratings.size() - before) + " einzelne Bewertungen");
        boolean recognised = !outcome.isEmpty();
        if (!recognised && page.customersOnly()) {
            refused++;
            report.add(page.place() + ": nur der Hinweis, dass dieser Teil Kunden vorbehalten ist");
            return;
        }
        read++;
        if (recognised || rank(link) == 0) url = page.url();
        if (name.isEmpty()) name = title(page.heading());
        String from = rank(link) == 0 || link.text().isBlank() ? "" : link.text() + " · ";
        for (InfoSection table : tables) sections.add(new InfoSection(from + table.title(), table.columns(), table.rows()));
        for (InfoSection text : about(texts)) sections.add(new InfoSection(from + text.title(), text.columns(), text.rows()));
        collect(page);
        report.add(describe(page, recognised ? "erkannt " + String.join(" und ", outcome) : "keine Bewertung erkannt"));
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
        return heading.replaceAll("\\s+Aktie$", "");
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

    List<InfoSection> sections() {
        return List.copyOf(sections);
    }

    String name() {
        return name;
    }

    /** The page the ratings came from. */
    String url() {
        return url;
    }

    /** True when at least one page behind the login could be read. */
    boolean accepted() {
        return read > 0;
    }
}
