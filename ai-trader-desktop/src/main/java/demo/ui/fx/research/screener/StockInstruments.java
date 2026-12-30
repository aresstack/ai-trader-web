package demo.ui.fx.research.screener;

import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.application.workspace.CommandResult;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.scene.Node;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** Leads from a share in a list of a whole market to everything else the program can do with it. */
public final class StockInstruments {
    private StockInstruments() {
    }

    public static Instrument of(StockFacts stock) {
        return of(stock, "Aktie");
    }

    /** The broker's instrument for an ISIN, of a share or a fund alike; blocking. */
    public static Optional<Instrument> byIsin(DesktopContext context, String isin) {
        return context.overview().findInstruments(isin).instruments().stream().filter(found -> isin.equalsIgnoreCase(found.isin())).findFirst();
    }

    /** @param type what the broker calls this kind of security, e.g. "Fonds" */
    public static Instrument of(StockFacts stock, String type) {
        Listing listing = stock.listing();
        return new Instrument(stock.instrumentId(), stock.name(), listing.venue(), listing.currency(), stock.isin(), stock.wkn(),
                listing.priceFactor(), List.of(listing.exchangeId()), stock.symbol(), type);
    }

    public static InstrumentActions.Target target(StockFacts stock, PanelKind from, Node owner) {
        return target(stock, "Aktie", from, owner);
    }

    public static InstrumentActions.Target target(StockFacts stock, String type, PanelKind from, Node owner) {
        double price = stock.close(0);
        return new InstrumentActions.Target(of(stock, type), stock.listing(), price > 0 ? BigDecimal.valueOf(price) : null, from, owner);
    }

    public static InstrumentTransfer dragged(StockFacts stock) {
        return InstrumentTransfer.of(stock.name(), stock.listing(), stock.isin(), stock.wkn());
    }

    /** The windows that are linked look at this share now. */
    public static void select(StockFacts stock, FxWorkspace workspace) {
        select(stock.instrumentId(), workspace);
    }

    /** The same for any security. */
    public static CompletableFuture<CommandResult> select(String instrumentId, FxWorkspace workspace) {
        return workspace == null ? new CompletableFuture<>() : workspace.execute(WorkspaceCommand.SelectInstrument.byId(null, instrumentId));
    }

    /** Shows the share's large chart: the linked chart window comes to the front, without one a new one opens. */
    public static void chart(StockFacts stock, FxWorkspace workspace) {
        chart(stock.instrumentId(), workspace);
    }

    /** The same for any security, e.g. the fund of a sector. */
    public static void chart(String instrumentId, FxWorkspace workspace) {
        // The chart shows what was picked last, so the picking comes first.
        select(instrumentId, workspace).whenComplete((picked, failure) -> Platform.runLater(() -> {
            boolean there = workspace.state().panels().stream().anyMatch(panel -> panel.kind() == PanelKind.CHART && panel.followsFocus());
            workspace.execute(new WorkspaceCommand.OpenPanel(PanelKind.CHART, WorkspaceState.FOCUS_GROUP, null, there));
        }));
    }
}
