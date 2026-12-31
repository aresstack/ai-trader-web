package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.news.story.StoryFilter;
import com.aresstack.aitrader.application.port.WorkspaceStore;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.PanelConfiguration;
import com.aresstack.aitrader.domain.ChartRange;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class PerspectiveTemplatesTest {
    @Test void everyTemplateListsEachSingleInstancePanelOnce() {
        for (WorkspaceConfiguration template : PerspectiveTemplates.all()) {
            Set<PanelKind> kinds = new HashSet<>();
            for (PanelConfiguration panel : template.panels()) {
                if (!panel.kind().multiInstance()) assertTrue(kinds.add(panel.kind()), template.id() + ": " + panel.kind() + " twice");
            }
            Set<String> openSlots = new HashSet<>();
            for (PanelConfiguration panel : template.panels()) {
                if (!panel.inCenter() && panel.open()) assertTrue(openSlots.add(panel.placement()),
                        template.id() + ": two panels open in " + panel.placement());
            }
        }
    }

    @Test void theWindowsOfEachTemplateFillTheAreaWithoutLyingOverEachOther() {
        // From a small notebook to a large screen, with the side columns open.
        for (double[] area : new double[][] {{740, 640}, {1130, 950}, {1750, 1310}}) {
            for (WorkspaceConfiguration template : PerspectiveTemplates.all()) {
                List<PanelBounds> places = template.panels().stream().filter(PanelConfiguration::inCenter)
                        .map(panel -> panel.bounds().in(area[0], area[1])).toList();
                double covered = 0;
                for (PanelBounds place : places) {
                    covered += place.width() * place.height();
                    assertTrue(place.x() >= 0 && place.y() >= 0 && place.right() <= area[0] + 0.5 && place.bottom() <= area[1] + 0.5,
                            template.id() + " over the edge: " + place);
                    for (PanelBounds other : places) if (other != place) assertFalse(place.overlaps(other), template.id() + ": " + place + " / " + other);
                }
                assertEquals(area[0] * area[1], covered, area[0] + area[1], template.id() + " leaves no gap");
            }
        }
    }

    @Test void everyWindowOfATemplateIsLargeEnoughToReadOnASmallNotebook() {
        for (WorkspaceConfiguration template : PerspectiveTemplates.all()) {
            boolean left = openSlot(template, "LEFT"), right = openSlot(template, "RIGHT");
            double width = 1298 - (left ? 247 : 0) - (right ? 305 : 0), height = 690;
            for (PanelConfiguration panel : template.panels()) {
                if (!panel.inCenter()) continue;
                PanelBounds place = panel.bounds().in(width, height);
                assertTrue(PanelSize.of(panel.kind()).fits(place.width(), place.height()),
                        template.id() + ": " + panel.kind() + " gets only " + place.width() + "x" + place.height());
            }
        }
    }

    @Test void theTabsFollowTheWorkFromSeeingWhatIsGoingOnToTheDepot() {
        assertEquals(List.of("Heute", "Marktüberblick", "Weltlage", "Analyse", "Handel planen", "Derivate", "Trading", "Depot"),
                PerspectiveTemplates.all().stream().map(WorkspaceConfiguration::name).toList());
    }

    /** Half of what two perspectives show may be the same, like the watchlist and the chart; more would be one too many. */
    @Test void noTwoPerspectivesShowNearlyTheSame() {
        List<WorkspaceConfiguration> templates = PerspectiveTemplates.all();
        for (WorkspaceConfiguration one : templates) {
            for (WorkspaceConfiguration other : templates) {
                if (one == other) continue;
                Set<PanelKind> seen = onScreen(one), common = new HashSet<>(seen);
                common.retainAll(onScreen(other));
                assertTrue(common.size() * 2 <= seen.size() + 1, one.name() + " and " + other.name() + " share " + common + " of " + seen);
            }
        }
    }

    @Test void marketOverviewShowsTheIndexesTheMarketAsAMapWhatIsDueAndTheNewsOfWhatWasChosen() {
        WorkspaceConfiguration market = PerspectiveTemplates.byId("market").orElseThrow();
        assertEquals(Set.of(PanelKind.INDICES, PanelKind.NEWS), openSide(market));
        assertEquals(List.of(PanelKind.MARKET_MAP, PanelKind.CHART, PanelKind.EVENT_CALENDAR), central(market));
        PanelConfiguration news = market.panels().stream().filter(panel -> panel.kind() == PanelKind.NEWS).findFirst().orElseThrow();
        assertEquals(StoryFilter.Scope.THIS, ((PanelSettings.NewsSettings) news.settings()).scope(), "those of the chart beside it");
        assertEquals(WorkspaceState.DEFAULT_GROUP, news.group());
        assertEquals("RIGHT_BOTTOM", news.placement());
    }

    @Test void analysisHasThePageAboutTheShareUnderItsCourseOfAYear() {
        WorkspaceConfiguration analysis = PerspectiveTemplates.byId("analysis").orElseThrow();
        assertEquals(Set.of(PanelKind.WATCHLIST, PanelKind.ASSISTANT, PanelKind.NEWS), openSide(analysis));
        assertEquals(List.of(PanelKind.CHART, PanelKind.STOCK_BRIEFING), central(analysis));
        assertEquals(ChartRange.ONE_YEAR, range(analysis));
    }

    @Test void planningLeadsFromTheScreenerOverTheStrategiesToThePlan() {
        WorkspaceConfiguration planning = PerspectiveTemplates.byId(PerspectiveTemplates.PLANNING_ID).orElseThrow();
        assertEquals("Handel planen", planning.name());
        assertEquals(Set.of(PanelKind.WATCHLIST, PanelKind.SCREENER), openSide(planning));
        assertEquals(List.of(PanelKind.STRATEGIES, PanelKind.CHART, PanelKind.TRADE_PLAN), central(planning));
        assertEquals(ChartRange.SIX_MONTHS, range(planning), "a trade is planned with more than today in sight");
    }

    /** Whatever is picked in the watchlist or the screener reaches the strategies and the plan as it does the chart. */
    @Test void aChoiceInAListReachesEveryWindowOfThePlanning() {
        AtomicReference<PerspectiveSet> saved = new AtomicReference<>(PerspectiveSet.empty());
        try (Perspectives perspectives = new Perspectives(store(saved))) {
            perspectives.load(new WorkspaceConfiguration.SelectionReference("DEMO1", "Demo AG", "DEMO1.X"));
            WorkspaceState state = perspectives.workspace(PerspectiveTemplates.PLANNING_ID).orElseThrow().state();
            for (PanelKind kind : List.of(PanelKind.STRATEGIES, PanelKind.CHART, PanelKind.TRADE_PLAN)) {
                assertTrue(state.panelOfKind(kind).orElseThrow().followsFocus(), kind.name());
            }
        }
    }

    @Test void tradingHasTheVenuesAndTheOrderBookBesideTheOrder() {
        WorkspaceConfiguration trading = PerspectiveTemplates.byId("trading").orElseThrow();
        assertEquals(Set.of(PanelKind.WATCHLIST, PanelKind.PORTFOLIO, PanelKind.ORDER), openSide(trading));
        assertEquals(List.of(PanelKind.CHART, PanelKind.EXCHANGES, PanelKind.DEPTH), central(trading));
    }

    @Test void worldPerspectiveGivesTheGlobeTheWholeCentre() {
        WorkspaceConfiguration world = PerspectiveTemplates.byId(PerspectiveTemplates.WORLD_ID).orElseThrow();
        assertEquals("Weltlage", world.name());
        assertEquals(Set.of(PanelKind.WATCHLIST, PanelKind.NEWS), openSide(world));
        assertEquals(List.of(PanelKind.WORLD), central(world));
        PanelConfiguration globe = world.panels().stream().filter(PanelConfiguration::inCenter).findFirst().orElseThrow();
        assertEquals(PanelBounds.share(0, 0, 1, 1), globe.bounds(), "all of it, but not maximized: a second window shares the room");
        assertNull(globe.group(), "the globe follows no instrument selection");
        assertFalse(PanelKind.WORLD.instrumentBound());
    }

    @Test void aPerspectiveNoLongerOfferedStaysWithWhoHasItAndKnowsItsOrder() {
        assertTrue(PerspectiveTemplates.all().stream().noneMatch(template -> template.id().equals(PerspectiveTemplates.VENUES_ID)));
        WorkspaceConfiguration single = PerspectiveTemplates.byId(PerspectiveTemplates.VENUES_ID).orElseThrow();
        AtomicReference<PerspectiveSet> saved = new AtomicReference<>(new PerspectiveSet(List.of(single), single.id()));
        try (Perspectives perspectives = new Perspectives(store(saved))) {
            perspectives.load(new WorkspaceConfiguration.SelectionReference("DEMO1", "Demo AG", "DEMO1.X"));
            WorkspaceConfiguration kept = perspective(perspectives, single.id());
            assertEquals("Einzelwert", kept.name());
            assertEquals(Set.of(PanelKind.WATCHLIST, PanelKind.NEWS), openSide(kept));
            assertEquals(List.of(PanelKind.CHART, PanelKind.EXCHANGES, PanelKind.TIME_AND_SALES), central(kept));
            perspectives.reset(single.id());
            assertEquals(List.of(PanelKind.CHART, PanelKind.EXCHANGES, PanelKind.TIME_AND_SALES), central(perspective(perspectives, single.id())));
        }
    }

    @Test void theFindersLookForProductsOnWhatTheChartShows() {
        WorkspaceConfiguration derivatives = PerspectiveTemplates.byId("derivatives").orElseThrow();
        assertEquals(List.of(PanelKind.CHART, PanelKind.WARRANTS, PanelKind.CERTIFICATES), central(derivatives));
        assertTrue(derivatives.panels().stream().filter(PanelConfiguration::inCenter)
                .allMatch(panel -> WorkspaceState.DEFAULT_GROUP.equals(panel.group())));
    }

    @Test void aFirstStartShowsTheGivenInstrumentInEveryPerspective() {
        var share = new WorkspaceConfiguration.SelectionReference("DEMO1", "Demo AG", "DEMO1.X");
        AtomicReference<PerspectiveSet> saved = new AtomicReference<>(PerspectiveSet.empty());
        try (Perspectives perspectives = new Perspectives(store(saved))) {
            perspectives.load(share);
            for (WorkspaceConfiguration opened : perspectives.perspectives()) {
                WorkspaceConfiguration template = PerspectiveTemplates.byId(opened.id()).orElseThrow();
                assertEquals(central(template), central(opened), opened.id() + ": no window is left out for want of an instrument");
                assertEquals(share, opened.selections().get(WorkspaceState.DEFAULT_GROUP), opened.id());
            }
            // A new perspective opens with it as well.
            String id = perspectives.create("Zweite Analyse", "analysis");
            assertEquals(List.of(PanelKind.CHART, PanelKind.STOCK_BRIEFING), central(WorkspaceConfiguration.capture(perspectives.workspace(id).orElseThrow().state())));
        }
    }

    @Test void aPerspectiveWithoutInstrumentGetsTheOneLookedAtLast() {
        var seen = new WorkspaceConfiguration.SelectionReference("DEMO2", "Demo Zwei", null);
        WorkspaceConfiguration active = new WorkspaceConfiguration("mine", "Meine", PerspectiveTemplates.defaultTools(),
                PerspectiveTemplates.panels(Set.of(PanelKind.WATCHLIST), List.of()), Map.of(WorkspaceState.FOCUS_GROUP, seen));
        WorkspaceConfiguration trading = PerspectiveTemplates.byId("trading").orElseThrow();
        AtomicReference<PerspectiveSet> saved = new AtomicReference<>(new PerspectiveSet(List.of(trading, active), "mine"));
        try (Perspectives perspectives = new Perspectives(store(saved))) {
            perspectives.load(StartInstrument.DAX);
            WorkspaceConfiguration opened = perspective(perspectives, "trading");
            assertEquals(seen, opened.selections().get(WorkspaceState.DEFAULT_GROUP), "not the first of the watchlist");
            assertEquals(central(trading), central(opened));
        }
    }

    @Test void aLayoutTheUserNeverTouchedIsRenewedOnceAndAChangedOneStays() {
        WorkspaceConfiguration venues = former("venues", "Handelsplatzvergleich", Set.of(PanelKind.SEARCH, PanelKind.ORDER, PanelKind.NEWS),
                at(PanelKind.QUOTE, 12, 12, 360, 220));
        WorkspaceConfiguration market = former("market", "Mein Markt", Set.of(PanelKind.WATCHLIST, PanelKind.INDICES, PanelKind.NEWS),
                at(PanelKind.QUOTE, 300, 40, 360, 220));
        AtomicReference<PerspectiveSet> saved = new AtomicReference<>(new PerspectiveSet(List.of(market, venues), "market"));
        try (Perspectives perspectives = new Perspectives(store(saved))) {
            perspectives.load(StartInstrument.DAX);
            WorkspaceConfiguration renewed = perspective(perspectives, "venues");
            assertEquals("Einzelwert", renewed.name());
            assertEquals(List.of(PanelKind.CHART, PanelKind.EXCHANGES, PanelKind.TIME_AND_SALES), central(renewed));
            WorkspaceConfiguration kept = perspective(perspectives, "market");
            assertEquals("Mein Markt", kept.name());
            assertEquals(List.of(PanelKind.QUOTE), central(kept), "its window was moved by the user");
            perspectives.close("market");
            perspectives.saveNow();
        }
        // From now on the old layout is the user's own choice, should it ever come back.
        saved.set(new PerspectiveSet(List.of(venues), "venues", saved.get().introduced()));
        try (Perspectives again = new Perspectives(store(saved))) {
            again.load(StartInstrument.DAX);
            assertEquals(List.of(PanelKind.QUOTE), central(perspective(again, "venues")));
        }
    }

    /** For a day the market overview came with news that stayed on "Wichtiges" whatever the chart beside them showed. */
    @Test void theNewsOfAStoredMarketOverviewGoAlongWithTheSecurityUnlessTheUserWantsItOtherwise() {
        PanelSettings came = new PanelSettings.NewsSettings(StoryFilter.Scope.IMPORTANT), along = new PanelSettings.NewsSettings(StoryFilter.Scope.THIS);
        PanelSettings chosen = new PanelSettings.NewsSettings(StoryFilter.Scope.MINE);
        List<String> known = new java.util.ArrayList<>(PerspectiveTemplates.all().stream().map(WorkspaceConfiguration::id).toList());
        known.add(FormerLayouts.DONE);
        AtomicReference<PerspectiveSet> saved = new AtomicReference<>(new PerspectiveSet(List.of(withNews("market", came), withNews("world", came)), "market", known));
        try (Perspectives perspectives = new Perspectives(store(saved))) {
            perspectives.load();
            assertEquals(along, news(perspective(perspectives, "market")));
            assertEquals(came, news(perspective(perspectives, "world")), "there the user has chosen it");
            perspectives.saveNow();
        }
        // From now on "Wichtiges" is the user's own choice.
        saved.set(new PerspectiveSet(List.of(withNews("market", came)), "market", saved.get().introduced()));
        try (Perspectives again = new Perspectives(store(saved))) {
            again.load();
            assertEquals(came, news(perspective(again, "market")));
        }
        saved.set(new PerspectiveSet(List.of(withNews("market", chosen)), "market", known));
        try (Perspectives other = new Perspectives(store(saved))) {
            other.load();
            assertEquals(chosen, news(perspective(other, "market")), "changed by the user before");
        }
    }

    private static WorkspaceConfiguration withNews(String id, PanelSettings settings) {
        WorkspaceConfiguration template = PerspectiveTemplates.byId(id).orElseThrow();
        return new WorkspaceConfiguration(id, template.name(), template.tools(), template.panels().stream()
                .map(panel -> panel.kind() == PanelKind.NEWS ? panel.withSettings(settings) : panel).toList(), Map.of());
    }

    private static PanelSettings news(WorkspaceConfiguration configuration) {
        return configuration.panels().stream().filter(panel -> panel.kind() == PanelKind.NEWS).findFirst().orElseThrow().settings();
    }

    /** The perspectives exactly as the program delivered them until December 2026. */
    @Test void allFormerPerspectivesAreRecognized() {
        PanelConfiguration chart = new PanelConfiguration(PanelKind.CHART, WorkspaceState.DEFAULT_GROUP, null, 0, 0);
        for (WorkspaceConfiguration former : List.of(
                former("market", "Marktüberblick", Set.of(PanelKind.WATCHLIST, PanelKind.INDICES, PanelKind.NEWS),
                        at(PanelKind.CHART, 12, 12, 760, 440), at(PanelKind.QUOTE, 12, 464, 360, 220)),
                former("analysis", "Analyse", Set.of(PanelKind.WATCHLIST, PanelKind.ASSISTANT, PanelKind.NEWS), chart,
                        new PanelConfiguration(PanelKind.CHART, WorkspaceState.DEFAULT_GROUP, PanelSettings.ChartSettings.defaults().withAnalysis(true), 1, 0)),
                former("trading", "Trading", Set.of(PanelKind.WATCHLIST, PanelKind.PORTFOLIO, PanelKind.ORDER, PanelKind.NEWS), chart,
                        new PanelConfiguration(PanelKind.QUOTE, WorkspaceState.DEFAULT_GROUP, null, 1, 0)),
                former("portfolio", "Depot", Set.of(PanelKind.WATCHLIST, PanelKind.NEWS),
                        new PanelConfiguration(PanelKind.PORTFOLIO, null, null, 0, 0), new PanelConfiguration(PanelKind.CHART, WorkspaceState.DEFAULT_GROUP, null, 1, 0)),
                former("venues", "Handelsplatzvergleich", Set.of(PanelKind.SEARCH, PanelKind.ORDER, PanelKind.NEWS),
                        at(PanelKind.QUOTE, 12, 12, 360, 220), at(PanelKind.CHART, 12, 244, 760, 440)),
                former("derivatives", "Derivate", Set.of(PanelKind.WATCHLIST, PanelKind.COMPANY),
                        at(PanelKind.CHART, 12, 12, 760, 280), at(PanelKind.WARRANTS, 12, 304, 760, 330),
                        new PanelConfiguration(PanelKind.CERTIFICATES, WorkspaceState.DEFAULT_GROUP, null, 2, 0)))) {
            assertTrue(FormerLayouts.untouched(former), former.id());
            WorkspaceConfiguration renewed = FormerLayouts.renewed(former);
            assertEquals(central(PerspectiveTemplates.byId(former.id()).orElseThrow()), central(renewed), former.id());
        }
    }

    @Test void whatCountsAsTouched() {
        Set<PanelKind> open = Set.of(PanelKind.WATCHLIST, PanelKind.PORTFOLIO, PanelKind.ORDER, PanelKind.NEWS);
        PanelConfiguration quote = new PanelConfiguration(PanelKind.QUOTE, WorkspaceState.DEFAULT_GROUP, null, 1, 0);
        assertTrue(FormerLayouts.untouched(former("trading", "Trading", open, quote)));
        assertTrue(FormerLayouts.untouched(former("trading", "Trading", open,
                new PanelConfiguration(PanelKind.QUOTE, WorkspaceState.DEFAULT_GROUP, null, 1, 0, PanelBounds.share(0, 0, 0.5, 0.5), false))),
                "a place the program found itself");
        assertFalse(FormerLayouts.untouched(former("trading", "Trading", open)), "the quote window was closed");
        assertFalse(FormerLayouts.untouched(former("trading", "Trading", open, quote, at(PanelKind.DEPTH, 0, 0, 300, 200))), "one was opened");
        assertFalse(FormerLayouts.untouched(former("trading", "Trading", Set.of(PanelKind.WATCHLIST), quote)), "side windows were closed");
        assertFalse(FormerLayouts.untouched(former("trading", "Trading", open, quote, new PanelConfiguration(PanelKind.CHART,
                WorkspaceState.DEFAULT_GROUP, PanelSettings.ChartSettings.defaults().withAnalysis(true), 0, 0))), "the chart was set up");
        assertFalse(FormerLayouts.untouched(former("eigene", "Eigene", open, quote)), "not one of ours");
    }

    private static WorkspaceConfiguration former(String id, String name, Set<PanelKind> open, PanelConfiguration... central) {
        return new WorkspaceConfiguration(id, name, PerspectiveTemplates.defaultTools(), PerspectiveTemplates.panels(open, List.of(central)), Map.of());
    }

    private static PanelConfiguration at(PanelKind kind, double x, double y, double width, double height) {
        return new PanelConfiguration(kind, WorkspaceState.DEFAULT_GROUP, null, 0, 0, new PanelBounds(x, y, width, height), false);
    }

    private static boolean openSlot(WorkspaceConfiguration configuration, String side) {
        return configuration.panels().stream().anyMatch(panel -> !panel.inCenter() && panel.open() && panel.placement().startsWith(side));
    }

    private static WorkspaceStore store(AtomicReference<PerspectiveSet> saved) {
        return new WorkspaceStore() {
            @Override public PerspectiveSet load() { return saved.get(); }
            @Override public void save(PerspectiveSet set) { saved.set(set); }
        };
    }

    @Test void freshProfileGetsTheTemplatesButStoredPerspectivesStayAsTheyAre() {
        AtomicReference<PerspectiveSet> saved = new AtomicReference<>(PerspectiveSet.empty());
        WorkspaceStore store = store(saved);
        try (Perspectives fresh = new Perspectives(store)) {
            fresh.load();
            assertEquals(List.of("today", "market", "world", "analysis", "planning", "derivatives", "trading", "portfolio"), fresh.ids());
            assertEquals(PerspectiveTemplates.TODAY_ID, fresh.activeId(), "a new installation starts with the day on one page");
        }

        // An existing user's "market" from before: only the watchlist open, no quote panel.
        WorkspaceConfiguration oldMarket = new WorkspaceConfiguration("market", "Mein Markt", PerspectiveTemplates.defaultTools(),
                PerspectiveTemplates.panels(Set.of(PanelKind.WATCHLIST),
                        List.of(new PanelConfiguration(PanelKind.CHART, WorkspaceState.DEFAULT_GROUP, null, 0, 0))), Map.of());
        saved.set(new PerspectiveSet(List.of(oldMarket), "market"));
        try (Perspectives existing = new Perspectives(store)) {
            existing.load();
            assertEquals(List.of("today", "market", "planning"), existing.ids(), "none of the first templates is added to a stored set, only what is new since then");
            assertEquals(PerspectiveTemplates.TODAY_ID, existing.activeId(), "and the first of that is shown once");
            WorkspaceConfiguration loaded = perspective(existing, "market");
            assertEquals("Mein Markt", loaded.name());
            assertEquals(Set.of(PanelKind.WATCHLIST), openSide(loaded));
            assertEquals(List.of(), central(loaded), "a chart without an instrument is not opened again");
        }
    }

    @Test void aTemplateTheUserHasNotMetIsOpenedOnceAtItsPlace() {
        AtomicReference<PerspectiveSet> saved = new AtomicReference<>();
        WorkspaceStore store = store(saved);
        WorkspaceConfiguration market = PerspectiveTemplates.byId("market").orElseThrow();
        WorkspaceConfiguration own = PerspectiveTemplates.blank("mine", "Meine");
        WorkspaceConfiguration portfolio = PerspectiveTemplates.byId("portfolio").orElseThrow();
        // This user has had every template but "trading" and "world"; the others were closed on purpose.
        saved.set(new PerspectiveSet(List.of(own, market, portfolio), "mine", List.of("market", "analysis", "planning", "portfolio", "venues",
                "derivatives", "from-a-newer-version")));
        try (Perspectives perspectives = new Perspectives(store)) {
            perspectives.load();
            assertEquals(List.of("today", "mine", "market", "world", "trading", "portfolio"), perspectives.ids(), "behind the nearest one that comes before it");
            assertFalse(perspectives.activeId().equals("mine"), "what is new is shown once");
            perspectives.close("trading");
            perspectives.activate("mine");
            perspectives.saveNow();
        }
        assertTrue(saved.get().introduced().contains("from-a-newer-version"), "what this version does not know stays recorded");
        try (Perspectives again = new Perspectives(store)) {
            again.load();
            assertEquals("mine", again.activeId(), "from the second start on the last perspective is back");
            assertFalse(again.ids().contains("trading"), "a closed perspective is not brought back");
        }
    }

    /** The tabs of a user from before the planning came: it stands beside the analysis, and nothing else moves or changes. */
    @Test void planningIsAddedBesideTheAnalysisAndTheOtherTabsStayAsTheyAre() {
        AtomicReference<PerspectiveSet> saved = new AtomicReference<>();
        List<String> order = List.of("today", "market", "analysis", "trading", "portfolio", "venues", "derivatives", "world");
        List<WorkspaceConfiguration> tabs = order.stream().map(id -> new WorkspaceConfiguration(id, "Mein " + id, PerspectiveTemplates.defaultTools(),
                PerspectiveTemplates.panels(Set.of(PanelKind.WATCHLIST), List.of(at(PanelKind.QUOTE, 10, 10, 300, 200))), Map.of())).toList();
        List<String> known = new java.util.ArrayList<>(order);
        known.add(FormerLayouts.DONE);
        saved.set(new PerspectiveSet(tabs, "trading", known));
        try (Perspectives perspectives = new Perspectives(store(saved))) {
            perspectives.load(StartInstrument.DAX);
            assertEquals(List.of("today", "market", "analysis", "planning", "trading", "portfolio", "venues", "derivatives", "world"), perspectives.ids());
            assertEquals("planning", perspectives.activeId(), "what is new is shown once");
            for (String id : order) {
                assertEquals("Mein " + id, perspective(perspectives, id).name());
                assertEquals(List.of(PanelKind.QUOTE), central(perspective(perspectives, id)), id);
            }
        }
    }

    @Test void aSetFromBeforeTheRecordKnowsTheFirstTemplates() {
        PerspectiveSet old = new PerspectiveSet(List.of(PerspectiveTemplates.blank("mine", "Meine")), "mine");
        assertEquals(List.of("market", "analysis", "trading", "portfolio", "venues", "derivatives", "world"), old.introduced());
        assertEquals(List.of(), PerspectiveSet.empty().introduced(), "a new installation has met none");
    }

    @Test void theStartPageHasTheWholeAreaToItself() {
        WorkspaceConfiguration today = PerspectiveTemplates.all().getFirst();
        assertEquals("Heute", today.name());
        assertEquals(Set.of(), openSide(today));
        assertEquals(List.of(PanelKind.TODAY), central(today));
        PanelConfiguration page = today.panels().stream().filter(PanelConfiguration::inCenter).findFirst().orElseThrow();
        assertEquals(PanelBounds.share(0, 0, 1, 1), page.bounds(), "all of it, but not maximized: a second window shares the room");
        assertNull(page.group(), "the page follows no instrument selection");
    }

    private static ChartRange range(WorkspaceConfiguration configuration) {
        return configuration.panels().stream().filter(panel -> panel.kind() == PanelKind.CHART)
                .map(panel -> ((PanelSettings.ChartSettings) panel.settings()).range()).findFirst().orElseThrow();
    }

    /** What the user sees at once: the windows of the middle and the open ones at the sides. */
    private static Set<PanelKind> onScreen(WorkspaceConfiguration configuration) {
        Set<PanelKind> result = openSide(configuration);
        result.addAll(central(configuration));
        return result;
    }

    private static WorkspaceConfiguration perspective(Perspectives perspectives, String id) {
        return perspectives.perspectives().stream().filter(configuration -> configuration.id().equals(id)).findFirst().orElseThrow();
    }

    private static Set<PanelKind> openSide(WorkspaceConfiguration configuration) {
        Set<PanelKind> result = new HashSet<>();
        for (PanelConfiguration panel : configuration.panels()) if (!panel.inCenter() && panel.open()) result.add(panel.kind());
        return result;
    }

    private static List<PanelKind> central(WorkspaceConfiguration configuration) {
        return configuration.panels().stream().filter(PanelConfiguration::inCenter).map(PanelConfiguration::kind).toList();
    }
}
