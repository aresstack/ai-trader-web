package com.aresstack.aitrader.application.depth;

import com.aresstack.aitrader.application.exchanges.QuoteText;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.depth.BookSide;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Optional;

/** The order book in words, the same in the window and in the answers of the advisors. */
public final class DepthText {
    /** What stands where an order without a limit has no price. */
    public static final String NO_LIMIT = "ohne Limit";
    /** Below a twentieth of a cent nobody notices a difference. */
    private static final BigDecimal NOTICEABLE = new BigDecimal("0.0005");

    private DepthText() {
    }

    /**
     * What the shown book means for an order, short enough to stand beside it: "80 Stück zum besten Preis, 25,15 €." or
     * "2.000 Stück im Schnitt zu 25,17 €, 2 Cent über dem besten Preis."
     */
    public static String order(DepthFill fill, String currency) {
        boolean buy = fill.side() == OrderDraft.Side.BUY;
        if (fill.average().isEmpty()) return buy ? "Gerade bietet hier niemand etwas an." : "Gerade will hier niemand kaufen.";
        String average = price(rounded(fill.average().get(), fill.best().get()), currency);
        if (!fill.complete()) return (buy ? "Angeboten werden nur " : "Gesucht werden nur ") + pieces(fill.filled()) + ", im Schnitt zu " + average + ".";
        String pieces = pieces(fill.quantity());
        if (fill.worse().compareTo(NOTICEABLE) < 0) return pieces + " zum besten Preis, " + price(fill.best().get(), currency) + ".";
        return pieces + " im Schnitt zu " + average + ", " + QuoteText.gap(fill.worse().setScale(3, RoundingMode.HALF_UP), currency)
                + (buy ? " über" : " unter") + " dem besten Preis.";
    }

    /**
     * The same where there is no book but one price of an issuer or a partner of the bank: "520 Stück kosten 1.996,80 €, ohne
     * Gebühr.", or that the price holds for fewer pieces.
     *
     * @param quote the side of the quote the order meets; empty when nobody quotes it
     */
    public static String quoted(OrderDraft.Side side, BigDecimal quantity, Optional<Quote> quote, String currency) {
        boolean buy = side == OrderDraft.Side.BUY;
        if (quote.filter(found -> found.price().signum() > 0).isEmpty()) return buy ? "Gerade kannst du hier nicht kaufen." : "Gerade kannst du hier nicht verkaufen.";
        BigDecimal size = quote.get().size();
        if (size != null && size.signum() > 0 && size.compareTo(quantity) < 0) return "Der Preis gilt nur für " + pieces(size) + ".";
        return pieces(quantity) + (buy ? " kosten " : " bringen ") + QuoteText.money(new Money(quantity.multiply(quote.get().price()), code(currency))) + ", ohne Gebühr.";
    }

    /**
     * That a venue has no order book, and whose price counts there instead.
     *
     * @param direct  the trade is with the issuer or a partner of the bank, not at an exchange
     * @param product whether it is a warrant or a certificate, which its issuer quotes
     */
    public static String bookless(boolean direct, boolean product, String venue) {
        if (direct) return "Kein Orderbuch: Hier gilt allein der Kurs " + (product ? "des Emittenten." : "von " + venue + ".");
        return product ? "Kein Orderbuch, nur der Kurs dieses Handelsplatzes." : "Für diesen Handelsplatz gibt es kein Orderbuch.";
    }

    /** What buying and selling again at once would lose, for the tooltip of the spread. */
    public static String lost(BigDecimal quantity, BigDecimal gap, String currency) {
        return "Wer " + pieces(quantity) + " kauft und sofort wieder verkauft, verliert " + QuoteText.money(new Money(quantity.multiply(gap), code(currency))) + " durch die Spanne.";
    }

    /** One step, as an advisor reads it out: "Geld 25,13 €: 1.200 Stück, 4 Aufträge, auffällig groß". */
    public static String step(DepthPicture.Step step, String currency) {
        return plain(step, currency) + (step.large() ? ", auffällig groß" : "");
    }

    private static String plain(DepthPicture.Step step, String currency) {
        String orders = step.orders().isEmpty() ? "" : ", " + orders(step.orders().getAsInt());
        return step.side().label() + " " + step.price().map(price -> price(price, currency)).orElse(NO_LIMIT) + ": " + pieces(step.size()) + orders;
    }

    /** What taking everything up to a step means: "Bis hier 1.700 Stück, im Schnitt 25,14 €"; for its tooltip. */
    public static String upTo(DepthPicture.Step step, String currency) {
        return "Bis hier " + pieces(step.sum()) + step.average().map(average -> ", im Schnitt "
                + price(rounded(average, step.price().orElse(average)), currency)).orElse("");
    }

    /**
     * A step that stands out, with its distance from the best price of its side: "Geld 25,05 €: 12.000 Stück, 4 Aufträge, 0,32 %
     * unter dem besten Geldkurs"; at the best price itself nothing follows.
     */
    public static String standsOut(DepthPicture.Step step, DepthPicture picture, String currency) {
        BigDecimal best = picture.best(step.side()).flatMap(DepthPicture.Step::price).orElseThrow(), price = step.price().orElseThrow();
        String away = best.compareTo(price) == 0 ? "" : ", " + QuoteText.percent(price.subtract(best).abs().movePointRight(2).divide(best, MathContext.DECIMAL32))
                + (step.side() == BookSide.BID ? " unter dem besten Geldkurs" : " über dem besten Briefkurs");
        return plain(step, currency) + away;
    }

    /** Which side has more, e.g. "Käufer 62 %"; the larger one is named. */
    public static String demand(double share) {
        long buyers = Math.round(share * 100);
        return buyers >= 50 ? "Käufer " + buyers + " %" : "Verkäufer " + (100 - buyers) + " %";
    }

    public static String orders(int count) {
        return count == 1 ? "1 Auftrag" : QuoteText.pieces(BigDecimal.valueOf(count)) + " Aufträge";
    }

    private static String pieces(BigDecimal pieces) {
        return QuoteText.pieces(pieces) + " Stück";
    }

    private static String price(BigDecimal price, String currency) {
        return QuoteText.price(price) + " " + QuoteText.currency(code(currency));
    }

    private static String code(String currency) {
        return currency == null || currency.isBlank() ? "EUR" : currency;
    }

    /** An average has endless digits: as many as the prices themselves have, one more for cheap securities. */
    private static BigDecimal rounded(BigDecimal average, BigDecimal price) {
        return average.setScale(Math.max(price.abs().compareTo(BigDecimal.TEN) < 0 ? 3 : 2, price.stripTrailingZeros().scale()), RoundingMode.HALF_UP);
    }
}
