package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.port.WorkspaceStore;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.PanelConfiguration;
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

    @Test void marketOverviewShowsIndexWatchlistsCatalogAndQuote() {
        WorkspaceConfiguration market = PerspectiveTemplates.byId("market").orElseThrow();
        assertEquals(Set.of(PanelKind.WATCHLIST, PanelKind.INDICES, PanelKind.NEWS), openSide(market));
        assertEquals(List.of(PanelKind.CHART, PanelKind.QUOTE), central(market));
    }

    @Test void worldPerspectiveGivesTheGlobeTheWholeCentre() {
        WorkspaceConfiguration world = PerspectiveTemplates.byId(PerspectiveTemplates.WORLD_ID).orElseThrow();
        assertEquals("Weltlage", world.name());
        assertEquals(Set.of(PanelKind.WATCHLIST, PanelKind.NEWS), openSide(world));
        assertEquals(List.of(PanelKind.WORLD), central(world));
        PanelConfiguration globe = world.panels().stream().filter(PanelConfiguration::inCenter).findFirst().orElseThrow();
        assertTrue(globe.maximized(), "the globe is the stage, not one window among others");
        assertNull(globe.group(), "the globe follows no instrument selection");
        assertFalse(PanelKind.WORLD.instrumentBound());
    }

    @Test void venueComparisonStartsWithSearchQuoteOrderAndChart() {
        WorkspaceConfiguration venues = PerspectiveTemplates.byId(PerspectiveTemplates.VENUES_ID).orElseThrow();
        assertEquals("Handelsplatzvergleich", venues.name());
        assertEquals(Set.of(PanelKind.SEARCH, PanelKind.ORDER, PanelKind.NEWS), openSide(venues));
        assertEquals(List.of(PanelKind.QUOTE, PanelKind.CHART), central(venues));
        assertTrue(venues.panels().stream().filter(panel -> panel.kind() == PanelKind.QUOTE || panel.kind() == PanelKind.CHART)
                .allMatch(panel -> WorkspaceState.DEFAULT_GROUP.equals(panel.group())), "quote and chart follow one selection");
    }

    @Test void freshProfileGetsTheTemplatesButStoredPerspectivesStayAsTheyAre() {
        AtomicReference<PerspectiveSet> saved = new AtomicReference<>(PerspectiveSet.empty());
        WorkspaceStore store = new WorkspaceStore() {
            @Override public PerspectiveSet load() { return saved.get(); }
            @Override public void save(PerspectiveSet set) { saved.set(set); }
        };
        try (Perspectives fresh = new Perspectives(store)) {
            fresh.load();
            assertEquals(List.of("market", "analysis", "trading", "portfolio", "venues", "derivatives", "world"), fresh.ids());
            assertEquals("market", fresh.activeId());
        }

        // An existing user's "market" from before: only the watchlist open, no quote panel.
        WorkspaceConfiguration oldMarket = new WorkspaceConfiguration("market", "Mein Markt", PerspectiveTemplates.defaultTools(),
                PerspectiveTemplates.panels(Set.of(PanelKind.WATCHLIST),
                        List.of(new PanelConfiguration(PanelKind.CHART, WorkspaceState.DEFAULT_GROUP, null, 0, 0))), Map.of());
        saved.set(new PerspectiveSet(List.of(oldMarket), "market"));
        try (Perspectives existing = new Perspectives(store)) {
            existing.load();
            assertEquals(List.of("market"), existing.ids(), "no template is added to a stored set");
            WorkspaceConfiguration loaded = existing.perspectives().get(0);
            assertEquals("Mein Markt", loaded.name());
            assertEquals(Set.of(PanelKind.WATCHLIST), openSide(loaded));
            assertEquals(List.of(), central(loaded), "a chart without an instrument is not opened again");
        }
    }

    @Test void aTemplateTheUserHasNotMetIsOpenedOnceAtItsPlace() {
        AtomicReference<PerspectiveSet> saved = new AtomicReference<>();
        WorkspaceStore store = new WorkspaceStore() {
            @Override public PerspectiveSet load() { return saved.get(); }
            @Override public void save(PerspectiveSet set) { saved.set(set); }
        };
        WorkspaceConfiguration market = PerspectiveTemplates.byId("market").orElseThrow();
        WorkspaceConfiguration own = PerspectiveTemplates.blank("mine", "Meine");
        WorkspaceConfiguration portfolio = PerspectiveTemplates.byId("portfolio").orElseThrow();
        // This user has had every template but "trading" and "world"; the others were closed on purpose.
        saved.set(new PerspectiveSet(List.of(own, market, portfolio), "mine", List.of("market", "analysis", "portfolio", "venues", "derivatives",
                "from-a-newer-version")));
        try (Perspectives perspectives = new Perspectives(store)) {
            perspectives.load();
            assertEquals(List.of("mine", "market", "trading", "portfolio", "world"), perspectives.ids().stream()
                    .filter(id -> !id.equals("today")).toList(), "behind the templates that stand before it");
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

    @Test void aSetFromBeforeTheRecordKnowsTheFirstTemplates() {
        PerspectiveSet old = new PerspectiveSet(List.of(PerspectiveTemplates.blank("mine", "Meine")), "mine");
        assertEquals(List.of("market", "analysis", "trading", "portfolio", "venues", "derivatives", "world"), old.introduced());
        assertEquals(List.of(), PerspectiveSet.empty().introduced(), "a new installation has met none");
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
