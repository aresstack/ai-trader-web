package demo.ui.fx.panel;

import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trader.TraderProfile.Product;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;

/**
 * Nobody trades an index itself, only products on it. Where a window about trading has nothing to show for one, a click leads
 * from there to the search for these products, for the kind the user usually trades.
 */
final class IndexProducts {
    private final DesktopContext context;
    private final FxWorkspace workspace;

    IndexProducts(DesktopContext context, FxWorkspace workspace) {
        this.context = context;
        this.workspace = workspace;
    }

    private PanelKind search() {
        Product usual = context.research().find(TraderProfiles.class).map(profiles -> profiles.current().preferred()).orElse(Product.WARRANT);
        return usual == Product.KNOCK_OUT || usual == Product.CERTIFICATE ? PanelKind.CERTIFICATES : PanelKind.WARRANTS;
    }

    /** What the click is called: the products it leads to. */
    String name() {
        return search().label();
    }

    void open(Instrument index, Listing listing) {
        workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(search(), index, listing));
    }
}
