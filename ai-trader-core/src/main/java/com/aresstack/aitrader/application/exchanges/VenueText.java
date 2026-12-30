package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.application.exchanges.VenueOffer.Standing;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.depth.BookSide;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.OrderValue;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** The comparison of the venues in words, the same in the window and in the answers of the advisors. */
public final class VenueText {
    private VenueText() {
    }

    /** "1 Stück", "1.639 Stück" */
    public static String pieces(BigDecimal quantity) {
        return QuoteText.pieces(quantity) + " Stück";
    }

    /** What the order costs or brings there, with the fee when it is known; empty without a price. */
    public static Optional<String> amount(VenueOffer offer) {
        return offer.value().flatMap(OrderValue::amount).map(QuoteText::money);
    }

    /** What the amount says about the fee, e.g. "inklusive 4,90 € Gebühr"; empty while the fee is not known. */
    public static Optional<String> fee(VenueOffer offer, boolean buy) {
        return offer.value().filter(value -> value.total().isPresent()).flatMap(value -> value.fee().total()).map(fee ->
                fee.amount().signum() == 0 ? "gebührenfrei" : (buy ? "inklusive " : "nach Abzug von ") + QuoteText.money(fee) + " Gebühr");
    }

    /** By how much one offer beats another, e.g. "3,20 € günstiger als bei Demo Xetra"; empty when they are alike or cannot be compared. */
    public static Optional<String> better(VenueOffer other, boolean buy) {
        return other.behind().filter(VenueText::noticeable)
                .map(difference -> QuoteText.money(difference) + (buy ? " günstiger als bei " : " mehr als bei ") + other.listing().venue());
    }

    static boolean noticeable(Money difference) {
        return difference.amount().compareTo(new BigDecimal("0.005")) >= 0;
    }

    /** Why a venue is not compared with the best one, in a word or two for a table; empty when nothing stands in the way. */
    public static Optional<String> apart(VenueOffer offer) {
        return switch (offer.standing()) {
            case NOW -> Optional.empty();
            case PARTLY -> offer.pieces().map(size -> "nur " + pieces(size));
            case DELAYED -> Optional.of("verzögert");
            case BEFORE -> Optional.of(offer.session().closed() ? "geschlossen" : "alter Kurs");
            case NONE -> Optional.of(offer.quote().freshness() == Freshness.WAITING ? "lädt …" : "kein Kurs");
        };
    }

    /** What stands in the way of getting this price now, as the end of a sentence about the venue; empty when nothing does. */
    public static Optional<String> caution(VenueOffer offer, boolean buy, Instant now, ZoneId zone) {
        return switch (offer.standing()) {
            case NOW -> Optional.empty();
            case PARTLY -> offer.pieces().map(size -> "zu diesem Kurs liegen dort nur " + pieces(size));
            case DELAYED -> Optional.of("der Kurs ist verzögert");
            case BEFORE -> Optional.of(offer.session().closed() ? "geschlossen" + opens(offer.session(), now, zone).map(when -> ", öffnet " + when).orElse("")
                    : offer.priceTime().map(time -> "letzter Kurs " + QuoteText.age(time, now, zone)).orElse("der Kurs ist alt"));
            case NONE -> Optional.of(offer.quote().unpriced(buy ? BookSide.ASK : BookSide.BID) ? "dort warten gerade nur Aufträge ohne Limit"
                    : offer.quote().freshness() == Freshness.WAITING ? "noch kein Kurs" : buy ? "niemand verkauft dort gerade" : "niemand kauft dort gerade");
        };
    }

    /** A price with its currency, e.g. "3,84 €", "125,00 USD". */
    public static String each(BigDecimal price, String currency) {
        return QuoteText.price(price) + " " + QuoteText.currency(currency == null || currency.isBlank() ? "EUR" : currency);
    }

    /** When a closed venue opens, e.g. "um 15:30", "morgen um 07:30"; empty when that is not known. */
    static Optional<String> opens(VenueSession session, Instant now, ZoneId zone) {
        return session.changes().filter(time -> session.closed()).map(time -> QuoteText.when(time, now, zone));
    }

    private static boolean sameDay(Instant one, Instant other, ZoneId zone) {
        return LocalDate.ofInstant(one, zone).equals(LocalDate.ofInstant(other, zone));
    }

    /** The gap between bid and ask in cents and percent, e.g. "7 Cent (1,85 %)"; empty without both sides. */
    public static Optional<String> spread(VenueQuote quote) {
        return quote.bid().isEmpty() || quote.ask().isEmpty() ? Optional.empty() : spread(quote.bid().get().price(), quote.ask().get().price(), quote.currency());
    }

    /** The same for two prices; empty while they cross, as before an auction. */
    public static Optional<String> spread(BigDecimal bid, BigDecimal ask, String currency) {
        return SpreadMemory.percent(bid, ask).map(percent -> QuoteText.gap(ask.subtract(bid), currency) + " (" + QuoteText.percent(percent) + ")");
    }

    /**
     * One venue of a comparison in full, as an advisor reads it out: "Demo Xetra: 2.001,50 €, 3,20 € mehr; Kurs 101,62 €, vor 20 s;
     * Spanne 2 Cent (0,02 %); 1.200 Stück zu diesem Kurs; geöffnet bis 17:30".
     */
    public static String told(VenueOffer offer, boolean buy, Instant now, ZoneId zone) {
        List<String> parts = new ArrayList<>();
        parts.add(amount(offer).orElse("kein Kurs") + offer.behind().filter(VenueText::noticeable)
                .map(difference -> ", " + QuoteText.money(difference) + (buy ? " mehr" : " weniger")).orElse(""));
        offer.price().ifPresent(price -> parts.add("Kurs " + each(price.price(), offer.quote().currency())
                + offer.priceTime().map(time -> ", " + QuoteText.age(time, now, zone)).orElse("")));
        spread(offer.quote()).ifPresent(spread -> parts.add("Spanne " + spread));
        if (offer.standing() != Standing.PARTLY) offer.pieces().ifPresent(size -> parts.add(pieces(size) + " zu diesem Kurs"));
        caution(offer, buy, now, zone).or(() -> Optional.of(QuoteText.session(offer.session(), now, zone)).filter(until -> !until.isEmpty()).map(until -> "geöffnet " + until))
                .ifPresent(parts::add);
        return offer.listing().venue() + (offer.direct() ? " (Direkthandel)" : "") + ": " + String.join("; ", parts);
    }

    /** The same for the best offer of a comparison: only one that can be had now is worth the word. */
    public static Optional<String> withoutHome(HomeExchange home, VenueOffer offer, SpreadMemory memory, Instant now, ZoneId zone) {
        return offer.standing() == Standing.NOW || offer.standing() == Standing.PARTLY ? withoutHome(home, offer.quote(), memory, now, zone) : Optional.empty();
    }

    /**
     * What a closed home exchange means for the price now: that the gap between bid and ask is usually wider, or, once it was
     * measured, by how much. Empty while the home exchange trades, and when the gap is no wider than usual.
     *
     * @param quote the current price of a venue that is not the home exchange itself
     */
    public static Optional<String> withoutHome(HomeExchange home, VenueQuote quote, SpreadMemory memory, Instant now, ZoneId zone) {
        Optional<Quote> bid = quote.bid(), ask = quote.ask();
        if (!home.closed() || home.is(quote.listing()) || bid.isEmpty() || ask.isEmpty()) return Optional.empty();
        Optional<Instant> opens = home.session().changes().filter(time -> sameDay(time, now, zone));
        String why = opens.map(time -> home.name() + " öffnet erst um " + QuoteText.moment(time, now, zone) + ". Bis dahin ist die Spanne ")
                .orElse(home.name() + " hat geschlossen. Solange ist die Spanne ");
        Optional<BigDecimal> usual = memory.usual(quote.listing(), true);
        Optional<BigDecimal> current = SpreadMemory.percent(bid.get(), ask.get());
        if (usual.isEmpty() || current.isEmpty()) return Optional.of(why + "meist größer.");
        if (current.get().compareTo(usual.get().multiply(new BigDecimal("1.15"))) < 0) return Optional.empty();
        BigDecimal middle = bid.get().price().add(ask.get().price()).divide(BigDecimal.valueOf(2));
        BigDecimal then = middle.multiply(usual.get()).movePointLeft(2);
        BigDecimal gap = ask.get().price().subtract(bid.get().price());
        BigDecimal rounded = then.setScale(gap.compareTo(new BigDecimal("0.02")) < 0 ? 3 : 2, java.math.RoundingMode.HALF_UP);
        if (rounded.signum() == 0 || rounded.compareTo(gap) >= 0) return Optional.of(why + "meist größer.");
        return Optional.of(why + "größer: " + QuoteText.gap(gap, quote.currency()) + " statt sonst " + QuoteText.gap(rounded, quote.currency()) + ".");
    }
}
