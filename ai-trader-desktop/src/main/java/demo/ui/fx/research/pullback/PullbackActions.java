package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackStock;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.ui.MenuDividers;
import demo.ui.fx.ui.MenuTips;
import demo.ui.fx.workspace.ActiveDesk;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * What one can do with a fallen stock from here: find a warrant for it, look at it in another window, keep it in the
 * watchlist, and everything other features offer for a security. And the way back: "Warum gefallen?" at every security.
 */
final class PullbackActions {
    /** Among the entries that look at a security, see {@link InstrumentActions#register}. */
    private static final int ORDER = 450;
    private static final String ID = "pullback";

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final String panel;

    /** @param panel the id of the window this belongs to */
    PullbackActions(DesktopContext context, FxWorkspace workspace, String panel) {
        this.context = context;
        this.workspace = workspace;
        this.panel = panel;
    }

    /** "Warum gefallen?" in the right-click menu of every security; a warrant leads to its share. */
    static void register(PullbackDesk desk, ResearchServices services) {
        services.find(InstrumentActions.class).ifPresent(actions -> actions.register(ID, ORDER, target -> {
            Instrument subject = services.findOr(ProductLinks.class, ProductLinks.none()).subject(target.instrument());
            if (target.from() == PanelKind.PULLBACKS || subject.isIndex()) return List.of();
            MenuItem why = new MenuItem("Warum gefallen?");
            why.setId("pullback-why");
            why.setOnAction(event -> {
                desk.ask(target.instrument());
                services.find(ActiveDesk.class).ifPresent(front -> front.get().execute(WorkspaceCommand.OpenPanel.of(PanelKind.PULLBACKS)));
            });
            return List.of(MenuTips.tip(why, "Wie weit die Aktie gefallen ist, der Grund dafür mit Quelle, und was nach ähnlichen Rückgängen meist kam"));
        }));
    }

    /** @param price the price under the pointer, e.g. in the chart; null anywhere else */
    List<MenuItem> items(PullbackStock stock, BigDecimal price, Node owner) {
        Instrument instrument = stock.instrument();
        List<MenuItem> items = new ArrayList<>();
        items.add(item("Optionsscheine suchen", () -> open(PanelKind.WARRANTS, stock)));
        items.add(item("Chart", () -> open(PanelKind.CHART, stock)));
        items.add(item("Aktienüberblick", () -> open(PanelKind.STOCK_BRIEFING, stock)));
        items.add(item("Nachrichten", () -> open(PanelKind.NEWS, stock)));
        watchlist(instrument, stock.listing()).ifPresent(items::add);
        items.add(new SeparatorMenuItem());
        InstrumentActions.Target target = new InstrumentActions.Target(instrument, stock.listing(), price, PanelKind.PULLBACKS, owner);
        context.research().find(InstrumentActions.class).ifPresent(actions -> items.addAll(actions.items(target)));
        return MenuDividers.tidy(items);
    }

    /** What other features offer for a product that was found for the stock. */
    List<MenuItem> items(Instrument product, Node owner) {
        List<MenuItem> items = new ArrayList<>();
        items.add(item("Chart", () -> open(PanelKind.CHART, product)));
        items.add(new SeparatorMenuItem());
        InstrumentActions.Target target = new InstrumentActions.Target(product, null, null, PanelKind.PULLBACKS, owner);
        context.research().find(InstrumentActions.class).ifPresent(actions -> items.addAll(actions.items(target)));
        return MenuDividers.tidy(items);
    }

    void open(PanelKind kind, PullbackStock stock) {
        if (workspace != null) workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(kind, stock.instrument(), stock.listing()));
    }

    void open(PanelKind kind, Instrument instrument) {
        if (workspace != null) workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(kind, instrument, null));
    }

    void chart(Pullback row) {
        open(PanelKind.CHART, row.stock());
    }

    /** The windows that follow the selection show this stock too. */
    void follow(PullbackStock stock) {
        if (workspace != null) workspace.execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, stock.instrument(), stock.listing()).from(panel));
    }

    private Optional<MenuItem> watchlist(Instrument instrument, Listing listing) {
        List<Watchlist> lists = context.watchlists() == null ? List.of() : context.watchlists().all();
        if (workspace == null || listing == null || lists.isEmpty()) return Optional.empty();
        List<WatchlistEntry> there = lists.getFirst().entries().stream().filter(entry -> entry.listing().instrumentId().equals(instrument.id())).toList();
        if (there.isEmpty()) {
            return Optional.of(item("Zu „" + lists.getFirst().name() + "“ hinzufügen",
                    () -> workspace.execute(new WorkspaceCommand.AddToWatchlist(null, instrument.name(), listing, instrument.isin(), instrument.wkn()))));
        }
        return Optional.of(item("Aus „" + lists.getFirst().name() + "“ entfernen",
                () -> there.forEach(entry -> workspace.execute(new WorkspaceCommand.RemoveFromWatchlist(lists.getFirst().id(), entry.listing().id().value())))));
    }

    static MenuItem item(String text, Runnable run) {
        MenuItem item = new MenuItem(text);
        // An underscore in a name is no shortcut.
        item.setMnemonicParsing(false);
        item.setOnAction(event -> run.run());
        return item;
    }
}
