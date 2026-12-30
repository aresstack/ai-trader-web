package demo.ui.fx.panel;

import com.aresstack.aitrader.application.depth.DepthText;
import com.aresstack.aitrader.application.exchanges.QuoteText;
import com.aresstack.aitrader.application.exchanges.SpreadMemory;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.depth.BookSide;
import javafx.css.PseudoClass;
import javafx.geometry.HPos;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.function.BiConsumer;

/**
 * Bid, spread and ask of one venue in large figures: what a sale brings, what a purchase costs, and what lies between. It
 * looks the same in every window about prices. A click on a price hands it over, where the window offers that.
 */
final class QuoteBand extends Region {
    private static final PseudoClass NARROW = PseudoClass.getPseudoClass("narrow");
    /** Room for "Brief" and the space beside it. */
    private static final double ROOMY = 400, NAME = 32;
    private final Label bid = new Label(), ask = new Label(), gap = new Label(), bidSize = new Label(), askSize = new Label(), percent = new Label();
    private final VBox left, middle, right;
    private final Tooltip spreadTip = new Tooltip();
    private BiConsumer<BookSide, BigDecimal> onPrice;
    private Quote bidShown, askShown;

    QuoteBand() {
        getStyleClass().add("quote-band");
        left = cell(Pos.CENTER_LEFT, bid, "quote-bid", caption(BookSide.BID.label()), bidSize);
        middle = cell(Pos.CENTER, gap, "quote-spread", caption("Spanne"), percent);
        right = cell(Pos.CENTER_RIGHT, ask, "quote-ask", askSize, caption(BookSide.ASK.label()));
        Tooltip.install(left, new Tooltip("Geldkurs: So viel bekommst du je Stück, wenn du sofort verkaufst."));
        Tooltip.install(right, new Tooltip("Briefkurs: So viel zahlst du je Stück, wenn du sofort kaufst."));
        Tooltip.install(middle, spreadTip);
        for (Label size : new Label[] {bidSize, askSize, percent}) size.getStyleClass().add("caption");
        getChildren().addAll(left, middle, right);
        widthProperty().addListener((observable, before, width) -> pseudoClassStateChanged(NARROW, width.doubleValue() < ROOMY));
        clicks(left, BookSide.BID);
        clicks(right, BookSide.ASK);
        clear();
    }

    private static Label caption(String text) {
        Label caption = new Label(text);
        caption.getStyleClass().add("caption");
        caption.setMinWidth(USE_PREF_SIZE);
        return caption;
    }

    private static VBox cell(Pos side, Label value, String id, Label... captions) {
        value.setId(id);
        value.getStyleClass().add("quote-value");
        value.setMinWidth(USE_PREF_SIZE);
        HBox above = new HBox(5, captions);
        above.setAlignment(side);
        VBox cell = new VBox(above, value);
        cell.setAlignment(side);
        cell.setPickOnBounds(false);
        return cell;
    }

    private void clicks(VBox cell, BookSide side) {
        cell.setOnMouseClicked(event -> {
            Quote quote = side == BookSide.BID ? bidShown : askShown;
            if (onPrice != null && quote != null && event.getButton() == MouseButton.PRIMARY && event.isStillSincePress()) onPrice.accept(side, quote.price());
        });
    }

    /** What a click on the bid or the ask does. */
    void setOnPrice(BiConsumer<BookSide, BigDecimal> handler) {
        onPrice = handler;
    }

    /** What the gap means for the user, e.g. what buying and selling again would lose; for its tooltip. */
    void explain(String spread) {
        spreadTip.setText(spread);
    }

    void clear() {
        show(Optional.empty(), Optional.empty(), "EUR");
    }

    /** A price of zero stands for orders without a limit; it is said, but it is no price. */
    void show(Optional<Quote> bidNow, Optional<Quote> askNow, String currency) {
        bidShown = write(bidNow, bid, bidSize, left, currency);
        askShown = write(askNow, ask, askSize, right, currency);
        boolean both = bidShown != null && askShown != null && askShown.price().compareTo(bidShown.price()) >= 0;
        gap.setText(both ? QuoteText.gap(askShown.price().subtract(bidShown.price()), currency) : QuoteText.MISSING);
        percent.setText(both ? SpreadMemory.percent(bidShown, askShown).map(QuoteText::percent).orElse("") : "");
    }

    private Quote write(Optional<Quote> quote, Label price, Label size, VBox cell, String currency) {
        boolean priced = quote.filter(now -> now.price().signum() > 0).isPresent();
        price.setText(priced ? QuoteText.price(quote.get().price(), currency) : quote.isPresent() ? DepthText.NO_LIMIT : QuoteText.MISSING);
        size.setText(quote.map(Quote::size).filter(pieces -> pieces != null && pieces.signum() > 0).map(pieces -> QuoteText.volume(pieces) + " Stück").orElse(""));
        cell.setCursor(priced && onPrice != null ? Cursor.HAND : Cursor.DEFAULT);
        return priced ? quote.get() : null;
    }

    @Override protected void layoutChildren() {
        double top = snappedTopInset(), height = getHeight() - top - snappedBottomInset();
        double from = snappedLeftInset(), width = getWidth() - from - snappedRightInset();
        // The gap stands in the middle of the window, above the line between buyers and sellers. Where it gets tight the pieces leave.
        double beside = (width - middle.prefWidth(-1)) / 2 - 8;
        boolean room = wide(bid, bidSize) <= beside && wide(ask, askSize) <= beside;
        for (Label size : new Label[] {bidSize, askSize}) {
            if (size.isManaged() == room) continue;
            size.setManaged(room);
            size.setVisible(room);
        }
        layoutInArea(left, from, top, width, height, 0, HPos.LEFT, VPos.CENTER);
        layoutInArea(right, from, top, width, height, 0, HPos.RIGHT, VPos.CENTER);
        layoutInArea(middle, from, top, width, height, 0, HPos.CENTER, VPos.CENTER);
    }

    /** What a side needs with its pieces beside its name. */
    private static double wide(Label price, Label size) {
        return Math.max(price.prefWidth(-1), NAME + size.prefWidth(-1));
    }

    @Override protected double computePrefHeight(double width) {
        return snappedTopInset() + Math.max(left.prefHeight(-1), middle.prefHeight(-1)) + snappedBottomInset();
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computeMaxHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computePrefWidth(double height) {
        return snappedLeftInset() + left.prefWidth(-1) + middle.prefWidth(-1) + right.prefWidth(-1) + 40 + snappedRightInset();
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }
}
