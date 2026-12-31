package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.news.story.StoryFilter;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.PanelConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * What stored perspectives still hold of earlier versions.
 *
 * <p>The built-in ones were laid out in fixed pixels once. One that its user never touched gets the present layout;
 * as soon as a window was opened, closed, moved or set up in it, it stays. "Analysten" and "Kennzahlen-Chart"
 * were windows beside "Unternehmen" before they became tabs of it. And for a day the market overview came with news
 * that did not go along with the chart beside them.
 */
final class FormerLayouts {
    /** Recorded among the introduced templates once this was done. */
    static final String DONE = "layout-in-shares";
    /** The same for the news of the market overview. */
    static final String NEWS_GO_ALONG = "market-news-go-along";

    private record Former(Set<PanelKind> open, List<PanelConfiguration> central) { }

    private static final Map<String, Former> FORMER = Map.of(
            "market", new Former(Set.of(PanelKind.WATCHLIST, PanelKind.INDICES, PanelKind.NEWS),
                    List.of(at(PanelKind.CHART, 12, 12, 760, 440), at(PanelKind.QUOTE, 12, 464, 360, 220))),
            "analysis", new Former(Set.of(PanelKind.WATCHLIST, PanelKind.ASSISTANT, PanelKind.NEWS),
                    List.of(unplaced(PanelKind.CHART), new PanelConfiguration(PanelKind.CHART, WorkspaceState.DEFAULT_GROUP,
                            PanelSettings.ChartSettings.defaults().withAnalysis(true), 1, 0))),
            "trading", new Former(Set.of(PanelKind.WATCHLIST, PanelKind.PORTFOLIO, PanelKind.ORDER, PanelKind.NEWS),
                    List.of(unplaced(PanelKind.CHART), unplaced(PanelKind.QUOTE))),
            "portfolio", new Former(Set.of(PanelKind.WATCHLIST, PanelKind.NEWS),
                    List.of(unplaced(PanelKind.PORTFOLIO), unplaced(PanelKind.CHART))),
            "venues", new Former(Set.of(PanelKind.SEARCH, PanelKind.ORDER, PanelKind.NEWS),
                    List.of(at(PanelKind.QUOTE, 12, 12, 360, 220), at(PanelKind.CHART, 12, 244, 760, 440))),
            "derivatives", new Former(Set.of(PanelKind.WATCHLIST, PanelKind.COMPANY),
                    List.of(at(PanelKind.CHART, 12, 12, 760, 280), at(PanelKind.WARRANTS, 12, 304, 760, 330),
                            unplaced(PanelKind.CERTIFICATES))));

    private FormerLayouts() {
    }

    /** The present template under the user's name and instrument, or the perspective as it is when it was changed. */
    static WorkspaceConfiguration renewed(WorkspaceConfiguration stored) {
        if (!untouched(stored)) return stored;
        WorkspaceConfiguration template = PerspectiveTemplates.byId(stored.id()).orElseThrow();
        // A name of the user's own stays; the one this perspective came with goes along with its layout.
        String name = stored.name().equals("Handelsplatzvergleich") ? template.name() : stored.name();
        WorkspaceConfiguration renewed = new WorkspaceConfiguration(stored.id(), name, template.tools(), template.panels(),
                template.selections());
        return StartInstrument.of(stored).map(kept -> StartInstrument.in(renewed, kept)).orElse(renewed);
    }

    /** The market overview with news that go along with the security, if they still stand on what they came with. */
    static WorkspaceConfiguration goingAlong(WorkspaceConfiguration stored) {
        if (!stored.id().equals("market")) return stored;
        PanelSettings came = new PanelSettings.NewsSettings(StoryFilter.Scope.IMPORTANT);
        return new WorkspaceConfiguration(stored.id(), stored.name(), stored.tools(), stored.panels().stream()
                .map(panel -> !panel.inCenter() && panel.settings().equals(came) ? panel.withSettings(came.turnedToInstrument()) : panel).toList(),
                stored.selections(), stored.scopes());
    }

    /**
     * The perspective with every former window as the tab it is now, at its place. Side windows that followed the
     * focus together stood behind one another; of these only what was open stays, since the others would be the
     * same window once more.
     */
    static WorkspaceConfiguration joined(WorkspaceConfiguration stored) {
        if (stored.panels().stream().noneMatch(FormerLayouts::tab)) return stored;
        List<PanelConfiguration> beside = stored.panels().stream().filter(FormerLayouts::beside).toList();
        List<PanelConfiguration> kept = beside.stream().filter(PanelConfiguration::open).toList();
        if (kept.isEmpty() && !beside.isEmpty()) {
            kept = List.of(beside.stream().filter(panel -> !tab(panel)).findFirst().orElse(beside.get(0)));
        }
        List<PanelConfiguration> panels = new ArrayList<>();
        for (PanelConfiguration panel : stored.panels()) {
            if (beside.contains(panel) && !kept.contains(panel)) continue;
            panels.add(!tab(panel) ? panel : new PanelConfiguration(panel.kind().window(), panel.group(), PanelSettings.defaultsFor(panel.kind()),
                    panel.row(), panel.column(), panel.bounds(), panel.maximized(), panel.placement(), panel.open(), panel.minimized(), panel.selection()));
        }
        return new WorkspaceConfiguration(stored.id(), stored.name(), stored.tools(), panels, stored.selections());
    }

    private static boolean tab(PanelConfiguration panel) {
        return panel.kind() != panel.kind().window();
    }

    /** A side window about the company that shows whatever is in focus. */
    private static boolean beside(PanelConfiguration panel) {
        return panel.kind().window() == PanelKind.COMPANY && !panel.inCenter() && WorkspaceState.FOCUS_GROUP.equals(Perspectives.loadedGroup(panel));
    }

    static boolean untouched(WorkspaceConfiguration stored) {
        Former former = FORMER.get(stored.id());
        if (former == null) return false;
        Set<PanelKind> open = stored.panels().stream().filter(panel -> !panel.inCenter() && panel.open())
                .map(PanelConfiguration::kind).collect(Collectors.toSet());
        if (!open.equals(former.open)) return false;
        List<PanelConfiguration> expected = new ArrayList<>(former.central);
        for (PanelConfiguration panel : stored.panels()) {
            if (!panel.inCenter()) {
                if (!Objects.equals(panel.placement(), PerspectiveTemplates.defaultPlacement(panel.kind()).orElse(null))) return false;
                continue;
            }
            PanelConfiguration match = expected.stream().filter(former1 -> same(former1, panel)).findFirst().orElse(null);
            if (match == null) return false;
            expected.remove(match);
        }
        // A chart without an instrument was never opened again, so its absence is not the user's doing.
        return expected.stream().allMatch(missing -> missing.kind() == PanelKind.CHART);
    }

    private static boolean same(PanelConfiguration former, PanelConfiguration panel) {
        if (former.kind() != panel.kind() || !former.settings().equals(panel.settings())) return false;
        // Not the group: how windows are linked changed over time without the user's doing. An instrument of its own is.
        if (panel.maximized() || panel.minimized() || panel.undocked() || panel.selection() != null || PanelConfiguration.PINNED.equals(panel.group())) return false;
        PanelBounds now = panel.bounds(), then = former.bounds();
        if (now == null || now.shared()) return true;
        return then != null && now.x() == then.x() && now.y() == then.y() && now.width() == then.width() && now.height() == then.height();
    }

    private static PanelConfiguration at(PanelKind kind, double x, double y, double width, double height) {
        return new PanelConfiguration(kind, WorkspaceState.DEFAULT_GROUP, null, 0, 0, new PanelBounds(x, y, width, height), false);
    }

    private static PanelConfiguration unplaced(PanelKind kind) {
        return new PanelConfiguration(kind, kind.instrumentBound() ? WorkspaceState.DEFAULT_GROUP : null, null, 0, 0);
    }
}
