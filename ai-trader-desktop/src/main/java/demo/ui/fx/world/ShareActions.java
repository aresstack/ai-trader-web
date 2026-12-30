package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.stage.WindowEvent;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * From a share an event reaches into the rest of the program: its chart, its overview, and everything the other features
 * offer for a security, such as the watchlist, alarms, trade ideas and the advisor.
 */
final class ShareActions {
    private final WorldDesk desk;
    private final DesktopContext context;
    private final FxWorkspace workspace;

    /** @param workspace the perspective the window stands in; null leaves nothing to open */
    ShareActions(WorldDesk desk, DesktopContext context, FxWorkspace workspace) {
        this.desk = desk;
        this.context = context;
        this.workspace = workspace;
    }

    void chart(Company share) {
        open(PanelKind.CHART, share);
    }

    void chart(Instrument share) {
        if (workspace != null) workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, share, null));
    }

    private void open(PanelKind kind, Company share) {
        if (workspace == null) return;
        desk.find(share, instrument -> workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(kind, instrument, null)));
    }

    /** Fills a menu anew each time it opens, for the share that is chosen then. */
    void attach(ContextMenu menu, Supplier<Optional<Company>> share, Node owner) {
        // An empty menu would not open at all, so there would be nothing to fill.
        menu.getItems().setAll(new MenuItem("Chart öffnen"));
        // The own entries are put in first; the shared ones are added behind them.
        menu.addEventHandler(WindowEvent.WINDOW_SHOWING, event -> share.get().ifPresent(company -> menu.getItems().setAll(own(company))));
        if (context != null) InstrumentActions.attach(context.research(), menu, () -> share.get().map(company -> target(company, owner)));
    }

    /** Opens the same menu below a button. */
    void menu(Company share, Node at) {
        ContextMenu menu = new ContextMenu();
        menu.getItems().addAll(own(share));
        if (context != null) {
            List<MenuItem> more = context.research().find(InstrumentActions.class).map(actions -> actions.items(target(share, at))).orElse(List.of());
            if (!more.isEmpty()) menu.getItems().add(new SeparatorMenuItem());
            menu.getItems().addAll(more);
        }
        menu.setAutoHide(true);
        Bounds place = at.localToScreen(at.getBoundsInLocal());
        if (place != null) menu.show(at, place.getMinX(), place.getMaxY() + 2);
    }

    private InstrumentActions.Target target(Company share, Node owner) {
        return new InstrumentActions.Target(desk.instrument(share), null, null, PanelKind.WORLD, owner);
    }

    private List<MenuItem> own(Company share) {
        return List.of(item("Chart öffnen", () -> open(PanelKind.CHART, share)),
                item(PanelKind.STOCK_BRIEFING.label() + " öffnen", () -> open(PanelKind.STOCK_BRIEFING, share)));
    }

    private static MenuItem item(String text, Runnable run) {
        MenuItem item = new MenuItem(text);
        item.setMnemonicParsing(false);
        item.setOnAction(event -> run.run());
        return item;
    }
}
