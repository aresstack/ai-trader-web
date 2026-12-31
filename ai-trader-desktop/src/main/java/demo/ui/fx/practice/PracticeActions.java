package demo.ui.fx.practice;

import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.practice.PracticeInstrument;
import demo.ui.fx.account.OrderText;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.workspace.DesktopContext;
import javafx.scene.control.MenuItem;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * "Im Übungskonto kaufen" and "verkaufen" in the right-click menu of every security, and for a share or an index the
 * products that fit it ({@link ProductMenu}). All of them open the order ticket and never send by themselves. In a
 * chart the price under the pointer goes along, and the order waits for it: a purchase until the price has fallen or
 * risen to it, a sale takes the profit above the present price and limits the loss below it.
 */
final class PracticeActions {
    /** After "Order" and the search for products, see {@link InstrumentActions#register}. */
    private static final int ORDER = 120;
    /** So long a click waits for the present price, in milliseconds. Without it the price clicked becomes a limit. */
    private static final int PATIENCE = 1_000;

    private PracticeActions() {
    }

    /** @param problem told in German why a product could not be put into the ticket */
    static void register(PracticeDesk desk, InstrumentActions actions, DesktopContext context, Consumer<String> problem) {
        actions.register("practice", ORDER, target -> {
            List<MenuItem> items = new ArrayList<>(items(desk, target, context.worker()));
            // An index cannot be bought, only products on it.
            if (!target.product()) ProductMenu.on(target, desk, context, problem).ifPresent(products -> items.add(items.isEmpty() ? 0 : 1, products));
            return items;
        });
    }

    private static List<MenuItem> items(PracticeDesk desk, InstrumentActions.Target target, Executor worker) {
        Instrument instrument = target.instrument();
        if (instrument.isIndex()) return List.of();
        BigDecimal price = target.listing() == null || target.price() == null ? null : AlertText.rounded(target.price());
        MenuItem buy = new MenuItem("Im Übungskonto kaufen" + (price == null ? "" : " zu " + OrderText.price(price)));
        buy.setId("practice-buy");
        buy.setOnAction(event -> whenPriced(desk, target.listing(), OrderDraft.Side.BUY, price, worker, now -> {
            boolean above = now != null && price.compareTo(now) > 0;
            desk.prepare(new PracticeTicket(instrument, target.listing(), OrderDraft.Side.BUY, null, above ? null : price, null, null, "",
                    above ? price : null, null));
        }));
        return List.of(buy, sale(desk, instrument, target.listing(), price, worker));
    }

    /** Hands over the present price of a venue, or null where none is needed or none comes in time. */
    private static void whenPriced(PracticeDesk desk, Listing listing, OrderDraft.Side side, BigDecimal clicked, Executor worker, Consumer<BigDecimal> then) {
        if (clicked == null) {
            then.accept(null);
            return;
        }
        CompletableFuture.supplyAsync(() -> desk.broker().priceNow(listing, side).orElse(null), worker).exceptionally(unreachable -> null)
                .completeOnTimeout(null, PATIENCE, TimeUnit.MILLISECONDS).thenAccept(then);
    }

    private static MenuItem sale(PracticeDesk desk, Instrument instrument, Listing listing, BigDecimal price, Executor worker) {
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
        sell.setOnAction(event -> whenPriced(desk, venue, OrderDraft.Side.SELL, price, worker, now -> {
            boolean below = now != null && price.compareTo(now) < 0;
            desk.prepare(new PracticeTicket(instrument, venue, OrderDraft.Side.SELL, pieces, below ? null : price, below ? price : null, null, ""));
        }));
        return sell;
    }
}
