package com.aresstack.aitrader.adapter.comdirect.etf;

import com.aresstack.aitrader.adapter.comdirect.informer.BrowserBridge;
import com.aresstack.aitrader.application.research.etf.EtfRawRow;
import com.aresstack.aitrader.application.research.etf.EtfSearchPort;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * comdirect's public search asked for ETFs by a text. The result page is read by what it
 * links: every row that links a fund page and carries an ISIN is a hit, and its labelled cells
 * are taken as stated. A page without such rows is reported as "layout not recognised" instead
 * of as "no hits", unless the page itself says there are none.
 */
public final class ComdirectEtfSearch implements EtfSearchPort {
    public static final String SOURCE = "comdirect-ETF-Suche";
    static final String BASE = "https://www.comdirect.de";
    /** Search addresses tried in order; {@code %s} is the encoded text. */
    static final List<String> DEFAULT_ADDRESSES = List.of(BASE + "/inf/search/all.html?SEARCH_VALUE=%s&SEARCH_CATEGORY=ETF",
            BASE + "/inf/etfs/finder.html?NAME=%s");
    private static final Pattern ISIN = Pattern.compile("\\b([A-Z]{2}[A-Z0-9]{9}[0-9])\\b");
    private static final Pattern WKN = Pattern.compile("\\b([A-Z0-9]{6})\\b");
    /** A count of exactly zero; "10 Treffer" is not it. */
    private static final Pattern ZERO_HITS = Pattern.compile("(?<![\\d.,])0\\s+Treffer");
    private static final String FUND_LINK = "a[href*=/inf/etfs/], a[href*=/inf/fonds/]";

    private final Supplier<BrowserBridge> browsers;
    private final List<String> addresses;

    public ComdirectEtfSearch(Supplier<BrowserBridge> browsers) {
        this(browsers, DEFAULT_ADDRESSES);
    }

    /** @param addresses search addresses with {@code %s} for the text, tried in order */
    public ComdirectEtfSearch(Supplier<BrowserBridge> browsers, List<String> addresses) {
        this.browsers = browsers;
        this.addresses = addresses == null || addresses.isEmpty() ? DEFAULT_ADDRESSES : List.copyOf(addresses);
    }

    @Override public String name() {
        return SOURCE;
    }

    @Override public List<EtfRawRow> find(String text) {
        if (text == null || text.isBlank()) return List.of();
        RuntimeException failed = null;
        boolean none = false;
        try (BrowserBridge browser = browsers.get()) {
            for (String address : addresses) {
                try {
                    browser.navigate(String.format(address, URLEncoder.encode(text.strip(), StandardCharsets.UTF_8)));
                    Document document = Jsoup.parse(browser.content(), browser.currentUrl());
                    List<EtfRawRow> rows = rows(document);
                    if (!rows.isEmpty()) return rows;
                    none |= saysNoHits(document);
                } catch (RuntimeException failure) {
                    // The next address may still answer; the failure counts only when none does.
                    failed = failure;
                }
            }
        }
        if (none) return List.of();
        if (failed != null) throw failed;
        throw new IllegalStateException("Die Trefferliste wurde auf der Seite nicht erkannt.");
    }

    static boolean saysNoHits(Document document) {
        String text = document.text();
        return text.contains("keine Treffer") || text.contains("Keine Treffer") || ZERO_HITS.matcher(text).find();
    }

    /** Every table row that links a fund page and shows an ISIN, in page order and once per ISIN. */
    static List<EtfRawRow> rows(Document document) {
        Map<String, EtfRawRow> rows = new LinkedHashMap<>();
        for (Element row : document.select("tr:has(" + FUND_LINK + ")")) {
            Element link = row.selectFirst(FUND_LINK);
            Map<String, String> cells = new LinkedHashMap<>();
            for (Element cell : row.select("td[data-label]")) {
                String label = EtfPageText.clean(cell.attr("data-label"));
                String value = EtfPageText.clean(cell.text());
                if (!label.isEmpty() && !value.isEmpty()) cells.putIfAbsent(label, value);
            }
            String isin = identifier(cells.getOrDefault("ISIN", ""), ISIN);
            if (isin.isEmpty()) isin = identifier(link.attr("href").replaceAll("[?#].*$", ""), ISIN);
            if (isin.isEmpty()) isin = identifier(row.text(), ISIN);
            if (isin.isEmpty() || rows.containsKey(isin)) continue;
            String name = EtfPageText.clean(link.hasAttr("title") && !link.attr("title").isBlank() ? link.attr("title") : link.text());
            if (name.isEmpty()) name = cells.getOrDefault("Name", "");
            Map<String, String> pairs = new LinkedHashMap<>();
            cells.forEach((label, value) -> pairs.put(label.toLowerCase(java.util.Locale.GERMAN), value));
            rows.put(isin, new EtfRawRow(isin, identifier(cells.getOrDefault("WKN", ""), WKN), "", name,
                    EtfPageText.value(pairs, EtfPageText.BENCHMARK).orElse(""),
                    EtfPageText.percent(EtfPageText.value(pairs, EtfPageText.CHARGES).orElse(null)),
                    EtfPageText.amount(EtfPageText.value(pairs, EtfPageText.VOLUME).orElse(null)), null, cells));
        }
        return new ArrayList<>(rows.values());
    }

    private static String identifier(String text, Pattern pattern) {
        Matcher matcher = pattern.matcher(text == null ? "" : text.toUpperCase(java.util.Locale.ROOT));
        return matcher.find() ? matcher.group(1) : "";
    }
}
