package demo.ui.fx.practice;

import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.practice.PracticeInstrument;
import demo.ui.fx.account.OrderText;
import demo.ui.fx.panel.InstrumentActions;
import javafx.scene.control.MenuItem;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * "Im Übungskonto kaufen" and "verkaufen" in the right-click menu of every security. Both open the order
 * ticket and never send by themselves. In a chart the price under the pointer goes along: a purchase waits
 * for it, a sale takes the profit above the present price and limits the loss below it.
 */
final class PracticeActions {
    /** Comes first in the common menu, see {@link InstrumentActions#register}. */
    private static final int ORDER = 100;

    private PracticeActions() {
    }

    static void register(PracticeDesk desk, InstrumentActions actions) {
        actions.register("practice", ORDER, target -> items(desk, target));
    }

    static List<MenuItem> items(PracticeDesk desk, InstrumentActions.Target target) {
        Instrument instrument = target.instrument();
        // An index cannot be bought, only products on it.
        if (instrument.isIndex()) return List.of();
        BigDecimal price = target.listing() == null ? null : target.price();
        MenuItem buy = new MenuItem("Im Übungskonto kaufen" + (price == null ? "" : " zu " + OrderText.price(price)));
        buy.setId("practice-buy");
        buy.setOnAction(event -> desk.prepare(new PracticeTicket(instrument, target.listing(), OrderDraft.Side.BUY, null, price, null, null, "")));
        return List.of(buy, sale(desk, instrument, target.listing(), price));
    }

    private static MenuItem sale(PracticeDesk desk, Instrument instrument, Listing listing, BigDecimal price) {
        PracticeBroker broker = desk.broker();
        AccountId account = desk.account();
        BigDecimal pieces = broker.held(account, instrument.id());
        Optional<PracticeInstrument> held = pieces.signum() == 0 ? Optional.empty() : broker.instrument(account, instrument.id());
        MenuItem sell = new MenuItem("Im Übungskonto verkaufen" + (price == null || held.isEmpty() ? "" : " zu " + OrderText.price(price)));
        sell.setId("practice-sell");
        if (held.isEmpty()) {
            sell.setText("Im Übungskonto verkaufen (nicht im Depot)");
            sell.setDisable(true);
            return sell;
        }
        // Without a price the pieces are sold where they were bought.
        Listing venue = price == null ? held.get().listing() : listing;
        BigDecimal now = held.get().price() == null ? null : held.get().price().bid();
        boolean below = price != null && now != null && price.compareTo(now) < 0;
        sell.setOnAction(event -> desk.prepare(new PracticeTicket(instrument, venue, OrderDraft.Side.SELL, pieces, below ? null : price,
                below ? price : null, null, "")));
        return sell;
    }
}
