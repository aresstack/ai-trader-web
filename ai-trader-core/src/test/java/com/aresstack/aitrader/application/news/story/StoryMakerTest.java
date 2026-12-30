package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.Industries;
import com.aresstack.aitrader.application.news.NewsMerger;
import com.aresstack.aitrader.application.news.PublicNews;
import com.aresstack.aitrader.application.news.story.StoryWeight.Stake;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldTopics;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsTimePrecision;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which reports are the same story, what it is about and how much it matters. All companies and headlines are invented. */
class StoryMakerTest {
    private static final String MOTOREN = "DEMOMUSTER01";
    private static final String PHARMA = "DEMOMUSTER02";
    private static final String CHIPS = "DEMOMUSTER03";
    private static final String KLEIN = "DEMOMUSTER04";
    private static final Instant MORNING = Instant.parse("2026-12-28T07:00:00Z");

    static HeadlineReader reader() {
        HeadlinePlaces places = HeadlinePlaces.bundled();
        Companies companies = new Companies(List.of(
                new String[] {MOTOREN, "Mustermotoren", "autos", "DE", "DE", "1", "Mustermotoren|Muster Motors"},
                new String[] {PHARMA, "Beispielpharma", "pharma", "US", "US", "1", "Beispielpharma|Sample Pharma"},
                new String[] {CHIPS, "Probechips", "halbleiter", "US", "US", "1", "Probechips"},
                new String[] {KLEIN, "Kleinwerk", "maschinen", "DE", "DE", "3", "Kleinwerk"}), Industries.bundled());
        return new HeadlineReader(WorldTopics.bundled(), places, companies);
    }

    private final StoryMaker maker = new StoryMaker(reader(), id -> id.startsWith("DEMO") ? id : "");
    private final List<NewsReport> reports = new ArrayList<>();

    private StoryMakerTest broker(String minutes, String title, String... tags) {
        String id = "b" + reports.size();
        return add(id, minutes, title, "Agentur", NewsMerger.COMDIRECT, "", tags);
    }

    private StoryMakerTest from(String publisher, String minutes, String title) {
        return add("x" + reports.size(), minutes, title, publisher, "feeds", "https://demo.invalid/" + reports.size());
    }

    private StoryMakerTest add(String id, String minutes, String title, String publisher, String provider, String url, String... tags) {
        Instant time = MORNING.plus(Duration.ofMinutes(Long.parseLong(minutes)));
        reports.add(new NewsReport(id, title, "", "", time, NewsTimePrecision.EXACT, time, NewsKind.NEWS,
                List.of(new NewsReport.Carrier(provider, id, publisher, url)), List.of(tags), List.of(), List.of()));
        return this;
    }

    private List<NewsStory> stories() {
        return maker.stories(reports, title -> Optional.empty(), Map.of(), story -> Optional.empty());
    }

    private List<NewsStory> stories(Map<String, Stake> stakes) {
        return maker.stories(reports, title -> Optional.empty(), stakes, story -> Optional.empty());
    }

    @Test void theSameReportOfSeveralPublishersIsOneStory() {
        broker("0", "Mustermotoren baut ein Werk in Portugal", MOTOREN)
                .from("Zeitung", "20", "Mustermotoren baut Werk in Portugal")
                .from("Sender", "35", "Mustermotoren baut neues Werk in Portugal");
        List<NewsStory> stories = stories();
        assertEquals(1, stories.size());
        assertEquals(List.of("Agentur", "Zeitung", "Sender"), stories.getFirst().publishers());
        assertEquals("b0", stories.getFirst().id());
    }

    @Test void figuresReportedInTwoLanguagesAreOneStoryUnderTheGermanTitle() {
        from("Newswire", "0", "Muster Motors raises full-year outlook after strong quarter")
                .broker("4", "Mustermotoren hebt Prognose an", MOTOREN)
                .broker("30", "ROUNDUP: Mustermotoren mit Gewinnsprung im dritten Quartal", MOTOREN);
        List<NewsStory> stories = stories();
        assertEquals(1, stories.size());
        NewsStory story = stories.getFirst();
        assertEquals("Prognose", story.label());
        assertEquals("Mustermotoren hebt Prognose an", story.title());
        assertEquals(MORNING, story.time());
        assertEquals(List.of(MOTOREN), story.companies());
        assertTrue(story.themes().contains("Zahlen und Prognosen"));
        assertTrue(story.important());
    }

    @Test void thePriceMoveBelongsToWhatCausedItAndAnalystsStandAlone() {
        broker("0", "Mustermotoren senkt die Prognose", MOTOREN)
                .broker("90", "AKTIE IM FOKUS: Mustermotoren-Aktie bricht ein", MOTOREN)
                .broker("200", "Beispielbank senkt Kursziel für Mustermotoren", MOTOREN)
                .broker("230", "ANALYSE-FLASH: Musterbank stuft Mustermotoren ab", MOTOREN);
        List<NewsStory> stories = stories();
        assertEquals(2, stories.size());
        assertEquals("Analysten", stories.get(0).label());
        assertEquals(2, stories.get(0).reports().size());
        assertEquals("Mustermotoren senkt die Prognose", stories.get(1).title());
        assertEquals(2, stories.get(1).reports().size());
    }

    @Test void theReasonThatFollowsAMoveJoinsIt() {
        broker("0", "Beispielpharma-Aktie stürzt ab", PHARMA).broker("15", "Beispielpharma stoppt Studie zu Herzmittel", PHARMA);
        List<NewsStory> stories = stories();
        assertEquals(1, stories.size());
        assertEquals("Zulassung", stories.getFirst().label());
        assertEquals("Beispielpharma stoppt Studie zu Herzmittel", stories.getFirst().title());
    }

    @Test void twoOrdersOfOneCompanyStayTwoStories() {
        broker("0", "Mustermotoren erhält Auftrag der Stadt Porto über 65 Busse", MOTOREN)
                .from("Newswire", "10", "Porto places order for 65 buses with Muster Motors")
                .broker("50", "Mustermotoren: Großauftrag aus Kanada für Lastwagen", MOTOREN);
        assertEquals(2, stories().size());
    }

    @Test void nearlyEqualNoticesOfDifferentCompaniesAreNotTheSame() {
        broker("0", "EQS-PVR: Alphawerk AG: Veröffentlichung gemäß § 40, Abs. 1 WpHG mit dem Ziel der europaweiten Verbreitung")
                .broker("1", "EQS-PVR: Betahandel AG: Veröffentlichung gemäß § 40, Abs. 1 WpHG mit dem Ziel der europaweiten Verbreitung")
                .broker("2", "EQS-PVR: Mustermotoren AG: Veröffentlichung gemäß § 40, Abs. 1 WpHG mit dem Ziel der europaweiten Verbreitung", MOTOREN)
                .broker("3", "EQS-PVR: Kleinwerk AG: Veröffentlichung gemäß § 40, Abs. 1 WpHG mit dem Ziel der europaweiten Verbreitung", KLEIN);
        List<NewsStory> stories = stories(Map.of(MOTOREN, Stake.HELD));
        assertEquals(4, stories.size());
        assertTrue(stories.stream().noneMatch(NewsStory::important));
    }

    @Test void aRateCutIsOneStoryWhoeverWritesIt() {
        broker("0", "EZB senkt Leitzins um 25 Basispunkte").from("Newswire", "1", "ECB cuts interest rates by a quarter point")
                .from("Zeitung", "25", "Europäische Zentralbank senkt Zinsen zum dritten Mal");
        List<NewsStory> stories = stories();
        assertEquals(1, stories.size());
        assertEquals("Zinsen", stories.getFirst().label());
        assertTrue(stories.getFirst().regions().contains(StoryRegion.EUROPE));
        assertTrue(stories.getFirst().important());
        assertEquals(List.of("Zinsen", "3 Quellen"), stories.getFirst().reasons());
    }

    @Test void aMarketReportIsNotAboutTheCompaniesItNames() {
        broker("0", "Mustermotoren legt Zahlen vor", MOTOREN)
                .broker("60", "Aktien Frankfurt: Mustermotoren nach Zahlen gefragt, Dax im Plus", MOTOREN, PHARMA);
        List<NewsStory> stories = stories();
        assertEquals(2, stories.size());
        assertFalse(stories.getFirst().important());
    }

    @Test void theSameKindOfNewsTheNextDayIsANewStory() {
        broker("0", "Mustermotoren hebt Prognose an", MOTOREN).broker(String.valueOf(26 * 60), "Mustermotoren bestätigt Prognose", MOTOREN);
        assertEquals(2, stories().size());
    }

    @Test void aGermanVersionBringsReportsInTwoLanguagesTogether() {
        broker("0", "Fähre vor Porto auf Grund gelaufen, Hafen gesperrt").from("Newswire", "5", "Ferry runs aground off Porto, port closed");
        assertEquals(2, stories().size());
        List<NewsStory> translated = maker.stories(reports, title -> title.startsWith("Ferry") ? Optional.of("Fähre vor Porto auf Grund gelaufen, Hafen geschlossen")
                : Optional.empty(), Map.of(), story -> Optional.empty());
        assertEquals(1, translated.size());
    }

    @Test void ownSharesAndPriceMovesRaiseAStory() {
        broker("0", "Beispielbank hebt Kursziel für Mustermotoren", MOTOREN);
        assertFalse(stories().getFirst().important());
        NewsStory own = stories(Map.of(MOTOREN, Stake.HELD)).getFirst();
        assertTrue(own.important());
        assertEquals(List.of("Analysten", "in deinem Depot"), own.reasons());
        NewsStory moved = maker.stories(reports, title -> Optional.empty(), Map.of(), story -> Optional.of(-7.4)).getFirst();
        assertTrue(moved.important());
        assertEquals(List.of("Analysten", "Kurs −7,4 % seitdem"), moved.reasons());
    }

    @Test void aRumourIsCalledOneUntilItIsConfirmed() {
        broker("0", "Kreise: Mustermotoren vor Übernahme durch Beispielpharma", MOTOREN, PHARMA);
        NewsStory rumour = stories().getFirst();
        assertTrue(rumour.rumour());
        assertEquals("Übernahme", rumour.label());
        broker("120", "Beispielpharma übernimmt Mustermotoren", MOTOREN, PHARMA);
        NewsStory confirmed = stories().getFirst();
        assertEquals(1, stories().size());
        assertFalse(confirmed.rumour());
        assertEquals("Beispielpharma übernimmt Mustermotoren", confirmed.title());
    }

    @Test void advertisingAndLittleKnownCompaniesAreNotImportant() {
        broker("0", "5 Aktien, die du jetzt kaufen solltest: Mustermotoren hebt Prognose an", MOTOREN)
                .broker("5", "Kleinwerk: Umsatz im Quartal steigt", KLEIN)
                .broker("9", "Unbekannt AG meldet Ergebnis für das dritte Quartal");
        assertTrue(stories().stream().noneMatch(NewsStory::important));
    }

    @Test void themesAndRegionsComeFromWordsAndCompanies() {
        broker("0", "Probechips stellt neue Produktreihe vor", CHIPS).from("Newswire", "60", "China weighs new rules for exports of rare earths");
        List<NewsStory> stories = stories();
        NewsStory rare = stories.get(0);
        assertTrue(rare.regions().containsAll(Set.of(StoryRegion.CHINA, StoryRegion.ASIA)));
        assertTrue(rare.themes().contains("Chips und KI"), rare.themes().toString());
        NewsStory chips = stories.get(1);
        assertTrue(chips.themes().contains("Chips und KI"));
        assertEquals(Set.of(StoryRegion.USA), chips.regions());
        assertTrue(chips.concerns("", CHIPS));
        assertFalse(chips.concerns("", MOTOREN));
    }

    @Test void aStoryIsAboutWhatItNamesAndMentionsWhatItIsOnlyTaggedWith() {
        broker("0", "Beispielpharma plant Forschungszentrum", PHARMA, MOTOREN, CHIPS)
                .broker("300", "Wochenrückblick: Was die Anleger bewegte", MOTOREN, PHARMA, CHIPS)
                .broker("600", "Neues Museum lockt Besucher", "DEMOGOLD");
        List<NewsStory> stories = stories();
        NewsStory gold = stories.get(0), week = stories.get(1), pharma = stories.get(2);
        assertTrue(pharma.about("", PHARMA));
        assertFalse(pharma.about("", MOTOREN));
        assertTrue(pharma.concerns("", MOTOREN), "it is tagged with it all the same");
        assertFalse(week.about("", MOTOREN), "one of three tags says little");
        assertTrue(gold.about("DEMOGOLD", ""), "the only tag is the subject, whatever it stands for");
    }

    @Test void aPageOfTheSiteRelatesAReportToASecurityWithoutSayingThatItIsAboutIt() {
        PublicNews.Headline market = new PublicNews.Headline("77", "Aktien Frankfurt Eröffnung: Dax kaum verändert", MORNING, "https://demo.invalid/77");
        reports.add(NewsReport.of(market, MOTOREN, "Marktberichte", MORNING));
        reports.add(NewsReport.of(new PublicNews.Headline("78", "Mustermotoren baut Werk in Portugal", MORNING.plusSeconds(60), "https://demo.invalid/78"), MOTOREN, "Top News", MORNING));
        List<NewsStory> stories = stories();
        NewsStory about = stories.get(0), mention = stories.get(1);
        assertTrue(about.about("", MOTOREN));
        assertEquals(List.of("comdirect"), about.publishers(), "the site does not name the agency");
        assertEquals(List.of("Top News"), about.categories());
        assertTrue(about.reasons().contains("Top News bei comdirect"), about.reasons().toString());
        assertTrue(mention.concerns("", MOTOREN));
        assertFalse(mention.about("", MOTOREN));
    }

    @Test void aNoticeTheCompanyHadToPublishIsKnownByItsTitleOrItsCategory() {
        broker("0", "EQS-Adhoc: Mustermotoren hebt Prognose an", MOTOREN);
        assertTrue(stories().getFirst().mandatory());
        reports.clear();
        reports.add(NewsReport.of(new PublicNews.Headline("5", "Kleinwerk: Vorstand tritt zurück", MORNING, ""), "", "Adhoc", MORNING));
        assertTrue(stories().getFirst().mandatory());
        reports.clear();
        broker("0", "Mustermotoren hebt Prognose an", MOTOREN);
        assertFalse(stories().getFirst().mandatory());
    }

    @Test void twoWeeksOfNewsAreBundledInAMoment() {
        String[] verbs = {"hebt Prognose an", "senkt Prognose", "meldet Zahlen zum Quartal", "erhält Auftrag aus Kanada", "baut Werk in Portugal", "schlägt Dividende vor"};
        String[] names = {"Mustermotoren", "Beispielpharma", "Probechips", "Kleinwerk"};
        for (int i = 0; i < 12_000; i++) {
            broker(String.valueOf(i * 2 - 12_000), (i % 3 == 0 ? names[i / 3 % 4] : "Firma " + i % 997) + " " + verbs[i % 6] + " Nummer " + i % 211);
        }
        assertTimeout(Duration.ofSeconds(8), () -> assertTrue(stories().size() > 3_000));
    }
}
