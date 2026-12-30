package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.cost.CheaperOrder;
import com.aresstack.aitrader.application.trading.cost.DirectTrading;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import javafx.animation.Animation;
import javafx.animation.PauseTransition;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Tooltip;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Says in the order ticket that a few more pieces would save the fee, and enters them on a click. It looks once the user has
 * stopped typing, so nothing moves under their fingers. FX thread.
 */
public final class CheaperOrderLink extends Hyperlink {
    private static final Duration SETTLED = Duration.millis(400);

    private final Supplier<Optional<CheaperOrder.Offer>> offers;
    private final PauseTransition pause = new PauseTransition(SETTLED);

    /**
     * @param offers the better size of the order as it stands in the ticket
     * @param enter  takes over the number of pieces
     */
    public CheaperOrderLink(Supplier<Optional<CheaperOrder.Offer>> offers, Consumer<BigDecimal> enter) {
        this.offers = offers;
        setWrapText(true);
        setVisible(false);
        managedProperty().bind(visibleProperty());
        pause.setOnFinished(event -> show(offers.get()));
        // The price may have moved since the line was written: what is entered saves the fee now.
        setOnAction(event -> {
            setVisited(false);
            this.offers.get().ifPresent(offer -> enter.accept(offer.quantity()));
        });
    }

    /** The user is changing the order. */
    public void typed() {
        pause.playFromStart();
    }

    /** Prices or the account have changed. */
    public void refresh() {
        if (pause.getStatus() != Animation.Status.RUNNING) pause.playFromStart();
    }

    public void close() {
        pause.stop();
    }

    private void show(Optional<CheaperOrder.Offer> offer) {
        setVisible(offer.isPresent());
        if (offer.isEmpty()) return;
        boolean free = offer.get().fee().signum() == 0;
        String pieces = TradingText.quantity(offer.get().quantity()) + " Stück";
        setText("Mit " + pieces + (free ? " ohne Gebühr" : " nur " + TradingText.money(offer.get().fee()) + " Gebühr"));
        setTooltip(new Tooltip("Ab " + TradingText.money(offer.get().from()) + " Orderwert fällt laut Preisliste " + (free ? "keine" : "weniger") + " Gebühr an. "
                + pieces + " reichen dafür auch dann, wenn der Kurs noch etwas fällt. Ein Klick trägt sie ein."));
    }

    /**
     * @param price  what a piece reckons with, as the ticket shows it
     * @param market what a piece costs or brings now; {@code null} while there is no price
     * @param there  pieces to sell, or money to spend, in the account; {@code null} when that is not known
     */
    public static Optional<CheaperOrder.Offer> offer(TradingDesk desk, Instrument instrument, OrderDraft order, BigDecimal price, BigDecimal market,
                                                     BigDecimal there) {
        Listing listing = order.listing();
        BigDecimal factor = listing.priceFactor();
        if (price == null || factor == null || listing.currency().isBlank()) return Optional.empty();
        boolean buy = order.side() == OrderDraft.Side.BUY;
        BigDecimal value = order.quantity().multiply(CheaperOrder.charged(order, price, market)).multiply(factor);
        FeeRequest asked = new FeeRequest("", "", DirectTrading.names(listing, instrument.issuer()), instrument.issuer(), ProductGroups.of(null, instrument),
                order.side(), order.type(), order.quantity(), new Money(value, listing.currency()), desk.environment().clock().instant(), 1);
        BigDecimal piece = price.multiply(factor);
        BigDecimal most = there == null || !buy ? there : there.divide(piece, 0, RoundingMode.DOWN);
        return CheaperOrder.instead(desk.costs().tariff(), asked, CheaperOrder.lowest(order, price, market).multiply(factor), most)
                .filter(offer -> !buy || there == null || offer.quantity().multiply(piece).add(offer.fee().amount()).compareTo(there) <= 0);
    }
}
