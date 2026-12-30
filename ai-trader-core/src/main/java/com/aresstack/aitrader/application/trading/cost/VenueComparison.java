package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.OrderValue;
import com.aresstack.aitrader.domain.trading.cost.VenueProceeds;
import com.aresstack.aitrader.domain.trading.cost.VenueProceeds.Coverage;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * What one order comes to at one venue ({@link #value}, for purchases and sales alike), and the venues for
 * one sale compared by what actually arrives: the wanted quantity at each venue's bid
 * minus that venue's fee, and whether the shown bid size carries the quantity at all. The spread
 * is already in the bid, so nothing is deducted for it a second time. Works on any
 * {@link CostPlanning}; it reads quotes it is given and contacts nobody.
 *
 * <p>Order of the result for a sale: venues that are known to take the whole quantity, by net proceeds;
 * then venues with a bid whose size is unknown; then venues that cover only part; then venues
 * whose fee is unknown; venues without a fresh bid last. Only the first group and the second
 * are ranked against each other by net proceeds, the first always ahead: a higher bid for fewer
 * pieces than needed is no better offer.
 */
public final class VenueComparison {
    private VenueComparison() {
    }

    /**
     * One order at one venue, in the currency of the account: a purchase at the ask costs its value plus the
     * fee, a sale at the bid brings its value minus the fee. The spread lies in the price already.
     *
     * @param rates    converts a price in another currency; the bank's surcharge on it is not included
     * @param account  currency the account is kept in; the value, the fee and the total are given in it
     * @param price    ask for a purchase, bid for a sale, in the listing's currency
     */
    public static OrderValue value(CostPlanning costs, CurrencyRates rates, String account, Listing listing, OrderDraft.Side side,
                                   BigDecimal quantity, BigDecimal price, String issuer, String productGroup, Instant at) {
        Money volume = new Money(quantity.multiply(price), Exchange.unit(listing));
        FeeTariff tariff = costs.tariff();
        Optional<ExchangeRate> rate = rates.rate(volume.currency(), account);
        if (rate.isEmpty()) {
            return new OrderValue(volume, rate, Optional.empty(), FeeQuote.unknown(tariff.version(),
                    "Ohne Wechselkurs ist das Ordervolumen in " + account + " nicht bekannt."), Optional.empty());
        }
        Money value = rate.get().convert(volume);
        // A rule in the currency of the venue is meant for its orders; without one the account's currency needs no conversion back.
        boolean own = tariff.rules().stream().anyMatch(rule -> rule.currency().equalsIgnoreCase(volume.currency()));
        FeeQuote fee = inAccount(costs.fee(new FeeRequest("", "", venueNames(listing), issuer, productGroup, side, OrderDraft.Type.LIMIT,
                quantity, own ? volume : value, at, 1)), own ? rate.get() : null);
        Optional<Money> total = fee.total().map(amount -> side == OrderDraft.Side.BUY ? value.plus(amount) : value.minus(amount));
        return new OrderValue(volume, rate, Optional.of(value), fee, total);
    }

    private static FeeQuote inAccount(FeeQuote fee, ExchangeRate rate) {
        return rate == null || rate.same() ? fee : new FeeQuote(fee.status(), fee.brokerFee().map(rate::convert),
                fee.thirdParty().map(rate::convert), fee.tariffVersion(), fee.ruleId(), fee.notes());
    }

    /** The venue by id and by name, so a tariff rule may use either. */
    private static String venueNames(Listing listing) {
        return listing.venue() == null || listing.venue().equals(listing.exchangeId()) ? listing.exchangeId()
                : listing.exchangeId() + "|" + listing.venue();
    }

    /**
     * @param quotes       one current quote per venue the product trades at
     * @param quantity     pieces to sell
     * @param issuer       issuer of the product; empty when unknown
     * @param productGroup product group as the tariff names it; empty when unknown
     * @param at           moment the tariff is evaluated for
     */
    public static List<VenueProceeds> forSale(CostPlanning costs, List<QuoteSnapshot> quotes, BigDecimal quantity, String issuer,
                                              String productGroup, Instant at) {
        if (quantity == null || quantity.signum() <= 0) throw new IllegalArgumentException("Quantity must be positive.");
        List<VenueProceeds> rows = new ArrayList<>();
        for (QuoteSnapshot quote : quotes) rows.add(row(costs, quote, quantity, issuer, productGroup, at));
        rows.sort(Comparator.comparingInt((VenueProceeds row) -> group(row))
                .thenComparing(row -> row.netProceeds().map(Money::amount).orElse(row.grossProceeds().map(Money::amount).orElse(BigDecimal.ZERO)),
                        Comparator.reverseOrder())
                .thenComparing(row -> row.listing().toString()));
        List<VenueProceeds> ranked = new ArrayList<>();
        int rank = 0;
        for (VenueProceeds row : rows) {
            boolean comparable = row.netProceeds().isPresent() && (row.coverage() == Coverage.FULL || row.coverage() == Coverage.SIZE_UNKNOWN);
            ranked.add(new VenueProceeds(row.listing(), row.bid(), row.bidSize(), row.wanted(), row.coveredQuantity(), row.grossProceeds(),
                    row.fee(), row.netProceeds(), row.coverage(), comparable ? Optional.of(++rank) : Optional.empty(), row.findings()));
        }
        return ranked;
    }

    /** The best venue that is known to take the whole quantity with a known fee; empty when none is. */
    public static Optional<VenueProceeds> best(List<VenueProceeds> rows) {
        return rows.stream().filter(VenueProceeds::confirmed).findFirst();
    }

    private static int group(VenueProceeds row) {
        if (row.coverage() == Coverage.NO_BID) return 4;
        if (row.netProceeds().isEmpty()) return 3;
        return switch (row.coverage()) {
            case FULL -> 0;
            case SIZE_UNKNOWN -> 1;
            default -> 2;
        };
    }

    private static VenueProceeds row(CostPlanning costs, QuoteSnapshot quote, BigDecimal quantity, String issuer, String productGroup, Instant at) {
        Listing listing = quote.listing();
        String currency = Exchange.unit(listing);
        List<Finding> findings = new ArrayList<>();
        Optional<BigDecimal> bid = quote.bid().fresh().filter(value -> value.signum() > 0);
        if (bid.isEmpty()) {
            findings.add(Finding.warning(quote.bid().available() ? Finding.Codes.DATA_STALE : Finding.Codes.DATA_MISSING,
                    "Kein frischer Geldkurs an diesem Platz; kein Erlös berechenbar."));
            return new VenueProceeds(listing, quote.bid(), quote.bidSize(), quantity, Optional.empty(), Optional.empty(),
                    FeeQuote.unknown(costs.tariff().version(), "Ohne Geldkurs kein Ordervolumen."), Optional.empty(), Coverage.NO_BID,
                    Optional.empty(), findings);
        }
        Money gross = new Money(quantity.multiply(bid.get()), currency);
        FeeQuote fee = costs.fee(new FeeRequest("", "", venueNames(listing), issuer, productGroup, OrderDraft.Side.SELL, null, quantity, gross, at, 1));
        findings.addAll(fee.notes());
        Optional<Money> net = fee.total().map(gross::minus);

        Optional<BigDecimal> size = quote.bidSize().fresh().filter(value -> value.signum() >= 0);
        Coverage coverage;
        Optional<BigDecimal> covered = size.map(quantity::min);
        if (size.isEmpty()) {
            coverage = Coverage.SIZE_UNKNOWN;
            findings.add(Finding.warning(Finding.Codes.DATA_MISSING, "Geldvolumen unbekannt; ob die ganze Menge zum Geldkurs abgenommen wird, ist nicht belegt."));
        } else if (size.get().compareTo(quantity) >= 0) {
            coverage = Coverage.FULL;
        } else {
            coverage = Coverage.PARTIAL;
            findings.add(Finding.warning(Finding.Codes.DATA_MISSING, "Das gezeigte Geldvolumen deckt " + Text.pieces(size.get()) + " von "
                    + Text.pieces(quantity) + " Stück; für die übrigen " + Text.pieces(quantity.subtract(size.get()))
                    + " ist kein Kurs belegt. Der Erlös gilt nur, wenn die ganze Menge zum Geldkurs ausgeführt wird."));
        }
        return new VenueProceeds(listing, quote.bid(), quote.bidSize(), quantity, covered, Optional.of(gross), fee, net, coverage,
                Optional.empty(), findings);
    }
}
