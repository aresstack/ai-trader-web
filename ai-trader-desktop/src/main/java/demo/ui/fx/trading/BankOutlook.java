package demo.ui.fx.trading;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.trading.cost.DirectTrading;
import com.aresstack.aitrader.application.trading.cost.OrderOutlook;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.practice.OrderConditions;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * What comes of an order for a depot of the bank: by its price list, by the exchange rate of now, and for a sale by what
 * the depot says its pieces have cost on average. Reads what is at hand and asks nobody.
 */
public final class BankOutlook {
    private static final String EURO = "EUR";

    private BankOutlook() {
    }

    /**
     * @param target where the pieces of a purchase are sold again with a profit; {@code null} for none
     * @param stop   where they are sold again when it goes wrong; {@code null} for none
     * @param market what a piece costs or brings now; {@code null} while there is no price
     */
    public static OrderOutlook of(TradingDesk desk, CurrencyRates rates, AccountPortfolio portfolio, Instrument instrument, OrderDraft order, BigDecimal target,
                                  BigDecimal stop, BigDecimal market) {
        if (desk == null || instrument == null || order.listing().priceFactor() == null || order.listing().currency().isBlank()) return OrderOutlook.UNKNOWN;
        OrderOutlook.Charges charges = charges(desk, rates, instrument, order.listing());
        if (order.side() == OrderDraft.Side.SELL) return OrderOutlook.sale(order, cost(portfolio, order), market, charges);
        return OrderOutlook.purchase(order.type(), order.quantity(), OrderConditions.of(order).entry(market), target, stop, charges);
    }

    private static OrderOutlook.Charges charges(TradingDesk desk, CurrencyRates rates, Instrument instrument, Listing listing) {
        return (side, type, quantity, price) -> {
            Money volume = new Money(quantity.multiply(price).multiply(listing.priceFactor()), listing.currency());
            Optional<Money> value = rates.convert(volume, EURO);
            // Abroad the price list leaves the costs of the exchange open, and a result without them would promise too much.
            Optional<Money> fee = Optional.of(desk.costs().fee(new FeeRequest("", "", DirectTrading.names(listing, instrument.issuer()), instrument.issuer(),
                    ProductGroups.of(null, instrument), side, type, quantity, volume, desk.environment().clock().instant(), 1))).filter(FeeQuote::complete)
                    .flatMap(FeeQuote::total).flatMap(total -> rates.convert(total, EURO));
            return value.isEmpty() || fee.isEmpty() ? Optional.empty() : Optional.of(new OrderOutlook.Charge(value.get().amount(), fee.get().amount()));
        };
    }

    /** What the pieces have cost in euros; {@code null} when the depot does not say so or holds fewer. */
    private static BigDecimal cost(AccountPortfolio portfolio, OrderDraft sale) {
        if (portfolio == null || portfolio.currency() != null && !portfolio.currency().isBlank() && !EURO.equalsIgnoreCase(portfolio.currency())) return null;
        return portfolio.positions().stream().filter(position -> position.instrumentId().equals(sale.listing().instrumentId()))
                .filter(position -> position.averageCost() != null && position.quantity() != null && position.quantity().compareTo(sale.quantity()) >= 0)
                .map(position -> position.averageCost().multiply(sale.quantity()).multiply(sale.listing().priceFactor())).findFirst().orElse(null);
    }
}
