package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.marketdata.PriceCandidate;
import com.aresstack.aitrader.domain.trading.marketdata.SourceRating;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * What one source says a security is worth: a venue, the issuer of a warrant on it, another provider, or a calculation. One line
 * in the window "Kursquellen".
 *
 * @param source  how the user knows it, e.g. "Xetra"
 * @param listing the venue; empty for a source nobody trades at
 * @param direct  whether trading there means trading with the issuer or a partner of the bank
 * @param price   the same figure the window "Kurse" shows for this venue; empty while there is none
 * @param traded  whether somebody has traded at this price; otherwise it is what is bid
 * @param at      when it was made; empty when the source does not say
 * @param pieces  traded there on that day; empty when that is not known, and for a product: its price is made by the issuer, not by the trading
 * @param width   up to which distance in percent another price means the same: the one where a purchase and a sale differ anyway
 * @param away    how far it is from the price on screen in percent; empty when the two cannot be compared
 * @param apart   whether that is so far that the two do not mean the same
 * @param remark  what to know about it, in a few words; empty when there is nothing
 * @param details whole sentences for whoever wants to know more
 */
public record KnownPrice(String source, Optional<Listing> listing, boolean direct, Optional<BigDecimal> price, String currency, boolean traded, Optional<Instant> at,
                         Freshness freshness, Optional<BigDecimal> pieces, BigDecimal width, Optional<BigDecimal> away, boolean apart, String remark, List<String> details) {
    /** The remark of a source that has not answered yet. */
    public static final String LOADING = "lädt …";
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100), CENT = new BigDecimal("0.01");
    /** Prices of a moment differ by that much between two venues, and by more once an exchange rate stands between them. */
    private static final BigDecimal ALIKE = new BigDecimal("0.5"), CONVERTED = BigDecimal.ONE;

    /**
     * Who can be trusted most comes first: current venues, those with the most trading before the others and the issuer before those
     * where nobody trades, then other sources, then old prices.
     */
    static final Comparator<KnownPrice> ORDER = Comparator.comparingInt(KnownPrice::rank)
            .thenComparing(price -> price.freshness == Freshness.CURRENT ? price.pieces.orElse(BigDecimal.ZERO) : BigDecimal.ZERO, Comparator.reverseOrder())
            .thenComparing(KnownPrice::direct, Comparator.reverseOrder())
            .thenComparing(price -> price.freshness == Freshness.CURRENT ? Instant.MAX : price.at.orElse(Instant.EPOCH), Comparator.reverseOrder())
            .thenComparing(KnownPrice::source);

    private int rank() {
        if (price.isEmpty()) return 4;
        return listing.isEmpty() ? 2 : switch (freshness) {
            case CURRENT -> 0;
            case DELAYED -> 1;
            default -> 3;
        };
    }

    /** What a venue has sent. */
    static KnownPrice of(VenueQuote quote, ProductLink link, Instant now, ZoneId zone) {
        Listing venue = quote.listing();
        Optional<QuoteFacts> facts = quote.snapshot().map(snapshot -> QuoteFacts.of(link.instrument(), snapshot, link.product(), VenueHistory.NONE, now, zone));
        Optional<BigDecimal> price = facts.flatMap(QuoteFacts::price);
        Optional<Instant> at = facts.flatMap(QuoteFacts::at);
        // Others may want to buy and sell right now although nobody has traded for hours; then the price itself is old.
        Freshness freshness = quote.freshness() == Freshness.CURRENT && at.filter(made -> made.isBefore(now.minus(ExchangeComparison.DEFAULT_STALE_AFTER))).isPresent()
                ? Freshness.STALE : quote.freshness();
        boolean direct = VenueOffers.direct(venue, VenueOffers.issuer(link));
        VenueSession session = VenueOffers.session(link.instrument(), quote, now);
        String closed = "geschlossen" + VenueText.opens(session, now, zone).map(when -> ", öffnet " + when).orElse("");
        String remark = switch (freshness) {
            case FAILED -> "nicht erreichbar";
            case WAITING -> LOADING;
            case DELAYED -> price.isEmpty() ? "kein Kurs" : "kommt verzögert";
            case STALE -> session.closed() ? closed : price.isEmpty() ? "kein Kurs" : direct ? "stellt keine Kurse" : link.product() ? "lange kein neuer Kurs" : "lange kein Handel";
            case CURRENT -> price.isEmpty() ? "kein Kurs" : "";
        };
        List<String> details = new ArrayList<>();
        String currency = link.instrument().isIndex() ? "" : quote.currency();
        if (!link.instrument().isIndex()) {
            if (quote.bid().isPresent() && quote.ask().isPresent()) {
                details.add("Geld " + VenueText.each(quote.bid().get().price(), currency) + ", Brief " + VenueText.each(quote.ask().get().price(), currency)
                        + VenueText.spread(quote).map(gap -> ", Spanne " + gap).orElse(""));
            }
            facts.flatMap(QuoteFacts::pieces).ifPresent(pieces -> details.add(QuoteText.pieces(pieces) + " Stück an diesem Tag gehandelt"));
        }
        if (session.closed()) details.add(Character.toUpperCase(closed.charAt(0)) + closed.substring(1));
        quote.error().ifPresent(details::add);
        BigDecimal width = ALIKE.max(quote.spreadPercent().orElse(ALIKE));
        // A cent up or down is nothing, but for a cheap warrant it is a lot in percent.
        if (link.product() && price.isPresent()) width = width.max(CENT.multiply(HUNDRED).divide(price.get(), 4, RoundingMode.HALF_UP));
        return new KnownPrice(venue.venue(), Optional.of(venue), direct, price, currency, facts.filter(QuoteFacts::traded).isPresent(), at, freshness,
                link.product() ? Optional.empty() : facts.flatMap(QuoteFacts::pieces), width, Optional.empty(), false, remark, details);
    }

    /** What somebody says who is no venue. Nobody can trade at such a price. */
    static KnownPrice of(SourceRating rating, String currency, Instant now) {
        PriceCandidate candidate = rating.candidate();
        Optional<BigDecimal> price = rating.normalized().map(value -> value.setScale(Math.min(4, Math.max(2, value.stripTrailingZeros().scale())), RoundingMode.HALF_UP));
        String remark = price.isEmpty() ? "kein Kurs" : switch (candidate.kind()) {
            case VENUE_QUOTE -> "";
            case ISSUER_INDICATION -> "nicht handelbar, vom Emittenten";
            case DERIVED_LINEAR -> "nicht handelbar, zurückgerechnet";
            case DERIVED_APPROXIMATE -> "nicht handelbar, grob zurückgerechnet";
            case THIRD_PARTY -> "nicht handelbar, andere Quelle";
        };
        Freshness freshness = rating.effectiveQuality() == DataQuality.DELAYED ? Freshness.DELAYED : rating.effectiveQuality() == DataQuality.STALE
                || candidate.age(now).filter(age -> age.compareTo(ExchangeComparison.DEFAULT_STALE_AFTER) > 0).isPresent() ? Freshness.STALE : Freshness.CURRENT;
        List<String> details = new ArrayList<>();
        if (!candidate.derivation().isEmpty()) details.add("Herkunft: " + candidate.derivation());
        if (rating.delay() != null && rating.delay().compareTo(Duration.ofMinutes(1)) >= 0) details.add("Kommt etwa " + rating.delay().toMinutes() + " Minuten später an");
        if (!candidate.note().isEmpty()) details.add(candidate.note());
        return new KnownPrice(candidate.sourceLabel(), Optional.empty(), false, price, currency, false, Optional.ofNullable(candidate.asOf()), freshness, Optional.empty(),
                ALIKE, Optional.empty(), false, remark, details);
    }

    /** Whether it says what the security is worth now. */
    public boolean current() {
        return price.isPresent() && freshness == Freshness.CURRENT;
    }

    /** The same price with its distance from the one on screen; in another currency it is converted for that. */
    KnownPrice against(KnownPrice shown, CurrencyRates rates) {
        if (price.isEmpty() || shown.price.isEmpty() || shown.price.get().signum() <= 0) return this;
        boolean foreign = !currency.isBlank() && !shown.currency.isBlank() && !currency.equals(shown.currency);
        Optional<BigDecimal> same = foreign ? rates.convert(new Money(price.get(), currency), shown.currency).map(Money::amount) : price;
        List<String> more = new ArrayList<>(details);
        if (foreign && same.isPresent()) {
            more.add("Umgerechnet " + VenueText.each(same.get().setScale(2, RoundingMode.HALF_UP), shown.currency)
                    + rates.rate(currency, shown.currency).map(ExchangeRate::describe).map(rate -> ", " + rate).orElse(""));
        }
        Optional<BigDecimal> gap = same.map(value -> value.subtract(shown.price.get()).multiply(HUNDRED).divide(shown.price.get(), 4, RoundingMode.HALF_UP));
        BigDecimal alike = width.max(shown.width).max(foreign ? CONVERTED : ALIKE);
        return new KnownPrice(source, listing, direct, price, currency, traded, at, freshness, pieces, width, gap, gap.filter(value -> value.abs().compareTo(alike) > 0).isPresent(),
                remark, more);
    }

    /** The same with a remark, unless there is something more important to know about it. */
    KnownPrice remarked(String words) {
        return remark.isEmpty() ? new KnownPrice(source, listing, direct, price, currency, traded, at, freshness, pieces, width, away, apart, words, details) : this;
    }

    /** Everything about it, a line for each thing, for whoever points at it. */
    public String more(Instant now, ZoneId zone) {
        List<String> lines = new ArrayList<>();
        lines.add(said(now, zone));
        if (direct) lines.add("Handel direkt mit dem Emittenten oder einem Partner deiner Bank");
        lines.addAll(details);
        return String.join("\n", lines);
    }

    /** Who says what and when, e.g. "Musterbank (Indikation): 50,06 €, von 12:34:05". */
    public String said(Instant now, ZoneId zone) {
        return source + ": " + price.map(value -> currency.isBlank() ? QuoteText.price(value) : VenueText.each(value, currency)).orElse("kein Kurs")
                + at.filter(made -> price.isPresent()).map(made -> ", " + QuoteFacts.made(made.atZone(zone), LocalDate.ofInstant(now, zone))).orElse("");
    }
}
