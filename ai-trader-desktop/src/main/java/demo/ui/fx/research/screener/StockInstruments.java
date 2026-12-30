package demo.ui.fx.research.screener;

import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.Node;

import java.math.BigDecimal;
import java.util.List;

/** Leads from a share in a list of a whole market to everything else the program can do with it. */
public final class StockInstruments {
    private StockInstruments() {
    }

    public static Instrument of(StockFacts stock) {
        Listing listing = stock.listing();
        return new Instrument(stock.instrumentId(), stock.name(), listing.venue(), listing.currency(), stock.isin(), stock.wkn(),
                listing.priceFactor(), List.of(listing.exchangeId()), stock.symbol(), "Aktie");
    }

    public static InstrumentActions.Target target(StockFacts stock, PanelKind from, Node owner) {
        double price = stock.close(0);
        return new InstrumentActions.Target(of(stock), stock.listing(), price > 0 ? BigDecimal.valueOf(price) : null, from, owner);
    }

    public static InstrumentTransfer dragged(StockFacts stock) {
        return InstrumentTransfer.of(stock.name(), stock.listing(), stock.isin(), stock.wkn());
    }

    /** The windows that follow the selection, and the other views of whole markets, look at this share now. */
    public static void select(StockFacts stock, DesktopContext context, FxWorkspace workspace) {
        if (workspace != null) workspace.execute(WorkspaceCommand.SelectInstrument.byId(null, stock.instrumentId()));
        if (context != null && context.research() != null) context.research().focus().symbol(stock.symbol());
    }

    /** Opens a window for the share, e.g. its big chart. */
    public static void open(StockFacts stock, PanelKind kind, FxWorkspace workspace) {
        if (workspace != null) workspace.execute(new WorkspaceCommand.OpenInstrumentPanel(kind, null, null, stock.instrumentId()));
    }
}
