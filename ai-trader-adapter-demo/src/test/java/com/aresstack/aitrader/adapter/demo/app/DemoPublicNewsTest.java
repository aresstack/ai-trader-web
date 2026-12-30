package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.news.PublicNews.Headline;
import com.aresstack.aitrader.application.news.PublicNews.Kind;
import com.aresstack.aitrader.application.news.PublicNews.Listing;
import com.aresstack.aitrader.application.news.PublicNews.Page;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DemoPublicNewsTest {
    private static final Instant NOW = Instant.parse("2026-12-30T12:00:00Z");
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final DemoPublicNews news = new DemoPublicNews(clock);

    @Test void aCompanyHasMorePagesThanTheFeedAndEveryTitleSaysThatItIsInvented() {
        for (DemoCompanies.Company company : DemoCompanies.all()) {
            List<Headline> rows = new ArrayList<>();
            int number = 0;
            for (Page page = news.about(company.isin(), Kind.SHARE, number); ; page = news.about(company.isin(), Kind.SHARE, ++number)) {
                rows.addAll(page.headlines());
                if (!page.further()) break;
            }
            assertTrue(number >= 3, company.isin() + ": " + number);
            assertEquals(rows.size(), rows.stream().map(Headline::id).distinct().count(), "nothing twice");
            assertTrue(rows.getLast().time().isBefore(NOW.minus(Duration.ofDays(60))));
            assertTrue(rows.stream().allMatch(row -> row.title().startsWith("Simulierte Meldung: ")), "nobody takes them for real");
            assertTrue(rows.stream().noneMatch(row -> row.time().isAfter(NOW)));
            assertTrue(rows.stream().filter(row -> row.title().contains(company.instrument().name())).count() >= 5);
        }
        assertTrue(news.about("XX0000000000", Kind.SHARE, 0).headlines().isEmpty());
    }

    @Test void everyCategoryHasHeadlinesAndIsNotReadAgainAtOnce() {
        List<Listing> lists = new ArrayList<>();
        for (Optional<Listing> list = news.next(false); list.isPresent(); list = news.next(false)) lists.add(list.get());
        assertEquals(List.of("Top News", "Adhoc", "Marktberichte", "DAX und MDAX", "USA", "Geldpolitik/Zinsen", "Politik", "Rohstoffe", "Konjunktur"),
                lists.stream().map(Listing::category).toList());
        lists.forEach(list -> assertFalse(list.headlines().isEmpty(), list.category()));
        assertTrue(lists.get(1).headlines().stream().allMatch(row -> row.title().contains("Adhoc")), lists.get(1).headlines().stream().map(Headline::title).collect(Collectors.joining("\n")));
    }
}
