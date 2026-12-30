package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.world.CaseDirection;
import com.aresstack.aitrader.domain.world.WorldCase;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static com.aresstack.aitrader.application.world.CaseFixture.NOW;
import static com.aresstack.aitrader.application.world.CaseFixture.cases;
import static com.aresstack.aitrader.application.world.CaseFixture.headlines;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldCasesTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    private static List<String> titles(WorldCases.Board board) {
        return board.cases().stream().map(WorldCase::title).toList();
    }

    @Test
    void headlinesInTwoLanguagesBecomeOneEvent() {
        WorldCases.Board board = cases(
                "2026-12-29T14:00:00Z | Reuters | Trump threatens new tariffs on semiconductors from Taiwan",
                "2026-12-28T10:00:00Z | dpa-AFX | USA wollen Zölle auf Halbleiter im Januar erhöhen",
                "2026-12-27T10:00:00Z | dpa-AFX | Halbleiterzölle: EU droht mit Gegenmaßnahmen",
                "2026-12-28T00:10:00Z | Reuters | Apple shares rise on strong iPhone demand").read();

        assertEquals(List.of("US-Zölle auf Halbleiter"), titles(board));
        WorldCase chips = board.cases().get(0);
        assertEquals(3, chips.reports().size());
        assertEquals(CaseDirection.TOWARDS, chips.direction());
        assertEquals(List.of("dpa-AFX", "Reuters"), chips.sources());
        assertEquals("Apple shares rise on strong iPhone demand", board.others().get(0).headline());
    }

    @Test
    void anEventThatExistsPerCountryNamesTheCountryInGoodGerman() {
        List<String> titles = titles(cases(
                "2026-12-29T03:30:00Z | Reuters | Turkey's central bank cuts interest rate to 32%",
                "2026-12-28T09:00:00Z | Reuters | Trump says tariffs on China will rise if no deal reached",
                "2026-12-27T08:00:00Z | AP | France moves presidential election forward to April 11",
                "2026-12-29T03:00:00Z | Reuters | German inflation cools to 2.1% in December").read());

        assertTrue(titles.contains("Leitzins in der Türkei"), titles.toString());
        assertTrue(titles.contains("Handelsstreit zwischen den USA und China"), titles.toString());
        assertTrue(titles.contains("Wahl in Frankreich"), titles.toString());
        assertTrue(titles.contains("Inflation im Euroraum") || titles.contains("Inflation in Deutschland"), titles.toString());
    }

    @Test
    void theNewestReportsDecideWhereItIsHeading() {
        WorldCase truce = cases(
                "2026-12-29T09:00:00Z | Reuters | China, US extend trade truce by six months",
                "2026-12-29T08:00:00Z | AP | US and China reach deal on tariffs",
                "2026-12-10T09:00:00Z | Reuters | Trump threatens new tariffs on China").read().cases().get(0);

        assertEquals(CaseDirection.BACK, truce.direction());
        assertEquals("CN", truce.partner());
    }

    @Test
    void theSameWordsFromTwoSourcesAreOneReport() {
        WorldCase election = cases(
                "2026-12-27T08:00:00Z | AP | France moves presidential election forward",
                "2026-12-27T09:00:00Z | Reuters | France moves presidential election forward!").read().cases().get(0);

        assertEquals(1, election.reports().size());
    }

    @Test
    void aReportSentAgainStaysOneReportAndKeepsItsFirstTime() {
        WorldCase election = cases(
                "2026-12-28T19:30:00Z | AP | France moves presidential election forward",
                "2026-12-29T06:19:00Z | AP | ROUNDUP 2: France moves presidential election forward",
                "2026-12-29T07:05:00Z | AP | WDH/KORREKTUR: France moves presidential election forward").read().cases().get(0);

        assertEquals(1, election.reports().size());
        assertEquals(Instant.parse("2026-12-28T19:30:00Z"), election.reports().get(0).time());
        assertEquals("France moves presidential election forward", election.reports().get(0).headline());
    }

    @Test
    void wordsThatComeBackEveryDayAreANewReportEachTime() {
        WorldCase oil = cases(
                "2026-12-27T08:15:00Z | dpa | Ölpreise steigen weiter",
                "2026-12-28T08:10:00Z | dpa | Ölpreise steigen weiter",
                "2026-12-29T08:20:00Z | dpa | Ölpreise steigen weiter").read().cases().get(0);

        assertEquals(3, oil.reports().size());
    }

    @Test
    void theMarksOfAnAgencyDoNotCountAsWords() {
        assertEquals("china will mehr", CaseBundler.words("ROUNDUP/WDH: China will mehr"));
        assertEquals("fed raises rates", CaseBundler.words("UPDATE 1-Fed raises rates"));
        assertEquals("eilige reform", CaseBundler.words("Eilige Reform"), "a word that only begins like a mark stays");
    }

    @Test
    void aLongPauseBeginsANewEpisode() {
        WorldCase oil = cases(
                "2026-12-29T07:00:00Z | Reuters | Oil prices climb as supply fears grow",
                "2026-12-28T07:00:00Z | dpa | Ölpreise steigen weiter",
                "2026-12-28T17:00:00Z | Reuters | Oil prices jump again",
                "2026-12-02T07:00:00Z | Reuters | Oil prices fall on weak demand").read().cases().get(0);

        assertEquals(Instant.parse("2026-12-28T07:00:00Z"), oil.begun());
        assertEquals(3, oil.episode().size());
        assertEquals(WorldCase.State.RUNNING, oil.state(NOW));
        assertEquals(LocalDate.of(2026, 12, 28), oil.peak(BERLIN, null));
        assertEquals(List.of(1, 2), oil.course(BERLIN).stream().map(WorldCase.Day::count).toList());
    }

    @Test
    void anOldEventIsQuietAndStandsBehindTheRunningOnes() {
        List<WorldCase> all = cases(
                "2026-12-10T07:00:00Z | Reuters | Oil prices climb as supply fears grow",
                "2026-12-11T07:00:00Z | Reuters | Oil prices climb once more",
                "2026-12-29T18:00:00Z | Reuters | Fed officials saw further rate hikes in 2027").read().cases();

        assertEquals(List.of("fed", "oelpreis"), all.stream().map(WorldCase::id).toList());
        assertEquals(WorldCase.State.QUIET, all.get(1).state(NOW));
        assertEquals(WorldCase.State.NEW, all.get(0).state(NOW));
    }

    @Test
    void anEventIsFoundByItsIdAndInWords() {
        WorldCases cases = cases(
                "2026-12-29T14:00:00Z | Reuters | Trump threatens new tariffs on semiconductors",
                "2026-12-29T07:00:00Z | Reuters | Oil prices climb",
                "2026-12-27T08:00:00Z | AP | France moves presidential election forward");

        assertEquals("oelpreis", cases.find("Ölpreis").orElseThrow().id());
        assertEquals("oelpreis", cases.find("oelpreis").orElseThrow().id());
        assertEquals("US-Zölle auf Halbleiter", cases.find("Zölle auf Halbleiter").orElseThrow().title());
        assertEquals("Wahl in Frankreich", cases.find("Wahl in Frankreich").orElseThrow().title());
        assertTrue(cases.find("Fußball").isEmpty());
    }

    @Test
    void aCountryShowsItsOwnEventsBeforeThoseThatOnlyMentionIt() {
        WorldCases.Board board = cases(
                "2026-12-29T14:00:00Z | Reuters | Trump threatens tariffs on chips from Taiwan",
                "2026-12-28T14:00:00Z | Reuters | US chip tariffs would hit Taiwan hard",
                "2026-12-29T03:30:00Z | Reuters | Taiwan's central bank cuts interest rate").read();

        List<WorldCase> taiwan = board.in(Set.of("TW"));
        assertEquals(List.of("Leitzins in Taiwan", "US-Zölle auf Halbleiter"), taiwan.stream().map(WorldCase::title).toList());
        assertTrue(board.in(Set.of("BR")).isEmpty());
    }

    @Test
    void whatTheSourcesDroppedStaysInTheCourse() {
        CaseFixture.Archive archive = new CaseFixture.Archive();
        cases(archive, Instant.parse("2026-12-20T20:00:00Z"), headlines("2026-12-20T07:00:00Z | Reuters | Oil prices climb")).read();
        assertEquals(1, archive.saved.size());

        WorldCase oil = cases(archive, NOW, headlines("2026-12-29T07:00:00Z | Reuters | Oil prices climb further")).read().cases().get(0);

        assertEquals(2, oil.reports().size());
        assertEquals(2, archive.saved.size());
    }

    @Test
    void theEventsOfTheLastRunAreThereBeforeTheSourcesHaveAnswered() {
        CaseFixture.Archive archive = new CaseFixture.Archive();
        cases(archive, NOW, headlines("2026-12-29T07:00:00Z | Reuters | Oil prices climb")).read();

        WorldCases next = cases(archive, NOW, headlines("2026-12-29T09:00:00Z | Reuters | Trump threatens new tariffs on semiconductors"));
        WorldCases.Board before = next.remembered();
        assertEquals(List.of("Ölpreis"), titles(before));
        assertEquals(null, before.readAt(), "nothing was read yet, and the window says so");
        assertTrue(next.last().cases().isEmpty(), "what is remembered is not taken for the news of now");

        assertEquals(2, next.read().cases().size());
        assertSame(next.last(), next.remembered(), "once the sources have answered their word counts");
    }

    @Test
    void anEarlierMomentKnowsOnlyWhatWasReportedUntilThen() {
        WorldCases cases = cases(
                "2026-12-29T09:00:00Z | Reuters | China, US extend trade truce by six months",
                "2026-12-29T03:30:00Z | Reuters | Turkey's central bank cuts interest rate to 32%",
                "2026-12-20T09:00:00Z | Reuters | Trump threatens new tariffs on China",
                "2026-12-19T09:00:00Z | AP | US raises tariffs on China");

        WorldCases.Board then = cases.at(java.time.Instant.parse("2026-12-21T12:00:00Z"));
        assertEquals(List.of("Handelsstreit zwischen den USA und China"), titles(then));
        assertEquals(2, then.cases().get(0).reports().size());
        assertEquals(CaseDirection.TOWARDS, then.cases().get(0).direction());
        assertEquals(2, cases.last().cases().size(), "the events of now stay as they are");
        assertEquals(CaseDirection.BACK, cases.last().find("handelsstreit@CN").orElseThrow().direction());
    }

    @Test
    void aBrokenArchiveCostsNothingButTheMemory() {
        CaseFixture.Archive archive = new CaseFixture.Archive();
        archive.broken = true;
        List<NewsHeadline> headlines = new ArrayList<>(headlines("2026-12-29T07:00:00Z | Reuters | Oil prices climb"));
        WorldCases cases = cases(archive, NOW, headlines);

        assertEquals(1, cases.read().cases().size());
        assertSame(cases.read(), cases.last());
        assertEquals(1, archive.saves, "the same news are neither bundled nor saved again");
    }

    @Test
    void everyTopicKnowsBothItsDirectionsOrOnlyOne() {
        WorldTopics topics = WorldTopics.bundled();
        assertTrue(topics.topics().size() > 40);
        for (WorldTopic topic : topics.topics()) {
            assertFalse(topic.theme().isEmpty(), topic.id());
            assertFalse(topic.towards().isEmpty(), topic.id());
            assertFalse(topic.rules().isEmpty(), topic.id());
            assertEquals(topic.perCountry(), topic.title().contains("{"), topic.id());
        }
        assertTrue(topics.themes().size() <= 14, "a filter stays short: " + topics.themes());
    }
}
