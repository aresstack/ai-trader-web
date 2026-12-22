package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.Holdings;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * What the trading system knows about an order draft, in words for the order ticket: the fee by
 * the tariff with its certainty, and for a sale the free pieces and what remains afterwards.
 * Unknown stays unknown; nothing here reserves or sends anything.
 */
public final class OrderTicketNote {
    private OrderTicketNote() {
    }

    /**
     * @param volume estimated order value in the listing's currency; {@code null} when not yet known
     */
    public static String describe(TradingDesk desk, Instrument instrument, Listing listing, OrderDraft.Side side,
                                  OrderDraft.Type type, BigDecimal quantity, BigDecimal volume) {
        if (desk == null || listing == null || side == null) return "";
        List<String> lines = new ArrayList<>();
        if (volume != null && quantity != null) {
            try {
                String currency = listing.currency() == null || listing.currency().isBlank() ? "EUR" : listing.currency();
                FeeQuote fee = desk.costs().fee(new FeeRequest("", "", listing.exchangeId(), instrument == null ? "" : instrument.issuer(),
                        instrument == null ? "" : ProductGroups.of(null, instrument), side, type, quantity,
                        new Money(volume, currency), desk.environment().clock().instant(), 1));
                String reason = fee.total().isEmpty() && !fee.notes().isEmpty() ? " – " + TradingText.findings(fee.notes()) : "";
                lines.add("Gebühr laut Tarif: " + TradingText.fee(fee) + reason);
            } catch (RuntimeException unavailable) {
                lines.add("Gebühr laut Tarif: " + TradingText.UNKNOWN);
            }
        }
        if (side == OrderDraft.Side.SELL) {
            try {
                Holdings holdings = desk.costs().holdings(desk.data().account(), listing.instrumentId());
                lines.add("Bestand: " + TradingText.holdings(holdings));
                if (quantity != null && holdings.free().isPresent()) {
                    BigDecimal rest = holdings.free().get().subtract(quantity);
                    lines.add(rest.signum() < 0
                            ? "Es fehlen " + TradingText.quantity(rest.negate()) + " freie Stück für diesen Verkauf."
                            : "Danach frei: " + TradingText.quantity(rest) + " Stück.");
                }
            } catch (RuntimeException unavailable) {
                lines.add("Bestand: nicht verfügbar");
            }
        }
        return String.join("\n", lines);
    }
}
