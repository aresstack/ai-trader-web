package com.aresstack.aitrader.adapter.comdirect.etf;

import com.aresstack.aitrader.adapter.comdirect.informer.BrowserBridge;
import com.aresstack.aitrader.application.research.etf.EtfMasterDataPort;
import com.aresstack.aitrader.domain.research.etf.EtfMasterFacts;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Master data of a share class from comdirect's public fund page, found by its ISIN. One
 * browser reads the whole batch. The page addresses are tried in order until one is the page of
 * the asked share class and states master data; which labels a page really carries is confirmed only by a reading on the user's machine.
 */
public final class ComdirectEtfPages implements EtfMasterDataPort {
    public static final String SOURCE = "comdirect-Stammdaten";
    static final String BASE = "https://www.comdirect.de";
    /** Addresses of a share class's page, most specific first; {@code %s} is the ISIN. */
    static final List<String> DEFAULT_ADDRESSES = List.of(BASE + "/inf/etfs/%s", BASE + "/inf/fonds/%s");

    private final Supplier<BrowserBridge> browsers;
    private final List<String> addresses;
    private final Clock clock;

    public ComdirectEtfPages(Supplier<BrowserBridge> browsers, Clock clock) {
        this(browsers, DEFAULT_ADDRESSES, clock);
    }

    /** @param addresses page addresses with {@code %s} for the ISIN, tried in order */
    public ComdirectEtfPages(Supplier<BrowserBridge> browsers, List<String> addresses, Clock clock) {
        this.browsers = browsers;
        this.addresses = addresses == null || addresses.isEmpty() ? DEFAULT_ADDRESSES : List.copyOf(addresses);
        this.clock = clock;
    }

    @Override public String name() {
        return SOURCE;
    }

    @Override public Batch read(List<String> isins) {
        Map<String, EtfMasterFacts> facts = new LinkedHashMap<>();
        Map<String, String> failures = new LinkedHashMap<>();
        try (BrowserBridge browser = browsers.get()) {
            for (String isin : isins) {
                try {
                    Optional<EtfMasterFacts> read = read(browser, isin);
                    if (read.isPresent()) facts.put(isin, read.get());
                    else failures.put(isin, "Die Seite nennt keine erkennbaren Stammdaten.");
                } catch (RuntimeException failure) {
                    failures.put(isin, failure.getMessage() == null || failure.getMessage().isBlank() ? failure.getClass().getSimpleName() : failure.getMessage().strip());
                }
            }
        }
        return new Batch(facts, failures);
    }

    private Optional<EtfMasterFacts> read(BrowserBridge browser, String isin) {
        RuntimeException last = null;
        for (String address : addresses) {
            String url = String.format(address, URLEncoder.encode(isin, StandardCharsets.UTF_8));
            try {
                browser.navigate(url);
                String landed = browser.currentUrl();
                Document document = Jsoup.parse(browser.content(), landed);
                // Only a page that names the asked share class is its page; a list or another fund's page is not read.
                if (!about(document, isin)) continue;
                EtfMasterFacts facts = parse(document, isin, landed, clock.instant());
                if (facts.informative()) return Optional.of(facts);
            } catch (RuntimeException failure) {
                last = failure;
            }
        }
        if (last != null) throw last;
        return Optional.empty();
    }

    /** Whether the page shows the asked ISIN and no other one in its heading area: the page of exactly this share class. */
    static boolean about(Document document, String isin) {
        if (!document.text().toUpperCase(java.util.Locale.ROOT).contains(isin.toUpperCase(java.util.Locale.ROOT))) return false;
        java.util.Set<String> linked = new java.util.HashSet<>();
        for (org.jsoup.nodes.Element link : document.select("tr a[href*=/inf/etfs/], tr a[href*=/inf/fonds/]")) linked.add(link.attr("href").replaceAll("[?#].*$", ""));
        // Several fund links in table rows make it a list of funds, e.g. a search result.
        return linked.size() < 2;
    }

    /** What the page states; values whose label is not found stay unknown. */
    static EtfMasterFacts parse(Document document, String isin, String url, Instant at) {
        Map<String, String> pairs = EtfPageText.pairs(document);
        Map<String, String> stated = new LinkedHashMap<>();
        String charges = keep(stated, "Laufende Kosten", EtfPageText.value(pairs, EtfPageText.CHARGES));
        String volume = keep(stated, "Fondsvolumen", EtfPageText.value(pairs, EtfPageText.VOLUME));
        String distribution = keep(stated, "Ertragsverwendung", EtfPageText.value(pairs, EtfPageText.DISTRIBUTION));
        String replication = keep(stated, "Replikation", EtfPageText.value(pairs, EtfPageText.REPLICATION));
        String benchmark = keep(stated, "Benchmark", EtfPageText.value(pairs, EtfPageText.BENCHMARK));
        String provider = keep(stated, "Fondsgesellschaft", EtfPageText.value(pairs, EtfPageText.PROVIDER));
        String currency = keep(stated, "Fondswährung", EtfPageText.value(pairs, EtfPageText.FUND_CURRENCY));
        String domicile = keep(stated, "Fondsdomizil", EtfPageText.value(pairs, EtfPageText.DOMICILE));
        String ucits = keep(stated, "UCITS", EtfPageText.value(pairs, EtfPageText.UCITS));
        return new EtfMasterFacts(isin, EtfPageText.heading(document), provider, benchmark, EtfPageText.ucits(ucits),
                EtfPageText.distribution(distribution), EtfPageText.replication(replication), EtfPageText.percent(charges),
                EtfPageText.amount(volume), EtfPageText.currency(currency), domicile, SOURCE, url, at, stated);
    }

    private static String keep(Map<String, String> stated, String label, Optional<String> value) {
        value.ifPresent(text -> stated.put(label, text));
        return value.orElse("");
    }
}
