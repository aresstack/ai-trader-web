package demo.ui.fx.trading;

import com.aresstack.aitrader.adapter.local.cost.JsonFeeTariffSource;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.trading.cost.CostModule;
import com.aresstack.aitrader.application.trading.cost.OrderOutlook;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.TradingMode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What comes of an order of the bank, by the price list of comdirect. Invented prices and holdings. */
class BankOutlookTest {
    private static final Instrument SHARE = new Instrument("DEMO-1", "Demo AG", "", "EUR", "", "", BigDecimal.ONE, List.of(), "", "STK");
    @TempDir Path home;
    private TradingDesk desk;

    @BeforeEach void open() {
        TradingEnvironment environment = TradingEnvironment.forTest(TradingMode.LIVE, Clock.fixed(Instant.parse("2026-12-30T10:00:00Z"), ZoneId.of("Europe/Berlin")));
        TradingDesk none = TradingDesk.unavailable();
        desk = new TradingDesk(environment, none.data(), CostModule.create(environment, new JsonFeeTariffSource(home)), none.derivatives(), none.strategies(),
                none.plans(), none.monitor(), none.history(), none.evaluation());
    }

    @Test void bothFeesOfThePriceListAreCounted() {
        // 9.90 and 2.50 for the exchange, for buying as for selling.
        OrderOutlook bought = purchase("Tradegate");
        same("175.20", bought.atTarget());
        same("-124.80", bought.atStop());
        same("187.60", sale("8", "100", "EUR").sold());
    }

    @Test void nothingIsPromisedWhereACostIsNotKnown() {
        // Abroad the list leaves the costs of the exchange open.
        assertEquals(OrderOutlook.UNKNOWN, purchase("Paris"));
        assertEquals(OrderOutlook.UNKNOWN, sale("8", "99", "EUR"), "the depot holds fewer pieces");
        assertEquals(OrderOutlook.UNKNOWN, sale(null, "100", "EUR"), "the depot does not say what they have cost");
        assertEquals(OrderOutlook.UNKNOWN, sale("8", "100", "USD"));
    }

    private OrderOutlook purchase(String venue) {
        OrderDraft order = OrderDraft.builder(at(venue), OrderDraft.Side.BUY, OrderDraft.Type.MARKET, new BigDecimal("100")).build();
        return BankOutlook.of(desk, CurrencyRates.none(), null, SHARE, order, new BigDecimal("12"), new BigDecimal("9"), BigDecimal.TEN);
    }

    /** @param cost what a piece in the depot has cost on average; null when it does not say so */
    private OrderOutlook sale(String cost, String held, String currency) {
        AccountPortfolio portfolio = new AccountPortfolio(null, currency,
                List.of(new AccountPosition("DEMO-1", new BigDecimal(held), cost == null ? null : new BigDecimal(cost), null)));
        OrderDraft order = OrderDraft.builder(at("Tradegate"), OrderDraft.Side.SELL, OrderDraft.Type.MARKET, new BigDecimal("100")).build();
        return BankOutlook.of(desk, CurrencyRates.none(), portfolio, SHARE, order, null, null, BigDecimal.TEN);
    }

    private static Listing at(String venue) {
        return new Listing(new ListingId("DEMO-1@" + venue), "DEMO-1", venue, venue, "EUR", BigDecimal.ONE);
    }

    private static void same(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), expected + " but " + actual);
    }
}
