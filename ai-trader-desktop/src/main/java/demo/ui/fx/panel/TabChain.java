package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.PanelTab;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.control.MenuItem;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * The chain before the name of a tab, see {@link WindowTabs}. One click crosses it out and the tab stays as it is, the
 * next one links it again; the colours are in the menu of the tab. The chain of the tab in front is that of the window.
 */
final class TabChain extends Chain {
    private static final String GROUPS = " · Rechtsklick: Gruppen";

    private final String panelId, tabId;
    /** What the tab shows, by its name. */
    private String shown = "";

    TabChain(FxWorkspace workspace, String panelId, String tabId, UnaryOperator<Instrument> known) {
        super(workspace, known);
        this.panelId = panelId;
        this.tabId = tabId;
        setId("tab-link-" + tabId);
        reduce();
        AdvisorMay.choose(this, this::menuItems).setOnAction(event -> link(linked() ? null : WorkspaceState.FOCUS_GROUP));
    }

    /** @param instrument what the tab shows, or waits for */
    void show(PanelTab tab, Optional<Instrument> instrument) {
        shown = name(instrument);
        setAccessibleText(shown.isEmpty() ? "Verknüpfung des Reiters" : "Verknüpfung von " + shown);
        wear(tab.group());
    }

    @Override String explanation() {
        if (!linked()) return UNLINKED + ": behält sein eigenes Wertpapier\nKlick: wieder verknüpfen" + GROUPS;
        return colour().map(colour -> GROUP + colour.label() + ": zeigt dasselbe Wertpapier wie alle Fenster dieser Farbe").orElse(FOLLOW)
                + "\nKlick: Reiter festhalten" + GROUPS;
    }

    @Override List<MenuItem> menuItems() {
        List<MenuItem> items = links(FOLLOW, colour -> wears(colour) ? shown : name(workspace.instrumentOf(colour, PanelState.place(panelId, tabId))));
        items.add(unlinked(shown, !linked(), () -> link(null)));
        return items;
    }

    @Override void link(String group) {
        workspace.execute(new WorkspaceCommand.LinkTab(panelId, tabId, group));
    }
}
