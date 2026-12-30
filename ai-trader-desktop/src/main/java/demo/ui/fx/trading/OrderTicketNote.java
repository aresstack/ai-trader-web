package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.cost.DirectTrading;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.currency.CurrencyNotes;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.Holdings;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * What the trading system knows about an order draft, in words for the order ticket: the fee by
 * the price list with its certainty, and for a sale the free pieces and what remains afterwards.
 * Unknown stays unknown; nothing here reserves or sends anything.
 */
public final class OrderTicketNote {
    /** What the line about the fee begins with. */
    public static final String FEE = "Gebühr laut Preisliste: ";

    private OrderTicketNote() {
    }

    /**
     * @param volume       estimated order value in the listing's currency; {@code null} when not yet known
     * @param accountValue the same value in the currency of the account; {@code null} when that is the listing's or
     *                     there is no exchange rate
     */
    public static String describe(TradingDesk desk, Instrument instrument, Listing listing, OrderDraft.Side side,
                                  OrderDraft.Type type, BigDecimal quantity, BigDecimal volume, Money accountValue) {
        if (desk == null || listing == null || side == null) return "";
        List<String> lines = new ArrayList<>();
        if (volume != null && quantity != null) {
            try {
                String currency = listing.currency() == null || listing.currency().isBlank() ? "EUR" : listing.currency();
                FeeQuote fee = fee(desk, instrument, listing, side, type, quantity, new Money(volume, currency));
                if (accountValue != null && converted(fee)) {
                    // The price list names no amount in the currency of the order: say what is charged, not its conversion.
                    FeeQuote charged = fee(desk, instrument, listing, side, type, quantity, accountValue);
                    if (charged.total().isPresent() && !converted(charged)) fee = charged;
                }
                String reason = fee.total().isEmpty() && !fee.notes().isEmpty() ? " – " + TradingText.findings(fee.notes()) : "";
                lines.add(FEE + TradingText.fee(fee) + reason);
            } catch (RuntimeException unavailable) {
                lines.add(FEE + TradingText.UNKNOWN);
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

    private static FeeQuote fee(TradingDesk desk, Instrument instrument, Listing listing, OrderDraft.Side side,
                                OrderDraft.Type type, BigDecimal quantity, Money volume) {
        return desk.costs().fee(new FeeRequest("", "", DirectTrading.names(listing, instrument == null ? "" : instrument.issuer()), instrument == null ? "" : instrument.issuer(),
                instrument == null ? "" : ProductGroups.of(null, instrument), side, type, quantity, volume,
                desk.environment().clock().instant(), 1));
    }

    private static boolean converted(FeeQuote fee) {
        return fee.notes().stream().anyMatch(note -> CurrencyNotes.CONVERTED.equals(note.code()));
    }
}
