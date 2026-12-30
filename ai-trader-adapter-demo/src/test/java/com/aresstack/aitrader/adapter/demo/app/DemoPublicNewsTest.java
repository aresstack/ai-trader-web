package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.news.PublicNews.Headline;
import com.aresstack.aitrader.application.news.PublicNews.Kind;
import com.aresstack.aitrader.application.news.PublicNews.Listing;
import com.aresstack.aitrader.application.news.PublicNews.Page;
import com.aresstack.aitrader.application.news.story.NewsReport;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DemoPublicNewsTest {
    private static final Instant NOW = Instant.parse("2026-12-30T12:00:00Z");
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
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

    @Test void theMonthsBeforeTheFeedAreKeptAsTheProgramWouldHaveReadThem() {
        DemoNewsArchive archive = new DemoNewsArchive(clock, BERLIN);
        LocalDate today = LocalDate.of(2026, 12, 30);
        for (int back = 0; back < 14; back++) assertEquals(List.of(), archive.read(today.minusDays(back)), "the feed has those days");
        List<NewsReport> kept = IntStream.range(14, 90).mapToObj(today::minusDays).flatMap(day -> archive.read(day).stream()
                .peek(report -> assertEquals(day, report.time().atZone(BERLIN).toLocalDate()))).toList();
        assertTrue(kept.size() > 100, "enough to look for something: " + kept.size());
        assertEquals(kept.size(), kept.stream().map(NewsReport::id).distinct().count());
        assertTrue(kept.stream().allMatch(report -> report.title().startsWith("Simulierte Meldung: ") || report.title().startsWith("Demo: ")), "nobody takes them for real");
        assertTrue(kept.stream().anyMatch(report -> report.categories().containsAll(List.of("Marktberichte", "DAX und MDAX"))));

        // A page of the site read later shows the same report, not a second one.
        String isin = DemoCompanies.all().getFirst().isin();
        Set<String> ids = kept.stream().map(NewsReport::id).collect(Collectors.toSet());
        List<Headline> older = IntStream.range(0, 4).mapToObj(page -> news.about(isin, Kind.SHARE, page)).flatMap(page -> page.headlines().stream())
                .filter(row -> row.time().isBefore(today.minusDays(13).atStartOfDay(BERLIN).toInstant())).toList();
        assertFalse(older.isEmpty());
        for (Headline row : older) assertTrue(ids.contains(NewsReport.of(row, isin, "", NOW).id()), row.title());
    }
}
