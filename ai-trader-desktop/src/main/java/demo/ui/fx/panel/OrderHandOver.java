package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import demo.ui.fx.workspace.FxWorkspace;

import java.math.BigDecimal;

/**
 * Hands a price the user clicked over to the order window: security, venue, side, pieces and limit are filled in there.
 * Nothing is sent; checking and sending stay with the user.
 */
final class OrderHandOver {
    private OrderHandOver() {
    }

    /** @param quantity pieces, or null to leave them to the user */
    static void prepare(FxWorkspace workspace, Instrument instrument, Listing listing, OrderDraft.Side side, BigDecimal quantity, BigDecimal limit) {
        if (workspace != null) workspace.execute(WorkspaceCommand.PrepareOrder.of(instrument, listing).with(side, OrderDraft.Type.LIMIT, quantity, limit));
    }
}
