package demo.ui.fx.panel;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.MarketScope;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.ui.TabStrip;
import demo.ui.fx.ui.WindowTitle;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.InvalidationListener;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.collections.ObservableMap;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;

import java.util.List;

/**
 * What every window with a list has in common (watchlist, depot, screener, market overview, globe …): the chain in
 * its title and, where the list can be narrowed to a place or a line of business, what it is narrowed to
 * ({@link ListTitle}). Everything else is the wrapped panel's own.
 */
final class ListPanelFrame implements WorkspacePanel {
    private final WorkspacePanel panel;
    private final ListTitle lead;
    /** What the list is narrowed to and the window's name, as one text. */
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper();
    private final InvalidationListener renamed = observable -> name();

    ListPanelFrame(WorkspacePanel panel, PanelState state, MarketOverview overview, FxWorkspace workspace) {
        this.panel = panel;
        lead = new ListTitle(new WindowChain(state, workspace, overview::asKnown), new ScopeChips(state, workspace, panel.outOfScope()));
        panel.title().addListener(renamed);
        lead.chips().text().addListener(renamed);
        name();
    }

    private void name() {
        title.set(WindowTitle.text(lead.chips().text().get(), panel.title().getValue()));
    }

    WorkspacePanel wrapped() {
        return panel;
    }

    ListTitle lead() {
        return lead;
    }

    @Override public Node titleLead() {
        return lead;
    }

    @Override public ObservableValue<String> titleName() {
        return panel.title();
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public void apply(PanelState state) {
        lead.apply(state);
        panel.apply(state);
    }

    @Override public void scopeChanged(MarketScope scope) {
        panel.scopeChanged(scope);
        lead.chips().show(scope);
    }

    @Override public Node node() {
        return panel.node();
    }

    @Override public List<MenuItem> options() {
        return panel.options();
    }

    @Override public List<Node> headerControls() {
        return panel.headerControls();
    }

    @Override public Node headerCentre() {
        return panel.headerCentre();
    }

    @Override public Presentable presentable() {
        return panel.presentable();
    }

    @Override public List<Node> titleControls() {
        return panel.titleControls();
    }

    @Override public Node titleCard() {
        return panel.titleCard();
    }

    @Override public void refresh() {
        panel.refresh();
    }

    @Override public void opened() {
        panel.opened();
    }

    @Override public boolean needsInstrument() {
        return panel.needsInstrument();
    }

    @Override public boolean asksForInstrument() {
        return panel.asksForInstrument();
    }

    @Override public boolean showsLastState() {
        return panel.showsLastState();
    }

    @Override public void selectionChanged(Selection selection) {
        panel.selectionChanged(selection);
    }

    @Override public ObservableMap<MarketScope.Part, String> outOfScope() {
        return panel.outOfScope();
    }

    @Override public TabStrip tabStrip() {
        return panel.tabStrip();
    }

    @Override public Luggage leave(String tab) {
        return panel.leave(tab);
    }

    @Override public void enter(String tab, Luggage brought) {
        panel.enter(tab, brought);
    }

    @Override public ObservableValue<Boolean> aboutInstrument() {
        return panel.aboutInstrument();
    }

    @Override public void close() {
        panel.title().removeListener(renamed);
        lead.close();
        panel.close();
    }
}
