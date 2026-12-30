package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.PanelConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The built-in perspectives as they were laid out before, in fixed pixels. One that its user never touched
 * gets the present layout once; as soon as a window was opened, closed, moved or set up in it, it stays.
 */
final class FormerLayouts {
    /** Recorded among the introduced templates once this was done. */
    static final String DONE = "layout-in-shares";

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
        if (panel.maximized() || panel.minimized() || panel.selection() != null || PanelConfiguration.PINNED.equals(panel.group())) return false;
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
