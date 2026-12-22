package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsKind;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Invented international headlines for the demo mode, so the merged news list has an additional
 * source without any outside request. The links point to the reserved {@code .invalid} domain
 * and lead nowhere.
 */
public final class DemoWorldNews implements ExternalNewsPort {
    private static final String[] MARKET = {
            "Simulated headline: demo markets open little changed",
            "Simulated headline: invented survey sees steady demand",
            "Simulated headline: demo sector index holds its range"};
    private static final String[] COMPANY = {
            "Simulated headline: %s presents invented quarterly figures",
            "Simulated headline: %s names a fictitious new plant"};

    @Override public String provider() {
        return "demo";
    }

    @Override public String label() {
        return "Demo-Daten (frei erfunden)";
    }

    @Override public String accessNote() {
        return "Erfundene Meldungen der Demo-Daten; es wird keine Seite gelesen.";
    }

    @Override public List<ExternalNewsItem> marketNews(Instant now) {
        List<ExternalNewsItem> items = new ArrayList<>();
        for (int i = 0; i < MARKET.length; i++) items.add(item("market-" + i, MARKET[i], now, i));
        return items;
    }

    @Override public List<ExternalNewsItem> companyNews(String symbol, Instant now) {
        String wanted = symbol == null ? "" : symbol.strip().toUpperCase(Locale.ROOT);
        return DemoCompanies.all().stream().filter(company -> company.instrument().symbol().equals(wanted)).findFirst()
                .map(company -> {
                    List<ExternalNewsItem> items = new ArrayList<>();
                    for (int i = 0; i < COMPANY.length; i++) {
                        items.add(item(wanted.toLowerCase(Locale.ROOT) + "-" + i, COMPANY[i].formatted(company.instrument().name()), now, i));
                    }
                    return items;
                }).orElseGet(List::of);
    }

    private static ExternalNewsItem item(String key, String title, Instant now, int index) {
        Instant published = now.minus(Duration.ofHours(2L + 5L * index));
        return new ExternalNewsItem("demo", NewsKind.NEWS, title, "Demo Wire", "en", "https://demo.invalid/news/" + key,
                published, null, now, List.of());
    }
}
