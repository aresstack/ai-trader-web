package demo.ui.fx.panel;

import com.aresstack.aitrader.application.exchanges.VenueText;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.OrderDraft.Side;
import demo.ui.fx.panel.InstrumentActions.Target;
import demo.ui.fx.ui.MenuTips;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * The menu of a price in a window: prepare an order with it as the limit, which never sends anything, and whatever else the
 * program can do with the security.
 */
final class PriceMenu extends ContextMenu {
    private final Supplier<Optional<Target>> clicked;

    /**
     * @param clicked the security and the price below the pointer; without a price only the rest is offered
     * @param prepare fills the order window
     */
    PriceMenu(ResearchServices services, Supplier<Optional<Target>> clicked, BiConsumer<Side, BigDecimal> prepare) {
        this.clicked = clicked;
        MenuItem buy = item(Side.BUY, prepare), sell = item(Side.SELL, prepare);
        getItems().addAll(buy, sell);
        setOnShowing(event -> {
            name(buy, "Kauf");
            name(sell, "Verkauf");
        });
        InstrumentActions.attach(services, this, clicked);
    }

    private Optional<BigDecimal> price() {
        return clicked.get().map(Target::price);
    }

    private MenuItem item(Side side, BiConsumer<Side, BigDecimal> prepare) {
        MenuItem item = new MenuItem();
        MenuTips.tip(item, "Füllt das Orderfenster aus. Gesendet wird nichts.");
        item.setOnAction(event -> price().ifPresent(price -> prepare.accept(side, price)));
        return item;
    }

    private void name(MenuItem item, String what) {
        Optional<BigDecimal> price = price();
        item.setVisible(price.isPresent());
        price.ifPresent(limit -> item.setText(what + " mit Limit " + VenueText.each(limit, clicked.get().orElseThrow().listing().currency()) + " vorbereiten"));
    }
}
