package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.impact.CaseImpact;
import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.ImpactChain;
import com.aresstack.aitrader.application.impact.ImpactRules;
import com.aresstack.aitrader.application.impact.Industries;
import com.aresstack.aitrader.application.world.CaseArchive;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.LeadIndexes;
import com.aresstack.aitrader.application.world.WorldCases;
import com.aresstack.aitrader.application.world.WorldCountries;
import com.aresstack.aitrader.application.world.WorldDates;
import com.aresstack.aitrader.application.world.WorldHeadlines;
import com.aresstack.aitrader.application.world.WorldSituation;
import com.aresstack.aitrader.application.world.WorldTopics;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.world.CaseDirection;
import com.aresstack.aitrader.domain.world.WorldCase;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The demo's invented world is understood like a real one: its headlines become events, and those reach its companies. */
class DemoWorldTest {
    private static final Instant NOW = Instant.parse("2026-12-30T19:00:00Z");
    private final HeadlinePlaces places = HeadlinePlaces.bundled();
    private final WorldCountries countries = WorldCountries.bundled(places);

    private WorldCases.Board board(Instant now) {
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        List<NewsHeadline> headlines = new ArrayList<>();
        DemoWorld.headlines(now).forEach(item -> headlines.add(new NewsHeadline(item.url(), item.publishedAt(), item.title(), item.publisher())));
        WorldSituation situation = new WorldSituation(clock, LeadIndexes.bundled(), places, (index, sessions) -> Optional.empty(),
                WorldHeadlines.of(headlines), Optional::empty);
        return new WorldCases(situation, places, countries, WorldTopics.bundled(), CaseArchive.none()).read();
    }

    @Test void everyHeadlineBelongsToAnEventAndSaysThatItIsInvented() {
        WorldCases.Board board = board(NOW);

        assertEquals(List.of(), board.others().stream().map(report -> report.headline()).toList());
        assertTrue(DemoWorld.headlines(NOW).stream().allMatch(item -> item.title().startsWith("Demo: ")));
        Set<String> ids = board.cases().stream().map(WorldCase::id).collect(Collectors.toSet());
        assertTrue(ids.containsAll(Set.of("zoelle-halbleiter", "zoelle-autos", "handelsstreit@CN", "fed", "ezb", "oelpreis", "nahost", "seewege",
                "ukraine", "ki-ausbau", "wahl@FR", "us-haushalt", "seltene-erden", "ruestungsausgaben", "naturkatastrophe@JP")), ids.toString());
    }

    @Test void theEventsHeadWhereTheirStoryDoes() {
        WorldCases.Board board = board(NOW);

        assertEquals(CaseDirection.TOWARDS, board.find("zoelle-halbleiter").orElseThrow().direction());
        assertEquals(CaseDirection.BACK, board.find("zoelle-autos").orElseThrow().direction());
        assertEquals(CaseDirection.BACK, board.find("fed").orElseThrow().direction());
        assertEquals(CaseDirection.TOWARDS, board.find("oelpreis").orElseThrow().direction());
        assertEquals(CaseDirection.BACK, board.find("ukraine").orElseThrow().direction());
        assertEquals(WorldCase.State.QUIET, board.find("streik-verkehr").orElseThrow().state(NOW));
        assertEquals("zoelle-halbleiter", board.cases().get(0).id(), "the sharpest story comes first");
    }

    @Test void theInventedCompaniesAreReachedByRuleByNameAndByTheirSales() {
        Industries industries = Industries.bundled();
        Companies companies = new Companies(DemoWorld.companies(industries), industries);
        ImpactChain chain = new ImpactChain(ImpactRules.bundled(), companies, countries, DemoWorld::links);
        WorldCases.Board board = board(NOW);

        assertEquals(DemoCompanies.everywhere().size(), companies.all().size());
        Company lumoptic = companies.search("Lumoptic Devices").get(0);
        CaseImpact chips = chain.of(board.find("zoelle-halbleiter").orElseThrow(), null, List.of(lumoptic));
        assertEquals(List.of("Lumoptic Devices"), chips.own().stream().map(step -> step.company().name()).toList());
        assertTrue(chips.own().get(0).named() > 0);
        CaseImpact china = chain.of(board.find("handelsstreit@CN").orElseThrow(), null, List.of(lumoptic));
        assertTrue(china.own().get(0).reasons().stream().anyMatch(reason -> reason.text().contains("22 % des Umsatzes")),
                china.own().get(0).reasons().toString());
        assertFalse(china.industries().isEmpty());
        Company trailhaven = companies.search("Trailhaven").get(0);
        assertTrue(chain.exposures(trailhaven.isin()).get(0).supply(), "most of its goods come from Vietnam");
        assertTrue(chain.describe(chain.exposures(trailhaven.isin()).get(0)).contains("41 % des Einkaufs"), chain.describe(chain.exposures(trailhaven.isin()).get(0)));
    }

    @Test void theEventsAreHeadingForInventedDatesOfTheComingWeeks() {
        WorldCases.Board board = board(NOW);
        LocalDate today = LocalDate.of(2026, 12, 30);
        List<WorldDates.Entry> dates = DemoWorldDates.between(today);

        for (WorldDates.Entry date : dates) {
            assertTrue(date.first().isAfter(today) && date.last().isBefore(today.plusDays(100)), date.toString());
            assertTrue(board.cases().stream().anyMatch(date::belongsTo), "belongs to an event: " + date.title());
            assertFalse(places.countries(date.country()).isEmpty(), "stands on the globe: " + date.country());
            assertTrue(date.publisher().contains("erfunden") && date.url().isEmpty(), "no page says so");
        }
        WorldDates source = DemoWorldDates.source(Clock.fixed(NOW, ZoneOffset.UTC));
        assertEquals(List.of("Anhörung zu den US-Zöllen auf Halbleiter", "Erste Stufe der US-Zölle auf Chips gilt", "Zweite Stufe der US-Zölle auf Chips gilt"),
                source.ahead(board.find("zoelle-halbleiter").orElseThrow(), today).stream().map(WorldDates.Entry::title).toList());
        assertEquals(java.time.DayOfWeek.SUNDAY, source.ahead(board.find("wahl@FR").orElseThrow(), today).get(0).first().getDayOfWeek());
        assertEquals(1, source.withoutDay(today, today.plusDays(100)).size(), "one is still without a day");
    }

    @Test void headlinesOfLaterTodayAreNotOutYet() {
        Instant early = Instant.parse("2026-12-30T05:00:00Z");

        assertTrue(DemoWorld.headlines(early).stream().noneMatch(item -> item.publishedAt().isAfter(early)));
        assertTrue(DemoWorld.headlines(NOW).size() > DemoWorld.headlines(early).size());
    }
}
