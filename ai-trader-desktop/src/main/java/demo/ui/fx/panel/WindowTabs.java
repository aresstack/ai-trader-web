package demo.ui.fx.panel;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.PanelTab;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentCode;
import com.aresstack.aitrader.domain.product.ProductLink;
import demo.ui.fx.ui.TabRow;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * The tabs of a window that has some ({@code PanelKind.tabbed}): what each is called, the chain before its name, and what
 * a click on it, on its cross and on the plus does. The window puts {@link #row} where it wants the tabs and closes this
 * with itself. What the tab in front shows it hears like every window, through
 * {@link WorkspacePanel#selectionChanged}; which tab that is says {@link PanelState#tab()}.
 */
public final class WindowTabs implements AutoCloseable {
    private final FxWorkspace workspace;
    private final String panelId;
    private final ProductLinks links;
    private final UnaryOperator<Instrument> known;
    private final TabRow row = new TabRow("Reiter");
    private final Map<String, TabChain> chains = new HashMap<>();
    /** What the tabs show, to know whom a link that was found out concerns. */
    private final List<Instrument> shown = new ArrayList<>();
    private final Subscription changes, answers;

    public WindowTabs(String panelId, FxWorkspace workspace, DesktopContext context) {
        this.panelId = panelId;
        this.workspace = workspace;
        links = context.research().findOr(ProductLinks.class, ProductLinks.none());
        known = context.overview() == null ? UnaryOperator.identity() : context.overview()::asKnown;
        row.setOnShow(id -> workspace.execute(new WorkspaceCommand.ShowTab(panelId, id)))
                .setOnClose(id -> workspace.execute(new WorkspaceCommand.CloseTab(panelId, id)))
                .setOnNew(() -> workspace.execute(new WorkspaceCommand.OpenTab(panelId)))
                .setMore(id -> chains.get(id).menuItems());
        changes = workspace.onEvent(event -> refresh());
        answers = links.onChange(link -> Platform.runLater(() -> learnt(link)));
        refresh();
    }

    public TabRow row() {
        return row;
    }

    private void refresh() {
        PanelState window = workspace.state().panel(panelId).orElse(null);
        if (window == null || window.tabs().isEmpty()) return;
        List<TabRow.Tab> tabs = new ArrayList<>();
        shown.clear();
        for (PanelTab tab : window.tabs()) {
            Optional<Instrument> instrument = workspace.instrumentOf(panelId, tab.id());
            instrument.ifPresent(shown::add);
            // One about a warrant is called like the share the warrant is on, as is the list in it.
            Optional<Instrument> subject = instrument.map(links::subject).map(known);
            TabChain chain = chains.computeIfAbsent(tab.id(), id -> new TabChain(workspace, panelId, id, known));
            chain.show(tab, instrument);
            tabs.add(new TabRow.Tab(tab.id(), subject.map(Instrument::name).orElse(""), subject.map(InstrumentCode::of).orElse(""), chain));
        }
        chains.keySet().retainAll(window.tabs().stream().map(PanelTab::id).toList());
        if (!tabs.equals(row.tabs()) || !window.tab().equals(row.front())) row.show(tabs, window.tab());
    }

    /** What moves a product has become known. */
    private void learnt(ProductLink link) {
        if (shown.stream().anyMatch(link.instrument()::sameAs)) refresh();
    }

    @Override public void close() {
        changes.close();
        answers.close();
    }
}
