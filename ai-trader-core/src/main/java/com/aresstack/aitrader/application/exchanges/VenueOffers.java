package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.exchanges.VenueOffer.Standing;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.cost.TariffCostPlanning;
import com.aresstack.aitrader.application.trading.cost.VenueComparison;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.OrderValue;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Answers one question about all venues of a security: where does this order cost the least right now, or where
 * does it bring the most, fee included and in the currency of the account?
 *
 * <p>What can be had now comes before what cannot: a venue that trades and shows a current price for the whole
 * quantity is ahead of one that shows fewer pieces, of late prices, and of the last price of a closed exchange,
 * however good those look. Within a group the amount decides. Venues whose fee is not known follow those whose
 * fee is, because their real cost can only be higher; when no fee is known at all, the price decides.
 */
public final class VenueOffers {
    public static final String ACCOUNT = "EUR";
    /** The last prices of a day arrive with the closing auction; one made this long after the end means longer hours. */
    private static final Duration LONGER_HOURS = Duration.ofMinutes(10);
    private static final Set<String> DIRECT_WORDS = Set.of("livetrading", "live trading", "direkthandel", "direkt", "außerbörslich",
            "ausserbörslich", "over the counter");
    private static final Set<String> DIRECT_IDS = Set.of("LT", "LTR", "OTC");
    /**
     * Names of banks that quote securities themselves. No exchange is called after a bank, so a venue with such a name is the
     * trade with it. "LS Exchange" is an exchange, "Lang &amp; Schwarz" the house behind it.
     */
    private static final Set<String> BANKS = Set.of("bank", "société générale", "societe generale", "bnp", "unicredit", "hypovereinsbank", "hvb",
            "hsbc", "vontobel", "ubs", "citi", "goldman", "morgan stanley", "j.p. morgan", "jp morgan", "jpmorgan", "lbbw", "barclays",
            "natixis", "lang & schwarz");
    /** Words of a company's name that do not tell it from another one. */
    private static final Set<String> COMMON_WORDS = Set.of("bank", "banque", "group", "gruppe", "holding", "international", "markets",
            "securities", "emittent", "issuer", "europe", "deutschland", "germany", "börse", "london", "frankfurt", "stuttgart", "düsseldorf",
            "münchen", "hamburg", "hannover", "berlin", "demo");

    /**
     * What is asked for.
     *
     * @param issuer       issuer of a warrant or certificate; empty when unknown
     * @param productGroup product group as the tariff names it; empty when unknown
     */
    public record Order(OrderDraft.Side side, BigDecimal quantity, String issuer, String productGroup) {
        public Order {
            Objects.requireNonNull(side, "side");
            if (quantity == null || quantity.signum() <= 0) throw new IllegalArgumentException("The quantity must be positive.");
            issuer = issuer == null ? "" : issuer;
            productGroup = productGroup == null ? "" : productGroup;
        }

        public static Order of(Instrument instrument, OrderDraft.Side side, BigDecimal quantity) {
            return of(ProductLink.itself(instrument), side, quantity);
        }

        /** With the issuer and the kind of a product from its terms, where the broker names neither. */
        public static Order of(ProductLink link, OrderDraft.Side side, BigDecimal quantity) {
            String group = VenueOffers.productGroup(link.instrument());
            return new Order(side, quantity, VenueOffers.issuer(link), group.isEmpty() ? link.type().tariffGroup() : group);
        }

        public boolean buy() {
            return side == OrderDraft.Side.BUY;
        }
    }

    /**
     * @param currency currency the amounts are compared in: the account's, or the only one there is without an exchange rate
     * @param rows     every venue, the best first
     */
    public record Answer(Instrument instrument, Order order, String currency, List<VenueOffer> rows, Instant at) {
        public Answer {
            rows = List.copyOf(rows);
        }

        public Optional<VenueOffer> best() {
            return rows.stream().filter(row -> row.rank() == 1).findFirst();
        }

        public Optional<VenueOffer> row(ListingId id) {
            return rows.stream().filter(row -> row.listing().id().equals(id)).findFirst();
        }

        /** The dearest venue that can be compared with the best one; empty when there is none. */
        public Optional<VenueOffer> last() {
            return rows.stream().filter(row -> row.behind().isPresent()).reduce((first, second) -> second);
        }

        /** The exchange rates behind the amounts, and those nobody has, in words, each once. */
        public List<String> rates(CurrencyRates rates) {
            return rows.stream().flatMap(row -> row.value().stream())
                    .map(value -> value.rate().map(ExchangeRate::describe).orElseGet(() -> rates.missing(value.volume().currency(), currency)))
                    .filter(words -> !words.isEmpty()).distinct().toList();
        }

        /** Whether at least one venue has a price and none of them a known fee, e.g. before the tariff is confirmed. */
        public boolean feesMissing() {
            List<VenueOffer> priced = rows.stream().filter(row -> row.value().isPresent()).toList();
            return !priced.isEmpty() && priced.stream().allMatch(row -> row.value().get().fee().total().isEmpty());
        }
    }

    private final CostPlanning costs;
    private final CurrencyRates rates;

    public VenueOffers(CostPlanning costs, CurrencyRates rates) {
        this.costs = Objects.requireNonNull(costs, "costs");
        this.rates = Objects.requireNonNull(rates, "rates");
    }

    /** Who has issued a product, from its terms where the broker does not say; empty when nobody does. */
    public static String issuer(ProductLink link) {
        String issuer = link.instrument().issuer();
        return issuer.isBlank() ? link.terms().map(DerivativeTerms::issuer).orElse("") : issuer;
    }

    /** The product group of a security as fee tariffs name it, from the provider's category; empty when that does not tell. */
    public static String productGroup(Instrument instrument) {
        String known = ProductType.tariffGroupOf(instrument.type());
        if (!known.isEmpty()) return known;
        String type = instrument.type().toLowerCase(Locale.ROOT);
        if (type.contains("etf") || type.contains("fonds") || type.contains("fund")) return "ETF";
        return type.contains("mini-future") || type.contains("strukturiert") ? "CERTIFICATE" : "";
    }

    /**
     * Whether trading there means trading with the issuer or a partner of the broker instead of at an exchange. The
     * broker lists such a partner as a venue of its own, so its name decides: it says so, it is the issuer's, or a bank's.
     */
    public static boolean direct(Listing listing, String issuer) {
        if (DIRECT_IDS.contains(listing.exchangeId().strip().toUpperCase(Locale.ROOT))) return true;
        String venue = listing.venue().toLowerCase(Locale.ROOT);
        if (DIRECT_WORDS.stream().anyMatch(venue::contains)) return true;
        if (BANKS.stream().anyMatch(venue::contains)) return true;
        Set<String> words = words(venue);
        if (words.contains("lt") || words.contains("otc")) return true;
        if (issuer != null && !issuer.isBlank() && venue.contains(issuer.strip().toLowerCase(Locale.ROOT))) return true;
        return words(issuer == null ? "" : issuer).stream().filter(word -> word.length() >= 3 && !COMMON_WORDS.contains(word)).anyMatch(words::contains);
    }

    private static Set<String> words(String text) {
        return Arrays.stream(text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{Nd}]+")).filter(word -> !word.isEmpty()).collect(Collectors.toSet());
    }

    /**
     * The same for a sum of money or a number of pieces.
     *
     * @param before the number of pieces found last, or null; see {@link OrderAmount#at}
     */
    public Answer compare(ExchangeBoard board, ProductLink link, OrderDraft.Side side, OrderAmount amount, BigDecimal before) {
        return compare(board, Order.of(link, side, amount.at(piece(board, side).map(Money::amount).orElse(null), before)));
    }

    public Answer compare(ExchangeBoard board, Order order) {
        Instant now = board.asOf();
        // One reading of the tariff for all venues, so they are never compared by two versions of it.
        CostPlanning fees = TariffCostPlanning.on(costs.tariff());
        String currency = currency(board, order.buy());
        List<VenueOffer> rows = new ArrayList<>();
        for (VenueQuote quote : board.rows()) rows.add(row(board.instrument(), quote, order, fees, currency, now));
        Comparator<Money> amounts = order.buy() ? Comparator.naturalOrder() : Comparator.reverseOrder();
        rows.sort(Comparator.comparing(VenueOffer::standing).thenComparing(row -> amount(row).isEmpty())
                .thenComparing(row -> !feeKnown(row)).thenComparing((left, right) -> amount(left).isEmpty() || amount(right).isEmpty() ? 0
                        : amounts.compare(amount(left).get(), amount(right).get())));
        List<VenueOffer> ranked = new ArrayList<>();
        VenueOffer best = null;
        for (VenueOffer row : rows) {
            if (amount(row).isEmpty()) {
                ranked.add(row);
                continue;
            }
            if (best == null) best = row;
            boolean alike = row.standing() == best.standing() && feeKnown(row) == feeKnown(best);
            Money difference = alike ? order.buy() ? amount(row).get().minus(amount(best).get()) : amount(best).get().minus(amount(row).get()) : null;
            ranked.add(row.ranked((int) ranked.stream().filter(done -> done.rank() > 0).count() + 1, Optional.ofNullable(difference)));
        }
        return new Answer(board.instrument(), order, currency, ranked, now);
    }

    /**
     * What one piece costs at the cheapest venue, or brings at the best one, in the currency the venues are compared in: for
     * turning a sum of money into a number of pieces. Venues without a current price only count when there is no other.
     */
    public Optional<Money> piece(ExchangeBoard board, OrderDraft.Side side) {
        boolean buy = side == OrderDraft.Side.BUY;
        String currency = currency(board, buy);
        Comparator<Money> better = buy ? Comparator.reverseOrder() : Comparator.naturalOrder();
        for (boolean current : new boolean[] {true, false}) {
            Optional<Money> best = board.rows().stream().filter(row -> row.freshness().usable() || !current)
                    .flatMap(row -> side(row, buy).flatMap(price -> rates.convert(new Money(price.price(), quoted(row)), currency)).stream()).max(better);
            if (best.isPresent()) return best;
        }
        return Optional.empty();
    }

    private static Optional<Money> amount(VenueOffer row) {
        return row.value().flatMap(OrderValue::amount);
    }

    private static boolean feeKnown(VenueOffer row) {
        return row.value().flatMap(OrderValue::total).isPresent();
    }

    /** The account's currency; where nothing can be converted into it and all venues quote in one other currency, that one. */
    private String currency(ExchangeBoard board, boolean buy) {
        Set<String> quoted = board.rows().stream().filter(row -> side(row, buy).isPresent()).map(VenueOffers::quoted).collect(Collectors.toSet());
        if (quoted.size() != 1) return ACCOUNT;
        String only = quoted.iterator().next();
        return rates.rate(only, ACCOUNT).isPresent() ? ACCOUNT : only;
    }

    private static String quoted(VenueQuote row) {
        return row.currency() == null || row.currency().isBlank() ? ACCOUNT : row.currency();
    }

    private static Optional<Quote> side(VenueQuote row, boolean buy) {
        return buy ? row.ask() : row.bid();
    }

    private VenueOffer row(Instrument instrument, VenueQuote quote, Order order, CostPlanning fees, String currency, Instant now) {
        VenueSession session = session(instrument, quote, now);
        Optional<Quote> price = side(quote, order.buy());
        Optional<OrderValue> value = price.map(found -> VenueComparison.value(fees, rates, currency, quote.listing(), order.side(), order.quantity(),
                found.price(), order.issuer(), order.productGroup(), now));
        return new VenueOffer(quote, direct(quote.listing(), order.issuer()), session, price, value,
                standing(quote, session, price, order), 0, Optional.empty());
    }

    /** Whether the venue trades: by its published hours, unless its prices say that it goes on longer. */
    static VenueSession session(Instrument instrument, VenueQuote quote, Instant now) {
        VenueSession session = VenueSession.at(instrument, quote.listing(), now);
        return session.closed() && quotesLonger(instrument, quote) ? VenueSession.UNKNOWN : session;
    }

    /**
     * Whether a venue has just made a price well outside its published hours: then it trades longer than they say. In
     * America there are prices before and after the session too, but the brokers here do not trade at them, and Xetra's
     * trading ends when it says.
     */
    private static boolean quotesLonger(Instrument instrument, VenueQuote quote) {
        if (!quote.freshness().usable() || HomeExchange.american(quote.listing()) || VenueSession.xetra(quote.listing())) return false;
        return quote.quoteTime().filter(time -> VenueSession.at(instrument, quote.listing(), time.minus(LONGER_HOURS)).closed()).isPresent();
    }

    private static Standing standing(VenueQuote quote, VenueSession session, Optional<Quote> price, Order order) {
        if (price.isEmpty()) return Standing.NONE;
        if (session.closed() || !quote.freshness().usable()) return Standing.BEFORE;
        if (quote.freshness() == Freshness.DELAYED) return Standing.DELAYED;
        BigDecimal size = price.get().size();
        return size != null && size.signum() > 0 && size.compareTo(order.quantity()) < 0 ? Standing.PARTLY : Standing.NOW;
    }
}
