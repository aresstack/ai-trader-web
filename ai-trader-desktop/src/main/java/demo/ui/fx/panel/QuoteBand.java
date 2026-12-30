package demo.ui.fx.panel;

import com.aresstack.aitrader.application.depth.DepthText;
import com.aresstack.aitrader.application.exchanges.QuoteText;
import com.aresstack.aitrader.application.exchanges.SpreadMemory;
import com.aresstack.aitrader.application.exchanges.VenueText;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.OrderDraft.Side;
import com.aresstack.aitrader.domain.depth.BookSide;
import demo.ui.fx.ui.PriceGlow;
import demo.ui.fx.ui.TextWidths;
import javafx.css.PseudoClass;
import javafx.geometry.HPos;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Bid, spread and ask of one venue in large figures: what a sale brings, what a purchase costs, and what lies between. It
 * looks the same in every window about prices. A click on a price prepares an order with it as the limit. A price that has moved
 * lights up for a moment.
 */
final class QuoteBand extends Region {
    private static final PseudoClass NARROW = PseudoClass.getPseudoClass("narrow");
    /** Room for "Brief" and the space beside it. */
    private static final double ROOMY = 400, NAME = 32;
    private final Label bid = new Label(), ask = new Label(), gap = new Label(), bidSize = new Label(), askSize = new Label(), percent = new Label();
    private final PriceGlow bidLight = new PriceGlow(bid), askLight = new PriceGlow(ask);
    private final VBox left, middle, right;
    private final Tooltip spreadTip = new Tooltip();
    private Function<BookSide, Side> prepares;
    private BiConsumer<Side, BigDecimal> onPrice;
    private Quote bidShown, askShown;
    private String currency = "EUR";
    /** The figures with their currency and without it: where it gets tight the currency leaves, which the venue names as well. */
    private String[] whole = {"", "", ""}, bare = {"", "", ""};

    QuoteBand() {
        getStyleClass().add("quote-band");
        named(bid, "quote-bid");
        named(gap, "quote-spread");
        named(ask, "quote-ask");
        left = cell(Pos.CENTER_LEFT, bidLight, caption(BookSide.BID.label()), bidSize);
        middle = cell(Pos.CENTER, gap, caption("Spanne"), percent);
        right = cell(Pos.CENTER_RIGHT, askLight, askSize, caption(BookSide.ASK.label()));
        explained(left, BookSide.BID, "Geldkurs: So viel bekommst du je Stück, wenn du sofort verkaufst.");
        explained(right, BookSide.ASK, "Briefkurs: So viel zahlst du je Stück, wenn du sofort kaufst.");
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

    private static void named(Label value, String id) {
        value.setId(id);
        value.getStyleClass().add("quote-value");
        value.setMinWidth(USE_PREF_SIZE);
    }

    /** What the price of a side means, and what a click on it does right now. */
    private void explained(VBox cell, BookSide side, String meaning) {
        Tooltip tip = new Tooltip(meaning);
        tip.setOnShowing(event -> {
            Quote quote = shown(side);
            tip.setText(onPrice == null || quote == null ? meaning : meaning + "\nKlick: " + (prepares.apply(side) == Side.BUY ? "Kauf" : "Verkauf")
                    + " mit Limit " + VenueText.each(quote.price(), currency) + " vorbereiten");
        });
        Tooltip.install(cell, tip);
    }

    private static VBox cell(Pos side, Node value, Label... captions) {
        HBox above = new HBox(5, captions);
        above.setAlignment(side);
        VBox cell = new VBox(above, value);
        cell.setAlignment(side);
        cell.setPickOnBounds(false);
        return cell;
    }

    private void clicks(VBox cell, BookSide side) {
        cell.setOnMouseClicked(event -> {
            Quote quote = shown(side);
            if (onPrice != null && quote != null && event.getButton() == MouseButton.PRIMARY && event.isStillSincePress()) onPrice.accept(prepares.apply(side), quote.price());
        });
    }

    private Quote shown(BookSide side) {
        return side == BookSide.BID ? bidShown : askShown;
    }

    /** The order that is carried out at once: whoever sells gets the bid, whoever buys pays the ask. */
    static Side meets(BookSide side) {
        return side == BookSide.BID ? Side.SELL : Side.BUY;
    }

    /**
     * What a click on the bid or the ask does.
     *
     * @param which   the order such a click prepares, {@link #meets} or the one the window is asked about
     * @param prepare fills the order window with this price as the limit; nothing is sent
     */
    void setOnPrice(Function<BookSide, Side> which, BiConsumer<Side, BigDecimal> prepare) {
        prepares = which;
        onPrice = prepare;
    }

    /** What the gap means for the user, e.g. what buying and selling again would lose; for its tooltip. */
    void explain(String spread) {
        spreadTip.setText(spread);
    }

    void clear() {
        show(null, Optional.empty(), Optional.empty());
    }

    /** A price of zero stands for orders without a limit; it is said, but it is no price. */
    void show(Listing venue, Optional<Quote> bidNow, Optional<Quote> askNow) {
        currency = venue == null || venue.currency() == null || venue.currency().isBlank() ? "EUR" : venue.currency();
        bidShown = write(bidNow, bidSize, left);
        askShown = write(askNow, askSize, right);
        light(bidLight, venue, bidShown);
        light(askLight, venue, askShown);
        boolean both = bidShown != null && askShown != null && askShown.price().compareTo(bidShown.price()) >= 0;
        BigDecimal between = both ? askShown.price().subtract(bidShown.price()) : null;
        percent.setText(both ? SpreadMemory.percent(bidShown, askShown).map(QuoteText::percent).orElse("") : "");
        whole = new String[] {price(bidNow, currency), both ? QuoteText.gap(between, currency) : QuoteText.MISSING, price(askNow, currency)};
        bare = currency.equals("EUR") ? whole : new String[] {price(bidNow, "EUR"), both ? QuoteText.price(between) : QuoteText.MISSING, price(askNow, "EUR")};
        fit();
    }

    /** A price in euros needs no currency beside it, so asking for euros gives the bare figure. */
    private static String price(Optional<Quote> quote, String currency) {
        return quote.map(now -> now.price().signum() > 0 ? QuoteText.price(now.price(), currency) : DepthText.NO_LIMIT).orElse(QuoteText.MISSING);
    }

    private void fit() {
        Label[] figures = {bid, gap, ask};
        double side = 0, room = (getWidth() - snappedLeftInset() - snappedRightInset() - TextWidths.of(whole[1], gap.getFont())) / 2 - 8;
        for (int k = 0; k < 3; k += 2) side = Math.max(side, TextWidths.of(whole[k], figures[k].getFont()));
        String[] fitting = getWidth() <= 0 || side <= room ? whole : bare;
        for (int k = 0; k < 3; k++) if (!fitting[k].equals(figures[k].getText())) figures[k].setText(fitting[k]);
    }

    private static void light(PriceGlow light, Listing venue, Quote quote) {
        light.price(venue == null ? null : venue.id(), quote == null ? null : quote.price(), quote == null ? null : quote.time());
    }

    private Quote write(Optional<Quote> quote, Label size, VBox cell) {
        boolean priced = quote.filter(now -> now.price().signum() > 0).isPresent();
        size.setText(quote.map(Quote::size).filter(pieces -> pieces != null && pieces.signum() > 0).map(pieces -> QuoteText.volume(pieces) + " Stück").orElse(""));
        cell.setCursor(priced && onPrice != null ? Cursor.HAND : Cursor.DEFAULT);
        return priced ? quote.get() : null;
    }

    @Override protected void layoutChildren() {
        fit();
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
