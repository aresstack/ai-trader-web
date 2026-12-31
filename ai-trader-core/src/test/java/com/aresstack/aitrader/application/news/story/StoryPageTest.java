package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.story.StoryFilter.Focus;
import com.aresstack.aitrader.application.news.story.StoryFilter.Scope;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsTimePrecision;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a news window shows and in which order. Everything is invented. */
class StoryPageTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    /** A Wednesday morning, eight o'clock. */
    private static final Instant NOW = Instant.parse("2026-12-30T07:00:00Z");
    private static final Focus SHARE = new Focus("DEMO1", "", "", "", Set.of("DEMO1"), "Mustermotoren");

    /** A story about these companies. */
    private static NewsStory story(String id, Duration ago, int weight, String... companies) {
        return story(id, ago, weight, Set.of(companies), companies);
    }

    /** @param subjects those of the companies it is about; the others it only mentions */
    private static NewsStory story(String id, Duration ago, int weight, Set<String> subjects, String... companies) {
        Instant time = NOW.minus(ago);
        NewsReport report = new NewsReport(id, "Meldung " + id, "", "de", time, NewsTimePrecision.EXACT, time, NewsKind.NEWS,
                List.of(new NewsReport.Carrier("comdirect", id, "Agentur", "")), List.of(companies), List.of(), List.of());
        return new NewsStory(id, List.of(report), report, time, "", false, Set.of(), Set.of(), List.of(companies), subjects, Set.of(companies), weight, List.of());
    }

    private final List<NewsStory> stories = List.of(
            story("fresh-small", Duration.ofHours(1), 3),
            story("fresh-big", Duration.ofHours(2), 7),
            story("fresh-own", Duration.ofHours(6), 12, "DEMO1"),
            story("seen-big", Duration.ofHours(14), 20),
            story("seen-own", Duration.ofHours(40), 2, "DEMO1"));

    /** The user looked last at ten in the evening. */
    private static NewsLook look() {
        NewsLook look = new NewsLook(NewsLook.Store.inMemory(new NewsLook.State(null, Instant.parse("2026-12-29T21:00:00Z"), Set.of())));
        assertTrue(look.look(NOW));
        return look;
    }

    private StoryPage page(Scope scope, Focus focus, NewsLook look) {
        return StoryPage.of(stories, StoryFilter.of(scope), focus, look, NewsInGerman.none(), NOW, BERLIN);
    }

    private static List<String> captions(StoryPage page) {
        return page.sections().stream().map(StoryPage.Section::caption).toList();
    }

    private static List<String> ids(StoryPage.Section section) {
        return section.stories().stream().map(NewsStory::id).toList();
    }

    @Test void whatMattersBeginsWithWhatCameInOvernight() {
        NewsLook look = look();
        StoryPage page = page(Scope.IMPORTANT, SHARE, look);
        assertEquals(List.of("Neu seit gestern, 22:00", "Davor"), captions(page));
        assertEquals(List.of("fresh-own", "fresh-big"), ids(page.sections().get(0)), "the weightier one first");
        assertEquals(List.of("seen-big"), ids(page.sections().get(1)));
        assertTrue(page.sections().get(0).fresh());

        look.opened(List.of("fresh-own"));
        assertFalse(look.isNew(stories.get(2)));
        assertEquals(page, page(Scope.IMPORTANT, SHARE, look), "opening a story takes its mark, not its place");
    }

    @Test void theVeryFirstLookHasNoCaptions() {
        StoryPage page = page(Scope.IMPORTANT, SHARE, new NewsLook(NewsLook.Store.inMemory(null)));
        assertEquals(List.of(""), captions(page));
        assertEquals(3, page.stories().size());
    }

    @Test void theWindowOfASecurityAlsoShowsWhatElseMatters() {
        StoryPage page = page(Scope.THIS, SHARE, look());
        assertEquals(List.of("Direkt zu Mustermotoren", "Außerdem wichtig"), captions(page));
        assertEquals(List.of("fresh-own", "seen-own"), ids(page.sections().get(0)), "the newest first, also the unimportant");
        assertEquals(List.of("seen-big", "fresh-big"), ids(page.sections().get(1)), "nothing twice");
        assertEquals(List.of("fresh-own", "seen-own"), page.found().stream().map(NewsStory::id).toList(), "what else matters was not asked for");

        StoryPage quiet = page(Scope.THIS, new Focus("DEMO9", "", "", "", Set.of(), "Musterbau"), look());
        assertEquals(List.of("Keine Meldung zu Musterbau. Sonst wichtig"), captions(quiet));
        assertEquals(List.of("Neu seit gestern, 22:00", "Davor"), captions(page(Scope.THIS, Focus.none(), look())), "without a security: what matters");
    }

    @Test void whatIsAboutTheSecurityStandsBeforeWhatOnlyMentionsIt() {
        List<NewsStory> many = new java.util.ArrayList<>(stories);
        many.add(story("round-up", Duration.ofMinutes(20), 3, Set.of(), "DEMO1", "DEMO2", "DEMO3"));
        StoryPage page = StoryPage.of(many, StoryFilter.of(Scope.THIS), SHARE, look(), NewsInGerman.none(), NOW, BERLIN);
        assertEquals(List.of("Direkt zu Mustermotoren", "Erwähnt Mustermotoren", "Außerdem wichtig"), captions(page));
        assertEquals(List.of("round-up"), ids(page.sections().get(1)), "left out is nothing");
        assertEquals(3, page.found().size());
    }

    @Test void aSearchShowsEveryHitTheOnesInTheWindowsOwnNewsFirst() {
        StoryFilter hits = StoryFilter.of(Scope.THIS).withText("meldung");
        StoryPage page = StoryPage.of(stories, hits, SHARE, look(), NewsInGerman.none(), NOW, BERLIN);
        assertEquals(List.of("Direkt zu Mustermotoren", "Weitere Treffer"), captions(page));
        assertEquals(List.of("fresh-own", "seen-own"), ids(page.sections().get(0)));
        assertEquals(List.of("fresh-small", "fresh-big", "seen-big"), ids(page.sections().get(1)), "the newest first, also the unimportant");
        assertEquals(5, page.found().size(), "all of it was asked for");

        StoryPage important = StoryPage.of(stories, hits.with(Scope.IMPORTANT), SHARE, look(), NewsInGerman.none(), NOW, BERLIN);
        assertEquals(List.of("Wichtige Treffer", "Weitere Treffer"), captions(important));
        for (StoryPage.Section section : important.sections()) {
            List<Instant> times = section.stories().stream().map(NewsStory::time).toList();
            assertEquals(times.stream().sorted(Comparator.reverseOrder()).toList(), times, "whoever looks for something goes by the date");
        }
        StoryPage all = StoryPage.of(stories, hits.with(Scope.ALL), SHARE, look(), NewsInGerman.none(), NOW, BERLIN);
        assertEquals(List.of(""), captions(all), "nothing is outside of everything, and a caption for every day would be one for every hit");
        assertFalse(all.sections().getFirst().dated(), "so the row tells the day");
        assertEquals(List.of("Treffer in allen Nachrichten"),
                captions(StoryPage.of(stories, hits.withText("seen-big"), SHARE, look(), NewsInGerman.none(), NOW, BERLIN)));
        assertTrue(StoryPage.of(stories, hits.withText("anderswo"), SHARE, look(), NewsInGerman.none(), NOW, BERLIN).empty(), "what else matters is no answer to a search");
    }

    /** "Musterland" is where the stories with this company are from. */
    private static final MarketPart THERE = new MarketPart(MarketScope.ALL.withPlace(MarketScope.Place.index("DEMOINDEX", "Musterland", Set.of("DE"))), Set.of("DEMO1"),
            isin -> java.util.Optional.empty());

    private StoryPage there(Scope scope, String text) {
        return StoryPage.of(stories, StoryFilter.of(scope).with(THERE).withText(text), SHARE, look(), NewsInGerman.none(), NOW, BERLIN);
    }

    @Test void whatMattersAboutAPlaceGoesOnWithEverythingElseAboutIt() {
        StoryPage page = there(Scope.IMPORTANT, "");
        assertEquals(List.of("Neu seit gestern, 22:00", "Weitere Meldungen"), captions(page));
        assertEquals(List.of("fresh-own"), ids(page.sections().get(0)));
        assertEquals(List.of("seen-own"), ids(page.sections().get(1)));
        assertEquals(2, page.found().size(), "all of it was asked for");
        assertEquals(List.of("Heute", "Montag, 28. Dezember"), captions(there(Scope.ALL, "")));

        MarketPart quiet = new MarketPart(THERE.scope(), Set.of("DEMO7"), THERE.lines());
        List<NewsStory> little = List.of(story("small", Duration.ofHours(3), 2, "DEMO7"), stories.get(1));
        assertEquals(List.of("Gerade nichts Wichtiges. Alle Meldungen"),
                captions(StoryPage.of(little, StoryFilter.of(Scope.IMPORTANT).with(quiet), SHARE, look(), NewsInGerman.none(), NOW, BERLIN)));
    }

    @Test void theNewsOfASecurityDoNotGoByThePlace() {
        assertEquals(page(Scope.THIS, SHARE, look()), there(Scope.THIS, ""));
        assertEquals(List.of("Neu seit gestern, 22:00", "Weitere Meldungen"), captions(StoryPage.of(stories, StoryFilter.of(Scope.THIS).with(THERE), Focus.none(), look(),
                NewsInGerman.none(), NOW, BERLIN)), "without one there is only the place");
    }

    @Test void aSearchBeginsWithThePlaceAndFindsTheRestAsWell() {
        for (Scope scope : List.of(Scope.IMPORTANT, Scope.ALL)) {
            StoryPage page = there(scope, "meldung");
            assertEquals(List.of("Treffer zu „Musterland“", "Weitere Treffer"), captions(page), scope.label());
            assertEquals(List.of("fresh-own", "seen-own"), ids(page.sections().get(0)), "the unimportant as well");
            assertEquals(5, page.stories().size());
        }
        assertEquals(List.of("Treffer in allen Nachrichten"), captions(there(Scope.ALL, "seen-big")));
        assertEquals(List.of("Direkt zu Mustermotoren", "Weitere Treffer"), captions(there(Scope.THIS, "meldung")));
    }

    @Test void everythingGoesByDay() {
        StoryPage page = page(Scope.ALL, SHARE, look());
        assertEquals(List.of("Heute", "Gestern", "Montag, 28. Dezember"), captions(page));
        assertEquals(List.of("fresh-small", "fresh-big", "fresh-own"), ids(page.sections().get(0)));
        assertTrue(page.sections().get(0).dated());
        assertEquals(List.of("fresh-own", "seen-own"), page(Scope.MINE, SHARE, look()).stories().stream().map(NewsStory::id).toList());
    }

    @Test void whatTheSubscriptionsBroughtGoesByDayForOneOfThemOrAll() {
        List<NewsStory> many = new java.util.ArrayList<>(stories);
        many.add(ordered("tariffs", Duration.ofHours(3), "abo/abo-1/1767"));
        many.add(ordered("both", Duration.ofHours(30), "abo/abo-1/1767", "abo/abo-2/1768"));
        many.add(ordered("chips", Duration.ofHours(4), "abo/abo-2/1768"));
        many.add(ordered("cancelled", Duration.ofHours(5), "abo/abo-3/1769"));
        assertEquals(List.of("tariffs", "chips", "both"), followed(many, "abo/abo-1/1767", "abo/abo-2/1768"));
        assertEquals(List.of("chips", "both"), followed(many, "abo/abo-2/1768"));
        assertEquals(List.of(), followed(many), "without any there is nothing, not everything");
        StoryPage page = StoryPage.of(many, StoryFilter.of(Scope.FOLLOWED), SHARE.following(Set.of("abo/abo-1/1767")), look(), NewsInGerman.none(), NOW, BERLIN);
        assertEquals(List.of("Heute", "Gestern"), captions(page));
    }

    private static List<String> followed(List<NewsStory> stories, String... origins) {
        return StoryPage.of(stories, StoryFilter.of(Scope.FOLLOWED), SHARE.following(Set.of(origins)), look(), NewsInGerman.none(), NOW, BERLIN).stories().stream()
                .map(NewsStory::id).toList();
    }

    /** A story these subscriptions brought. */
    private static NewsStory ordered(String id, Duration ago, String... origins) {
        Instant time = NOW.minus(ago);
        NewsReport report = new NewsReport(id, "Meldung " + id, "", "de", time, NewsTimePrecision.EXACT, time, NewsKind.NEWS,
                java.util.Arrays.stream(origins).map(origin -> new NewsReport.Carrier(origin, "https://demo.invalid/" + id, "Verlag", "https://demo.invalid/" + id)).toList(),
                List.of(), List.of(), List.of());
        return new NewsStory(id, List.of(report), report, time, "", false, Set.of(), Set.of(), List.of(), Set.of(), Set.of(), 1, List.of());
    }

    @Test void timesReadLikeAPersonSaysThem() {
        Instant evening = Instant.parse("2026-12-29T16:30:00Z");
        assertEquals("Di 17:30", StoryTimes.brief(evening, NewsTimePrecision.EXACT, NOW, BERLIN));
        assertEquals("08:00", StoryTimes.brief(NOW, NewsTimePrecision.EXACT, NOW, BERLIN));
        assertEquals("Di", StoryTimes.brief(evening, NewsTimePrecision.DAY, NOW, BERLIN), "a day stays a day");
        assertEquals("12.12.", StoryTimes.brief(Instant.parse("2026-12-12T10:00:00Z"), NewsTimePrecision.EXACT, NOW, BERLIN));
        assertEquals("Gestern, 17:30", StoryTimes.full(evening, NewsTimePrecision.EXACT, NOW, BERLIN));
        assertEquals("Montag, 28. Dezember, 11:00", StoryTimes.full(Instant.parse("2026-12-28T10:00:00Z"), NewsTimePrecision.EXACT, NOW, BERLIN));
        assertEquals("Neu seit 07:15", StoryTimes.since(Instant.parse("2026-12-30T06:15:00Z"), NOW, BERLIN));
        assertEquals("Neu seit Montag, 28. Dezember", StoryTimes.since(Instant.parse("2026-12-28T10:00:00Z"), NOW, BERLIN));
    }
}
