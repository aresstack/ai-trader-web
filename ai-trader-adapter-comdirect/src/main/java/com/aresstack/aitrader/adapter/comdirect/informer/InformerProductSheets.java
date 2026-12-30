package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.application.sources.RequestReport;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the Informer's public detail page of a warrant or certificate as a {@link ProductSheet}:
 * every label/value row of every table on the page, verbatim and in page order. The page shows the
 * underlying by name only; its ISIN stands in the link to its own page and is added as a row
 * {@value #UNDERLYING_ISIN}. Nothing is interpreted here; which row is the strike, the cap or the
 * ratio decides the derivative package. No login is involved.
 *
 * <p>The page is addressed like the finder's own result links, by ISIN below the warrant or the
 * certificate path; with only a WKN the Informer's search is asked. A page counts only when it
 * shows the WKN or ISIN that was asked for, so a redirect to a search or error page never
 * becomes master data.
 */
public final class InformerProductSheets {
    public static final String SOURCE = "comdirect Informer";
    static final String UNDERLYING_ISIN = "ISIN Basiswert";
    static final String BASE = "https://www.comdirect.de";
    private static final Pattern ISIN = Pattern.compile("(?<![A-Z0-9])[A-Z]{2}[A-Z0-9]{9}[0-9](?![A-Z0-9])");

    private final Supplier<BrowserBridge> browsers;
    private final Clock clock;
    private final RequestReport report;

    /** @param report hears of every sheet that was read and why a page could not be opened */
    public InformerProductSheets(Supplier<BrowserBridge> browsers, Clock clock, RequestReport report) {
        this.browsers = browsers;
        this.clock = clock;
        this.report = report;
    }

    /** The product's page; empty when none could be read. Slow: drives a browser. */
    public Optional<ProductSheet> read(InstrumentRef product) {
        List<String> urls = urls(product);
        if (urls.isEmpty()) return Optional.empty();
        long start = System.nanoTime();
        try (BrowserBridge browser = browsers.get()) {
            for (String url : urls) {
                browser.navigate(url);
                String landed = browser.currentUrl();
                if (InformerHtml.loginRedirect(landed)) continue;
                Optional<ProductSheet> sheet = sheet(product, Jsoup.parse(browser.content(), landed), landed, clock);
                if (sheet.isEmpty()) continue;
                report.answered(sheet.get().fields().size(), Duration.ofNanos(System.nanoTime() - start));
                return sheet;
            }
        } catch (RuntimeException failure) {
            // No sheet is the honest answer when the page cannot be read.
            report.failed(failure.getMessage(), Duration.ofNanos(System.nanoTime() - start));
        }
        return Optional.empty();
    }

    static List<String> urls(InstrumentRef product) {
        List<String> urls = new ArrayList<>();
        if (!product.isin().isEmpty()) {
            urls.add(BASE + "/inf/optionsscheine/" + product.isin());
            urls.add(BASE + "/inf/zertifikate/" + product.isin());
        }
        String key = !product.wkn().isEmpty() ? product.wkn() : product.isin();
        if (!key.isEmpty()) urls.add(BASE + "/inf/search/all.html?SEARCH_VALUE=" + URLEncoder.encode(key, StandardCharsets.UTF_8));
        return urls;
    }

    /** The label/value rows of a detail page; empty unless the page is about the product asked for. */
    static Optional<ProductSheet> sheet(InstrumentRef product, Document document, String url, Clock clock) {
        Map<String, String> fields = new LinkedHashMap<>();
        Element heading = document.selectFirst("h1");
        if (heading != null && !InformerHtml.text(heading).isEmpty()) fields.put("Name", InformerHtml.text(heading));
        for (Element table : document.select("table")) {
            for (Map.Entry<String, String> pair : InformerHtml.pairs(table).entrySet()) {
                if (!InformerHtml.placeholder(pair.getValue())) fields.putIfAbsent(pair.getKey(), pair.getValue());
            }
        }
        // Definition lists carry master data on some layouts.
        for (Element term : document.select("dl > dt")) {
            Element value = term.nextElementSibling();
            if (value == null || !value.tagName().equals("dd")) continue;
            String label = InformerHtml.text(term).replaceAll(":$", "");
            if (!label.isEmpty() && !InformerHtml.placeholder(InformerHtml.text(value))) fields.putIfAbsent(label, InformerHtml.text(value));
        }
        if (fields.size() < 3 || !mentions(document, product)) return Optional.empty();
        underlying(document).ifPresent(isin -> fields.putIfAbsent(UNDERLYING_ISIN, isin));
        return Optional.of(new ProductSheet(product, fields, SOURCE, url, clock.instant()));
    }

    private static Optional<String> underlying(Document document) {
        for (Element label : document.select("th, td, dt")) {
            Element value = label.nextElementSibling();
            if (value == null || !InformerHtml.text(label).replaceAll(":$", "").equalsIgnoreCase("Basiswert")) continue;
            for (Element link : value.select("a[href]")) {
                Matcher isin = ISIN.matcher(link.attr("href"));
                while (isin.find()) if (Isin.valid(isin.group())) return Optional.of(isin.group());
            }
        }
        return Optional.empty();
    }

    private static boolean mentions(Document document, InstrumentRef product) {
        String text = document.text().toUpperCase(java.util.Locale.ROOT);
        if (!product.isin().isEmpty() && text.contains(product.isin())) return true;
        return !product.wkn().isEmpty() && text.matches("(?s).*\\b" + Pattern.quote(product.wkn()) + "\\b.*");
    }
}
