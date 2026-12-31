package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.story.StoryFilter.Focus;
import com.aresstack.aitrader.application.news.story.StoryFilter.Scope;
import com.aresstack.aitrader.application.research.sectors.StockSectors.Classified;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.domain.MarketGeography;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.MarketScope.Branch;
import com.aresstack.aitrader.domain.MarketScope.Place;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsTimePrecision;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** News narrowed to a place and a line of business. Companies and headlines are invented. */
class MarketPartTest {
    private static final Instant NOW = Instant.parse("2026-12-30T07:00:00Z");
    private static final Map<String, Classified> LINES = Map.of(
            "DEMOCHIPS", new Classified("DEMOCHIPS", "", Sector.TECHNOLOGY, "Halbleiter"),
            "DEMOSOFT", new Classified("DEMOSOFT", "", Sector.TECHNOLOGY, "Software"),
            "DEMOBAU", new Classified("DEMOBAU", "", Sector.INDUSTRIALS, "Bau und Baustoffe"));

    private static NewsStory story(String id, String title, Set<String> countries, String... companies) {
        NewsReport report = new NewsReport(id, title, "", "de", NOW, NewsTimePrecision.EXACT, NOW, NewsKind.NEWS,
                List.of(new NewsReport.Carrier("wire", id, "Agentur", "")), List.of(companies), List.of(), List.of());
        return new NewsStory(id, List.of(report), report, NOW, "", false, Set.of(), countries, List.of(companies), Set.of(companies), Set.of(companies), 3, List.of());
    }

    private final List<NewsStory> stories = List.of(
            story("rates", "Notenbank in Tokio lässt Zinsen unverändert", Set.of("JP")),
            story("chips", "Musterchips baut neues Werk", Set.of("JP", "US"), "DEMOCHIPS"),
            story("soft", "Mustersoft hebt Prognose an", Set.of("DE"), "DEMOSOFT"),
            story("bau", "Musterbau meldet Großauftrag", Set.of("DE"), "DEMOBAU"),
            story("trade", "Exportregeln für Halbleiter werden strenger", Set.of("US")),
            story("nowhere", "Baustellen und Bauern im Winter", Set.of()));

    private List<String> of(MarketPart part) {
        return StoryFilter.of(Scope.ALL).with(part).apply(stories, Focus.none(), NewsInGerman.none(), NOW, ZoneId.of("Europe/Berlin")).stream().map(NewsStory::id).toList();
    }

    private List<String> of(MarketScope scope, String... members) {
        return of(new MarketPart(scope, Set.of(members), isin -> Optional.ofNullable(LINES.get(isin))));
    }

    private static MarketScope at(Place place) {
        return MarketScope.ALL.withPlace(place);
    }

    private static MarketScope in(Branch branch) {
        return MarketScope.ALL.withBranch(branch);
    }

    @Test void aCountryOrARegionTakesWhatConcernsIt() {
        assertEquals(6, of(MarketPart.WHOLE).size());
        assertEquals(List.of("rates", "chips"), of(at(Place.country("JP", "Japan"))));
        assertEquals(List.of("chips", "trade"), of(at(Place.region("Nord- und Südamerika", MarketGeography.codes(MarketGeography.AMERICAS)))));
        assertEquals(List.of(), of(at(Place.country("IN", "Indien"))));
    }

    @Test void anIndexTakesItsCompaniesAndTheNewsOfItsMarket() {
        Place index = Place.index("DEMOINDEX", "Musterindex", Set.of("JP", "DE"));
        assertEquals(List.of("rates", "soft"), of(at(index), "DEMOSOFT"), "not every company of its countries");
        assertEquals(List.of("rates", "chips", "soft", "bau"), of(at(index)), "as long as nobody knows its companies its countries are the best answer");
        assertEquals(List.of("soft"), of(at(Place.index("DEMOINDEX", "Musterindex", Set.of())), "DEMOSOFT"), "without a country its companies are all there is to go by");
        assertEquals(List.of("chips"), of(at(Place.index("DEMOCHIPS", "Musterindex", Set.of())), "DEMOGONE"), "what a source files under the index itself belongs to it");
    }

    @Test void aLineOfBusinessTakesItsCompaniesAndWhatNamesIt() {
        assertEquals(List.of("chips", "trade"), of(in(Branch.of(Sector.TECHNOLOGY, "Halbleiter"))));
        assertEquals(List.of("chips", "soft"), of(in(Branch.of(Sector.TECHNOLOGY))));
        assertEquals(List.of("bau"), of(in(Branch.of(Sector.INDUSTRIALS, "Bau und Baustoffe"))), "one of its words alone means too much else");
        assertEquals(List.of("chips", "soft", "trade"), of(in(new Branch("Chips und Programme", Sector.TECHNOLOGY, Set.of("Halbleiter", "Software")))));
        assertEquals(List.of("chips"), of(at(Place.country("JP", "Japan")).withBranch(Branch.of(Sector.TECHNOLOGY, "Halbleiter"))));
    }

    @Test void theRegionsOfTheNewsArePlacesForEveryWindow() {
        Place both = StoryRegion.place(List.of(StoryRegion.USA, StoryRegion.GERMANY)).orElseThrow();
        assertEquals(Place.region("Deutschland, USA", Set.of("DE", "US")), both);
        assertEquals(Set.of(StoryRegion.GERMANY, StoryRegion.USA), StoryRegion.in(both));
        assertEquals(Place.country("DE", "Deutschland"), StoryRegion.place(Set.of(StoryRegion.GERMANY)).orElseThrow());
        assertTrue(StoryRegion.place(Set.of()).isEmpty());
        assertEquals(List.of("soft", "bau"), of(at(StoryRegion.place(Set.of(StoryRegion.EUROPE)).orElseThrow())));

        Place elsewhere = StoryRegion.place(Set.of(StoryRegion.ELSEWHERE)).orElseThrow();
        assertTrue(elsewhere.countries().containsAll(Set.of("BR", "ZA", "CA")) && !elsewhere.holds("DE") && !elsewhere.holds("US") && !elsewhere.holds("JP"));
        // What another window calls the same is ticked here too; a single country is no region.
        assertEquals(Set.of(StoryRegion.ASIA), StoryRegion.in(Place.region(MarketGeography.ASIA, MarketGeography.codes(MarketGeography.ASIA))));
        assertEquals(Set.of(), StoryRegion.in(Place.country("JP", "Japan")));
        assertEquals(Set.of(), StoryRegion.in(null));
        assertEquals(Set.of(), StoryRegion.in(Place.index("DEMOINDEX", "Europa", Set.of("DE"))));
    }

    @Test void anIndexOfTheEuroAreaGoesByWhatConcernsAllOfIt() {
        Focus index = new Focus("DEMOEURO", "", "Euro Musterindex", HeadlinePlaces.EURO_AREA, Set.of(), "Euro Musterindex");
        assertTrue(index.holds(story("ecb", "Leitzins sinkt", HeadlinePlaces.spread(Set.of(HeadlinePlaces.EURO_AREA)))));
        assertEquals(List.of(), stories.stream().filter(index::holds).toList(), "news from one of its countries are not enough");
    }
}
