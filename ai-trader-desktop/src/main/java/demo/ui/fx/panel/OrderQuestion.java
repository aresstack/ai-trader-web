package demo.ui.fx.panel;

import com.aresstack.aitrader.application.exchanges.OrderAmount;
import com.aresstack.aitrader.application.exchanges.QuoteChoices;
import com.aresstack.aitrader.application.exchanges.UsualOrder;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.OrderDraft.Side;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.scene.Node;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The order the windows about prices speak of: buy or sell, and for how much. Its three controls are the same in every one
 * of them, and so is what they say: a change in one window shows in the others and is there again after a restart.
 *
 * <p>Without an amount of the user's own it is the usual stake. A sale starts with the pieces held in the chosen depot, and an
 * amount typed for such a sale counts for this security alone.
 */
final class OrderQuestion implements AutoCloseable {
    private final DesktopContext context;
    private final QuoteChoices choices;
    private final Supplier<BigDecimal> shown;
    private final Function<Side, Optional<BigDecimal>> piece;
    private final Runnable changed;
    private final ChoiceMenu<Side> side = new ChoiceMenu<Side>("Kaufen oder verkaufen").add(Side.BUY, "Kaufen").add(Side.SELL, "Verkaufen");
    private final AmountField amount;
    private final ChoiceMenu<OrderAmount.Unit> unit = new ChoiceMenu<OrderAmount.Unit>("Betrag in Euro oder Stückzahl")
            .add(OrderAmount.Unit.MONEY, "€").add(OrderAmount.Unit.PIECES, "Stück");
    private final List<Subscription> watching = new ArrayList<>();
    private final ChangeListener<AccountPortfolio> depotListener = (observable, before, value) -> tell();
    private Instrument instrument;
    /** What the user typed for selling this very security; the pieces held are only the suggestion. */
    private OrderAmount own;
    private boolean closed;

    /**
     * @param name    beginning of the controls' ids, e.g. "venue"
     * @param purpose what the amount is for, as its tooltip
     * @param shown   the number of pieces the window speaks of right now, or null; a change of the unit keeps it
     * @param piece   what one piece costs in euros, or brings; empty while that is not known
     * @param changed told on the JavaFX thread whenever side or amount are not what they were
     */
    OrderQuestion(DesktopContext context, QuoteChoices choices, String name, String purpose, Supplier<BigDecimal> shown,
                  Function<Side, Optional<BigDecimal>> piece, Runnable changed) {
        this.context = context;
        this.choices = choices;
        this.shown = shown;
        this.piece = piece;
        this.changed = changed;
        amount = new AmountField(purpose, 72);
        side.setId(name + "-side");
        side.setOnChosen(chosen -> {
            own = null;
            choices.change(values -> values.withSide(chosen));
        });
        amount.setId(name + "-amount");
        amount.setOnNumber(number -> choose(new OrderAmount(number, amount().unit())));
        unit.setId(name + "-unit");
        unit.setOnChosen(this::changeUnit);
        watching.add(choices.onChange(values -> Platform.runLater(this::tell)));
        context.research().find(TraderProfiles.class).ifPresent(profiles -> watching.add(profiles.onChange(profile -> Platform.runLater(this::tell))));
        if (context.accountOverview() != null) context.accountOverview().portfolioProperty().addListener(depotListener);
        write();
    }

    /** Side, amount and unit, in this order. */
    Node[] controls() {
        return new Node[] {side, amount, unit};
    }

    /** The window shows another security now, or null. Nobody can order an index. */
    void about(Instrument next) {
        instrument = next;
        own = null;
        for (Node control : controls()) control.setDisable(next != null && next.isIndex());
        write();
    }

    Side side() {
        return choices.current().side();
    }

    /** What the order is about: what was typed for this sale, the pieces held, the user's amount or the usual stake. */
    OrderAmount amount() {
        if (own != null) return own;
        QuoteChoices.Values values = choices.current();
        return UsualOrder.of(values.side(), held(), values.amount(), context.research().find(TraderProfiles.class)
                .map(profiles -> profiles.current().stakePerTrade()).orElse(TraderProfile.standard().stakePerTrade())).amount();
    }

    private Optional<BigDecimal> held() {
        AccountPortfolio depot = context.accountOverview() == null ? null : context.accountOverview().portfolioProperty().get();
        if (depot == null || instrument == null) return Optional.empty();
        return depot.positions().stream().filter(position -> instrument.id().equals(position.instrumentId())).map(AccountPosition::quantity)
                .filter(quantity -> quantity != null && quantity.signum() > 0).reduce(BigDecimal::add);
    }

    /** An amount for selling what is held is meant for this security alone; every other one stays for the next security too. */
    private void choose(OrderAmount chosen) {
        if (side() == Side.SELL && held().isPresent()) {
            own = chosen;
            tell();
        } else {
            choices.change(values -> values.withAmount(chosen));
        }
    }

    /** The order stays the same: 2.000 € become the pieces they pay for, and the other way round. */
    private void changeUnit(OrderAmount.Unit chosen) {
        OrderAmount now = amount();
        if (now.unit() == chosen) return;
        Optional<BigDecimal> price = piece.apply(side());
        BigDecimal quantity = shown.get();
        if (chosen == OrderAmount.Unit.PIECES) choose(OrderAmount.pieces(quantity != null ? quantity : now.at(price.orElse(null), null)));
        else choose(OrderAmount.money(price.map(each -> each.multiply(now.value()).setScale(0, RoundingMode.CEILING))
                .filter(value -> value.signum() > 0).orElse(now.value())));
    }

    private void tell() {
        if (closed) return;
        write();
        changed.run();
    }

    private void write() {
        OrderAmount now = amount();
        side.setWanted(side());
        amount.show(now.value());
        unit.setWanted(now.unit());
    }

    @Override public void close() {
        closed = true;
        watching.forEach(Subscription::close);
        if (context.accountOverview() != null) context.accountOverview().portfolioProperty().removeListener(depotListener);
    }
}
