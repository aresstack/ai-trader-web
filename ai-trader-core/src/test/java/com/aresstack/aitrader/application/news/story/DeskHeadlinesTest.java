package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.world.WorldHeadlines;
import com.aresstack.aitrader.domain.NewsHeadline;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The desk's news one by one, as the world situation, the Python lab and the analyses read them. Everything is invented. */
class DeskHeadlinesTest extends NewsDeskBench {
    private static List<String> titles(List<WorldHeadlines.Item> items) {
        return items.stream().map(item -> item.headline().headline()).toList();
    }

    @Test void theWorldReadsWhatTheNewsWindowShows() {
        headline("n1", "Hafenstreik in Musterhausen", Duration.ofHours(2));
        outside.add(item("Port strike hits Sample City", "https://demo.invalid/strike", clock.now.minus(Duration.ofHours(1))));
        NewsDesk desk = desk();
        DeskHeadlines headlines = new DeskHeadlines(() -> desk);
        int broker = brokerRead.get(), wire = wireRead.get();

        WorldHeadlines.Reading read = headlines.read();

        assertEquals(List.of("Port strike hits Sample City", "Hafenstreik in Musterhausen"), titles(read.items()), "newest first");
        WorldHeadlines.Item strike = read.items().getFirst();
        assertEquals("https://demo.invalid/strike", strike.url());
        assertEquals("Drahtdienst", strike.carriedBy());
        assertEquals(desk.board().stories().stream().flatMap(story -> story.reports().stream()).filter(report -> report.title().startsWith("Port")).findFirst().orElseThrow().code(), strike.code(),
                "the name by which an advisor reads the article");
        assertEquals("comdirect", read.items().getLast().carriedBy());
        assertEquals(List.of("comdirect: 1 Meldungen", "Drahtdienst: 1 Meldungen"), read.sources());
        assertTrue(read.state().startsWith("Stand der Nachrichten: heute, 08:00."), read.state());
        assertEquals(clock.now, read.readAt());
        assertEquals(desk.board().reach().atStartOfDay(BERLIN).toInstant(), read.since());
        assertSame(read, headlines.read(), "the same picture as long as nothing changed");
        assertEquals(List.of(broker, wire), List.of(brokerRead.get(), wireRead.get()));
    }

    @Test void aSourceThatRefusesIsNamedAndItsNewsStay() {
        headline("n1", "Hafenstreik in Musterhausen", Duration.ofHours(2));
        outside.add(item("Port strike hits Sample City", "https://demo.invalid/strike", clock.now.minus(Duration.ofHours(1))));
        NewsDesk desk = desk();
        DeskHeadlines headlines = new DeskHeadlines(() -> desk);
        WorldHeadlines.Reading before = headlines.read();
        clock.now = clock.now.plus(Duration.ofMinutes(12));
        outsideRefuses = "zu viele Abfragen (HTTP 429)";
        desk.read();
        await(() -> desk.board().sources().getLast().failed());
        WorldHeadlines.Reading after = headlines.read();
        assertEquals(titles(before.items()), titles(after.items()));
        assertEquals(List.of("comdirect: 1 Meldungen", "Drahtdienst: 1 Meldungen, letzter gültiger Stand (zu viele Abfragen (HTTP 429))"), after.sources());
        assertTrue(after.state().contains("Zuletzt nicht geantwortet: Drahtdienst (zu viele Abfragen (HTTP 429), zuletzt gelesen heute, 08:00)."), after.state());
    }

    @Test void olderDaysComeFromTheDisk() {
        kept("strike", "Hafenstreik in Musterhausen", Duration.ofDays(20));
        kept("fest", "Stadtfest in Musterhausen", Duration.ofDays(40));
        headline("now", "Wahl in Musterland", Duration.ofHours(1));
        NewsDesk desk = desk();
        DeskHeadlines headlines = new DeskHeadlines(() -> desk);
        int broker = brokerRead.get(), wire = wireRead.get();
        assertEquals(List.of("Wahl in Musterland"), titles(headlines.read().items()));
        Instant until = headlines.read().since();
        assertEquals(List.of("Hafenstreik in Musterhausen"), titles(headlines.earlier(clock.now.minus(Duration.ofDays(30)), until)));
        assertEquals(List.of("Hafenstreik in Musterhausen", "Stadtfest in Musterhausen"), titles(headlines.earlier(clock.now.minus(Duration.ofDays(60)), until)));
        assertEquals(List.of(), headlines.earlier(clock.now.minus(Duration.ofDays(20)).plusSeconds(1), until), "to the second");
        assertEquals(List.of(broker, wire), List.of(brokerRead.get(), wireRead.get()));
    }

    @Test void whoCountsHeadlinesGetsThemOnceWithTheirCompanies() {
        kept("museum", "Mustermotoren eröffnet Museum", Duration.ofDays(20), MOTOREN);
        headline("n1", "Mustermotoren hebt Prognose an", Duration.ofHours(2), MOTOREN);
        headline("n2", "Stadtfest in Musterhausen", Duration.ofHours(3));
        NewsDesk desk = desk();
        DeskHeadlines headlines = new DeskHeadlines(() -> desk);
        List<NewsHeadline> all = headlines.since(clock.now.minus(Duration.ofDays(30)));
        assertEquals(List.of("n1", "n2", "museum"), all.stream().map(NewsHeadline::id).toList());
        assertTrue(all.getFirst().instrumentIds().contains(MOTOREN));
        assertEquals(List.of(), all.get(1).instrumentIds());
        assertEquals(List.of("n1"), headlines.since(clock.now.minus(Duration.ofMinutes(150))).stream().map(NewsHeadline::id).toList());
    }

    @Test void aProgramWithoutADeskHasNoNews() {
        DeskHeadlines headlines = new DeskHeadlines(() -> null);
        assertEquals(List.of(), headlines.read().items());
        assertEquals(List.of(), headlines.earlier(Instant.EPOCH, clock.now));
        assertEquals(List.of(), headlines.since(Instant.EPOCH));
    }
}
