package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsKind;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Invented international headlines for the demo mode, so the merged news list has an additional
 * source without any outside request; those about politics and the economy come from
 * {@link DemoWorld}. The links point to the reserved {@code .invalid} domain and lead nowhere.
 */
public final class DemoWorldNews implements ExternalNewsPort {
    private static final String[] MARKET = {
            "Simulated headline: demo markets open little changed",
            "Simulated headline: invented survey sees steady demand",
            "Simulated headline: demo sector index holds its range"};
    private static final String[] COMPANY = {
            "Simulated headline: %s presents invented quarterly figures",
            "Simulated headline: %s names a fictitious new plant"};

    private final Clock clock;

    /** With the time the news are asked for. */
    public DemoWorldNews() {
        this(null);
    }

    /** @param clock the demo's clock, which may stand still; the headlines are dated by it */
    public DemoWorldNews(Clock clock) {
        this.clock = clock;
    }

    @Override public String provider() {
        return "demo";
    }

    @Override public String label() {
        return "Demo-Daten (frei erfunden)";
    }

    @Override public String accessNote() {
        return "Erfundene Meldungen der Demo-Daten; es wird keine Seite gelesen.";
    }

    @Override public List<ExternalNewsItem> marketNews(Instant asked) {
        Instant now = now(asked);
        List<ExternalNewsItem> items = new ArrayList<>();
        for (int i = 0; i < MARKET.length; i++) items.add(item("market-" + i, MARKET[i], now, i));
        items.addAll(DemoWorld.headlines(now));
        return items;
    }

    @Override public List<ExternalNewsItem> companyNews(String symbol, Instant asked) {
        Instant now = now(asked);
        String wanted = symbol == null ? "" : symbol.strip().toUpperCase(Locale.ROOT);
        return DemoCompanies.bySymbol(wanted)
                .map(company -> {
                    List<ExternalNewsItem> items = new ArrayList<>();
                    for (int i = 0; i < COMPANY.length; i++) {
                        items.add(item(wanted.toLowerCase(Locale.ROOT) + "-" + i, COMPANY[i].formatted(company.instrument().name()), now, i));
                    }
                    return items;
                }).orElseGet(List::of);
    }

    private Instant now(Instant asked) {
        return clock == null ? asked : clock.instant();
    }

    private static ExternalNewsItem item(String key, String title, Instant now, int index) {
        Instant published = now.minus(Duration.ofHours(2L + 5L * index));
        return new ExternalNewsItem("demo", NewsKind.NEWS, title, "Demo Wire", "en", "https://demo.invalid/news/" + key,
                published, null, now, List.of());
    }
}
