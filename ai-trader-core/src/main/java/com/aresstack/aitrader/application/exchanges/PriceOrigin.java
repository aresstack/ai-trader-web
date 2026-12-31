package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.defaults.SelectionPolicy;
import com.aresstack.aitrader.application.venue.VenueRanking.Choice;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.marketdata.ConsolidatedPrice;
import com.aresstack.aitrader.domain.trading.marketdata.PriceKind;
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
import java.util.stream.Stream;

/**
 * Where the price on screen comes from, how old it is, why the program takes the one of this venue, and whether the others agree:
 * the answer of the window "Kursquellen" in whole sentences, and below it what everybody else says.
 *
 * @param shown     the price on screen
 * @param from      who makes it and what it means; empty while there is no price
 * @param age       how old it is, and why there is no newer one; empty while there is no price
 * @param why       why this venue
 * @param agreement whether the current prices of the others mean the same; empty when nobody else has one to give
 * @param doubtful  whether they do not, so that another venue tells more
 * @param behind    for a product what moves it; empty for everything else and while nothing is known about it
 * @param rows      every source, the one on screen among them, the most reliable first
 */
public record PriceOrigin(KnownPrice shown, String from, String age, VenueReason why, String agreement, boolean doubtful, Optional<Behind> behind, List<KnownPrice> rows) {
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final Duration SILENT = Duration.ofMinutes(5);

    /**
     * The share or the index behind a product.
     *
     * @param words what it is worth and what the issuer reckons with, e.g. "50,00 € bei Xetra, gerade eben. Der Emittent rechnet mit 50,06 €."
     * @param more  who else says what about it, one line each
     */
    public record Behind(Instrument share, String words, List<String> more) {
    }

    /**
     * What there is to go by at one moment.
     *
     * @param listing  the venue on screen
     * @param venues   what every venue of the security has sent
     * @param others   what is said by others than its venues; for a product about what it follows; null while nothing is known
     * @param share    for a product the price of what it follows; null while there is none
     * @param policy   how the program chooses a venue; null when it has no rules
     * @param provider who delivers the prices, e.g. "comdirect"; empty when they are invented
     * @param compared what the comparison of the venues has brought for the security
     */
    public record Known(ProductLink link, Listing listing, List<VenueQuote> venues, ConsolidatedPrice others, MarketDataSnapshot share, SelectionPolicy policy,
                        CurrencyRates rates, String provider, List<Choice> compared) {
        public Known(ProductLink link, Listing listing, List<VenueQuote> venues, ConsolidatedPrice others, MarketDataSnapshot share, SelectionPolicy policy,
                     CurrencyRates rates, String provider) {
            this(link, listing, venues, others, share, policy, rates, provider, List.of());
        }

        private Stream<SourceRating> elsewhere() {
            return others == null ? Stream.empty() : others.ratings().stream().filter(rating -> rating.candidate().kind() != PriceKind.VENUE_QUOTE);
        }
    }

    public static PriceOrigin of(Known known, Instant now, ZoneId zone) {
        ProductLink link = known.link();
        // What was new when it came may be old by now.
        List<VenueQuote> venues = known.venues().stream().map(row -> row.at(now, ExchangeComparison.DEFAULT_STALE_AFTER)).toList();
        VenueQuote quote = venues.stream().filter(row -> row.listing().id().equals(known.listing().id())).findFirst().orElseGet(() -> VenueQuote.waiting(known.listing()));
        KnownPrice shown = KnownPrice.of(quote, link, now, zone);
        List<KnownPrice> others = Stream.concat(venues.stream().filter(row -> row != quote).map(row -> KnownPrice.of(row, link, now, zone)),
                        link.product() ? Stream.empty() : known.elsewhere().map(rating -> KnownPrice.of(rating, known.others().currency(), now)))
                .map(price -> price.against(shown, known.rates())).toList();
        Agreement agreement = Agreement.of(shown, others);
        List<BigDecimal> traded = Stream.concat(Stream.of(shown), others.stream()).filter(KnownPrice::current).map(KnownPrice::pieces).flatMap(Optional::stream).toList();
        Optional<BigDecimal> most = traded.size() < 2 ? Optional.empty() : traded.stream().max(Comparator.naturalOrder());
        List<KnownPrice> rows = Stream.concat(Stream.of(shown), others.stream()).sorted(KnownPrice.ORDER).map(row -> !row.current() ? row
                : row.apart() ? row.remarked("weicht ab") : most.isPresent() && row.pieces().equals(most) ? row.remarked("meister Handel heute") : row).toList();
        return new PriceOrigin(shown, from(shown, link, known.provider()), age(shown, quote, link, now, zone),
                VenueReason.of(known.policy(), link.instrument(), known.venues().stream().map(VenueQuote::listing).toList(), known.listing(), known.compared()),
                agreement.words(), agreement.doubtful(), behind(known, now, zone), rows);
    }

    private static String from(KnownPrice shown, ProductLink link, String provider) {
        if (shown.price().isEmpty()) return "";
        String hands = provider.isEmpty() ? ", für die Demo erfunden. " : ", geliefert von " + provider + ". ";
        if (link.instrument().isIndex()) return "Vom Anbieter des Index" + hands + "Er berechnet ihn laufend aus den Kursen der Aktien darin.";
        String who = !shown.direct() ? "Von der Börse" : link.product() ? "Vom Emittenten" : "Aus dem Direkthandel";
        return who + hands + (shown.traded() ? "Zu diesem Preis wurde dort zuletzt gehandelt." : !link.product() ? "So viel wird dort gerade geboten."
                : shown.direct() ? "So viel zahlt er dir für ein Stück." : "So viel bekommst du dort für ein Stück.");
    }

    private static String age(KnownPrice shown, VenueQuote quote, ProductLink link, Instant now, ZoneId zone) {
        if (shown.price().isEmpty()) return "";
        String quality = quote.quality().orElse("");
        boolean late = VenueQuote.delayed(quality);
        if (shown.at().isEmpty()) return "Von wann er ist, sagt der Platz nicht." + (late ? " Er kommt verzögert an." : "");
        Instant made = shown.at().get();
        Duration old = Duration.between(made, now);
        String since = capital(since(made, now, zone));
        if (late) return since + ". Dieser Platz liefert seine Kurse verzögert.";
        if (old.compareTo(SILENT) < 0) return since + (QuoteFacts.live(quality) ? ", in Echtzeit." : ".");
        VenueSession session = VenueOffers.session(link.instrument(), quote, now);
        if (session.closed()) return since + ". Dort ist geschlossen" + VenueText.opens(session, now, zone).map(when -> ", weiter geht es " + when).orElse("") + ".";
        return since + (shown.traded() ? ". Seitdem hat dort niemand gehandelt." : shown.direct() && link.product() ? ". Seitdem hat er keinen neuen gestellt." : ". Seitdem kam kein neuer.");
    }

    /** What the others say about the price on screen. */
    private record Agreement(String words, boolean doubtful) {
        static Agreement of(KnownPrice shown, List<KnownPrice> others) {
            List<KnownPrice> asked = others.stream().filter(price -> price.listing().isPresent()).toList();
            if (asked.isEmpty()) return new Agreement("", false);
            List<KnownPrice> current = asked.stream().filter(KnownPrice::current).toList();
            if (shown.price().isEmpty()) {
                return new Agreement(current.isEmpty() ? "Gerade hat kein Platz einen aktuellen Kurs." : "Einen aktuellen Kurs gibt es " + (current.size() == 1
                        ? "bei " + current.getFirst().source() : "an " + current.size() + " anderen Plätzen") + ".", !current.isEmpty());
            }
            List<KnownPrice> compared = current.stream().filter(price -> price.away().isPresent()).sorted(Comparator.comparing(price -> price.away().orElseThrow())).toList();
            if (compared.isEmpty()) return new Agreement("Gerade hat kein anderer Platz einen aktuellen Kurs.", false);
            List<KnownPrice> near = compared.stream().filter(price -> !price.apart()).toList();
            return near.size() * 2 < compared.size() ? doubt(shown, compared) : trust(shown, compared, near);
        }

        /** Most of the others say something else. */
        private static Agreement doubt(KnownPrice shown, List<KnownPrice> compared) {
            int half = compared.size() / 2;
            BigDecimal upper = compared.get(half).away().orElseThrow();
            BigDecimal middle = compared.size() % 2 == 1 ? upper : upper.add(compared.get(half - 1).away().orElseThrow()).divide(BigDecimal.TWO);
            BigDecimal price = shown.price().orElseThrow(), other = rounded(price.add(price.multiply(middle).divide(HUNDRED)));
            String lead = !shown.current() ? "Nein, er ist nicht mehr aktuell. Gerade sind es etwa " : compared.size() == 1 ? "Nicht ganz sicher: " + compared.getFirst().source() + " nennt "
                    : "Eher nicht: Die anderen aktuellen Kurse liegen bei ";
            return new Agreement(lead + each(other, shown.currency()) + ", " + QuoteText.percent(middle.abs()) + (middle.signum() < 0 ? " weniger." : " mehr."), true);
        }

        /** At least half of the others say the same. */
        private static Agreement trust(KnownPrice shown, List<KnownPrice> compared, List<KnownPrice> near) {
            BigDecimal most = near.stream().map(price -> price.away().orElseThrow().abs()).max(Comparator.naturalOrder()).orElseThrow();
            boolean same = most.setScale(2, RoundingMode.HALF_UP).signum() == 0, one = near.size() == 1;
            String gap = QuoteText.percent(most) + " daneben.";
            String who = compared.size() == 1 ? near.getFirst().source() + (same ? " nennt denselben." : " liegt " + gap)
                    : (near.size() == compared.size() ? near.size() + " andere aktuelle Kurse" : near.size() + " von " + compared.size() + " anderen aktuellen Kursen")
                    + (same ? one ? " ist gleich." : " sind gleich." : one ? " liegt " + gap : " liegen höchstens " + gap);
            return new Agreement((shown.current() ? "Ja, " : "Ja, obwohl er schon älter ist: ") + who, false);
        }
    }

    /** What moves a product is worth this much, and the issuer may reckon with a price of its own. */
    private static Optional<Behind> behind(Known known, Instant now, ZoneId zone) {
        ProductLink link = known.link();
        if (!link.product() || link.underlying().isEmpty()) return Optional.empty();
        Instrument share = link.underlying().get();
        List<KnownPrice> others = known.elsewhere().map(rating -> KnownPrice.of(rating, share.isIndex() ? "" : known.others().currency(), now)).toList();
        List<String> more = new ArrayList<>();
        for (KnownPrice other : others) {
            more.add(other.said(now, zone));
            more.addAll(other.details());
        }
        List<String> words = new ArrayList<>();
        if (known.share() != null) price(share, known.share(), now, zone).ifPresent(words::add);
        Optional<BigDecimal> reckoned = known.elsewhere().filter(rating -> rating.candidate().kind() == PriceKind.ISSUER_INDICATION)
                .map(SourceRating::normalized).flatMap(Optional::stream).findFirst();
        if (reckoned.isPresent()) words.add("Der Emittent rechnet mit " + each(rounded(reckoned.get()), share.isIndex() ? "" : known.others().currency()) + ".");
        else if (!words.isEmpty() && VenueOffers.session(share, VenueQuote.of(known.share().listing(), known.share(), now), now).closed()) {
            words.add("Dort ist geschlossen, solange schätzt der Emittent ihn selbst.");
        }
        return words.isEmpty() ? Optional.empty() : Optional.of(new Behind(share, String.join(" ", words), List.copyOf(more)));
    }

    private static Optional<String> price(Instrument share, MarketDataSnapshot snapshot, Instant now, ZoneId zone) {
        QuoteFacts facts = QuoteFacts.of(share, snapshot, false, VenueHistory.NONE, now, zone);
        String when = facts.at().map(at -> ", " + since(at, now, zone)).orElse("");
        return facts.price().map(price -> each(price, share.isIndex() ? "" : snapshot.listing().currency()) + (share.isIndex() ? "" : " bei " + snapshot.listing().venue()) + when + ".");
    }

    /** When a price was made: "vor 12 Minuten", and after an hour "von gestern, 17:35". */
    private static String since(Instant made, Instant now, ZoneId zone) {
        return Duration.between(made, now).toHours() < 1 ? QuoteText.ago(made, now) : QuoteFacts.made(made.atZone(zone), LocalDate.ofInstant(now, zone));
    }

    private static String each(BigDecimal price, String currency) {
        return currency.isEmpty() ? QuoteText.price(price) : VenueText.each(price, currency);
    }

    /** A calculated price with as many decimals as it takes to be of use. */
    private static BigDecimal rounded(BigDecimal price) {
        return price.setScale(price.compareTo(BigDecimal.ONE) < 0 ? 3 : 2, RoundingMode.HALF_UP);
    }

    private static String capital(String text) {
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
