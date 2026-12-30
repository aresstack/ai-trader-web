package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.currency.CurrencyNotes;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.research.etf.EtfCostComparison;
import com.aresstack.aitrader.domain.research.etf.EtfCostComparison.PriceTarget;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.research.etf.EtfSpecial;
import com.aresstack.aitrader.domain.research.etf.PromotionCheck;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeStatus;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Costs of an ETF purchase up to the exit for one tradable variant. Every fee comes from the
 * shared cost planning (tariff per depot model, venue, side, volume and time), from a promotion
 * whose conditions are all met, or from a figure the user entered; where none of them says
 * anything, from the broker's own cost preview for this order. Nothing is priced here by own rules. The needed bids are searched tick by tick upwards from the lowest price that could
 * suffice, with the sale fee determined anew at every candidate, so a fee that changes at a
 * volume threshold or a tick size that changes at a price are both respected.
 *
 * <p>At a venue that trades in another currency the prices stay in that currency; volume, fees and
 * results are converted into the settlement currency at the present rate, for the sale as well.
 */
public final class EtfTradeCosts {
    /** Product group of the tariff rules for exchange-traded funds. */
    public static final String PRODUCT_GROUP = "ETF";
    public static final String PREVIEW_DEVIATION = "ETF_PREVIEW_DEVIATION";
    /** The rule of a fee that was taken from the broker's cost preview. */
    public static final String BROKER_PREVIEW = "BROKER_PREVIEW";
    public static final String PROMOTION_PURCHASE_ONLY = "ETF_PROMOTION_PURCHASE_ONLY";
    public static final String PROMOTION_THRESHOLD = "ETF_PROMOTION_THRESHOLD";
    public static final String BUDGET_TOO_SMALL = "ETF_BUDGET_TOO_SMALL";
    public static final String TARGET_NOT_FOUND = "ETF_TARGET_NOT_FOUND";
    public static final String THIRD_PARTY_OPEN = "ETF_THIRD_PARTY_OPEN";
    private static final int MAX_STEPS = 200_000;

    /**
     * @param bid                 current bid; {@code null} when the venue quotes none
     * @param budget              total budget including purchase costs, in the settlement currency
     * @param profitTargets       wanted results after trading costs, e.g. 10 and 50
     * @param grid                the venue's price grid; unknown leaves the needed bids unverified
     * @param depotModel          the user's depot model as the tariff names it; empty when not stated
     * @param at                  moment the fees are asked for
     * @param manualPurchaseFee   purchase costs the user entered; {@code null} to use tariff and promotion
     * @param manualSaleFee       sale costs the user entered; {@code null} to use the tariff
     * @param preview             the broker's own cost preview for this order; {@code null} when none exists
     */
    public record Request(EtfProduct product, Listing listing, BigDecimal ask, BigDecimal bid, Money budget,
                          List<BigDecimal> profitTargets, PriceGrid grid, String broker, String depotModel, Instant at,
                          Money manualPurchaseFee, Money manualSaleFee, EtfOrderCostPreview.Answer preview) {
        public Request {
            java.util.Objects.requireNonNull(product, "product");
            java.util.Objects.requireNonNull(listing, "listing");
            java.util.Objects.requireNonNull(budget, "budget");
            java.util.Objects.requireNonNull(at, "at");
            if (ask == null || ask.signum() <= 0) throw new IllegalArgumentException("An ask price is required.");
            profitTargets = profitTargets == null ? List.of() : List.copyOf(profitTargets);
            grid = grid == null ? PriceGrid.unknown() : grid;
            broker = broker == null ? "" : broker;
            depotModel = depotModel == null ? "" : depotModel;
        }
    }

    private final CostPlanning costs;
    private final Supplier<List<EtfSpecial>> specials;
    private final CurrencyRates rates;

    /** Without exchange rates: only venues that trade in the settlement currency can be compared. */
    public EtfTradeCosts(CostPlanning costs, Supplier<List<EtfSpecial>> specials) {
        this(costs, specials, CurrencyRates.none());
    }

    public EtfTradeCosts(CostPlanning costs, Supplier<List<EtfSpecial>> specials, CurrencyRates rates) {
        this.costs = costs;
        this.specials = specials == null ? List::of : specials;
        this.rates = rates == null ? CurrencyRates.none() : rates;
    }

    public EtfCostComparison compare(Request request) {
        String currency = request.budget().currency();
        List<Finding> findings = new ArrayList<>();
        Optional<ExchangeRate> found = rates.rate(unit(request), currency);
        if (found.isEmpty()) {
            findings.add(CurrencyNotes.missing("Gehandelt wird in " + unit(request) + ", abgerechnet in " + currency + ". "
                    + rates.missing(unit(request), currency)));
            FeeQuote open = FeeQuote.unknown("", "Ohne Wechselkurs nicht berechenbar.");
            PromotionCheck none = PromotionCheck.none("nicht geprüft");
            return new EtfCostComparison(request.listing(), request.ask(), Optional.ofNullable(request.bid()), request.budget(), BigDecimal.ZERO,
                    Money.zero(currency), open, none, Optional.empty(), Optional.empty(), open, none, Optional.empty(),
                    new PriceTarget(Money.zero(currency), Optional.empty(), open, Optional.empty(), Optional.empty()),
                    request.profitTargets().stream().map(target -> new PriceTarget(new Money(target, currency), Optional.empty(), open,
                            Optional.empty(), Optional.empty())).toList(), false, findings);
        }
        ExchangeRate rate = found.get();
        if (!rate.same()) {
            findings.add(Finding.info(CurrencyNotes.CONVERTED, CurrencyNotes.converted(rate).message()
                    + " Ein Aufschlag der Bank auf den Wechselkurs ist nicht enthalten."));
        }

        // Purchase: the largest whole quantity whose volume plus purchase costs stays within the budget.
        // A fee may fall at a volume threshold, so the search runs downwards from what the ask alone allows.
        BigDecimal quantity = request.budget().amount().divide(rate.convert(request.ask()), 0, RoundingMode.FLOOR);
        Priced purchase = null;
        int steps = 0;
        while (quantity.signum() > 0 && steps++ < MAX_STEPS) {
            Priced candidate = fee(request, rate, OrderDraft.Side.BUY, quantity, request.ask());
            Optional<Money> total = candidate.quote().total();
            if (total.isEmpty() || volume(rate, request.ask(), quantity).plus(total.get()).compareTo(request.budget()) <= 0) {
                purchase = candidate;
                break;
            }
            quantity = quantity.subtract(BigDecimal.ONE);
        }
        if (purchase == null) {
            quantity = BigDecimal.ZERO;
            findings.add(Finding.warning(BUDGET_TOO_SMALL, "Das Budget reicht nach Kaufkosten für kein ganzes Stück."));
            FeeQuote open = FeeQuote.unknown("", "Keine Stückzahl.");
            PromotionCheck none = PromotionCheck.none("nicht geprüft");
            return new EtfCostComparison(request.listing(), request.ask(), Optional.ofNullable(request.bid()), request.budget(), quantity,
                    Money.zero(currency), open, none, Optional.empty(), Optional.empty(), open, none, Optional.empty(),
                    new PriceTarget(Money.zero(currency), Optional.empty(), open, Optional.empty(), Optional.empty()), List.of(), false, findings);
        }
        Money volume = volume(rate, request.ask(), quantity);
        FeeQuote purchaseFee = purchase.quote();
        Optional<Money> purchaseCosts = purchaseFee.total();
        Optional<Money> outlay = purchaseCosts.map(volume::plus);
        Optional<Money> remaining = outlay.map(request.budget()::minus);
        note(findings, purchaseFee, "Kauf");
        thresholdHint(request, purchase.promotion(), quantity, findings);
        preview(request, OrderDraft.Side.BUY).filter(named -> purchaseCosts.isPresent() && named.amount().compareTo(purchaseCosts.get().amount()) != 0)
                .ifPresent(named -> findings.add(Finding.warning(PREVIEW_DEVIATION, "Die Orderkostenvorschau nennt " + cents(named)
                        + " Kaufkosten, die Rechnung " + cents(purchaseCosts.get()) + ".")));

        // Sale now, at the bid.
        FeeQuote saleFeeNow;
        PromotionCheck salePromotion;
        Optional<Money> immediate = Optional.empty();
        if (request.bid() == null || request.bid().signum() <= 0) {
            saleFeeNow = FeeQuote.unknown("", "Kein Geldkurs.");
            salePromotion = PromotionCheck.none("nicht geprüft");
            findings.add(Finding.warning(Finding.Codes.DATA_MISSING, "Kein Geldkurs; der sofortige Verkauf ist nicht berechenbar."));
        } else {
            Priced sale = fee(request, rate, OrderDraft.Side.SELL, quantity, request.bid());
            saleFeeNow = sale.quote();
            salePromotion = sale.promotion();
            note(findings, saleFeeNow, "Verkauf");
            if (purchaseCosts.isPresent() && saleFeeNow.total().isPresent()) {
                immediate = Optional.of(volume(rate, request.bid().subtract(request.ask()), quantity)
                        .minus(purchaseCosts.get()).minus(saleFeeNow.total().get()));
            }
            if (purchase.promotion().applies() && !sale.promotion().applies() && request.manualSaleFee() == null) {
                findings.add(Finding.info(PROMOTION_PURCHASE_ONLY, "Die Aktion gilt für den Kauf; der Verkauf ist nach dem regulären Tarif gerechnet."));
            }
        }

        // Needed bids.
        PriceGrid grid = request.grid();
        boolean verified = grid.known();
        if (!verified) {
            BigDecimal tick = assumedTick(request);
            grid = PriceGrid.uniform(tick.toPlainString());
            findings.add(Finding.warning(Finding.Codes.PRICE_GRID_UNKNOWN, "Preisraster des Handelsplatzes unbekannt; nötige Kurse mit Schrittweite "
                    + tick.toPlainString() + " gerechnet und nicht gegen das Raster geprüft."));
        }
        PriceTarget breakEven = target(request, rate, quantity, volume, purchaseCosts, BigDecimal.ZERO, grid, findings);
        List<PriceTarget> targets = new ArrayList<>();
        for (BigDecimal profit : request.profitTargets()) targets.add(target(request, rate, quantity, volume, purchaseCosts, profit, grid, findings));

        return new EtfCostComparison(request.listing(), request.ask(), Optional.ofNullable(request.bid()), request.budget(), quantity, volume,
                purchaseFee, purchase.promotion(), outlay, remaining, saleFeeNow, salePromotion, immediate, breakEven, targets, verified,
                distinct(findings));
    }

    private record Priced(FeeQuote quote, PromotionCheck promotion) {
    }

    /** Currency or price unit the listing is quoted in; the settlement currency when it states none. */
    private static String unit(Request request) {
        return request.listing().currency().isBlank() ? request.budget().currency() : request.listing().currency();
    }

    /** What a quantity is worth at a price of the listing, in the settlement currency. */
    private static Money volume(ExchangeRate rate, BigDecimal price, BigDecimal quantity) {
        return new Money(rate.convert(price.multiply(quantity)), rate.to());
    }

    /** Fee of one side: the user's figure, a promotion whose conditions are all met, otherwise the tariff. */
    private Priced fee(Request request, ExchangeRate rate, OrderDraft.Side side, BigDecimal quantity, BigDecimal price) {
        String currency = request.budget().currency();
        Money volume = volume(rate, price, quantity);
        PromotionCheck promotion = EtfPromotions.check(specials.get(), request.product().isin(), request.listing(), side,
                EtfSpecial.Execution.SINGLE_ORDER, volume, request.depotModel(), request.at(), costs.tariff().zone(), rates);
        Money manual = side == OrderDraft.Side.BUY ? request.manualPurchaseFee() : request.manualSaleFee();
        if (manual != null) {
            return new Priced(new FeeQuote(FeeStatus.ESTIMATED, Optional.of(manual), Optional.of(Money.zero(manual.currency())), "", "MANUAL",
                    List.of(Finding.info(Finding.Codes.FEE_ESTIMATED, (side == OrderDraft.Side.BUY ? "Kaufkosten" : "Verkaufskosten") + " manuell erfasst."))), promotion);
        }
        if (promotion.applies()) {
            EtfSpecial special = promotion.special().orElseThrow();
            Optional<ExchangeRate> terms = rates.rate(currency, special.currency());
            if (terms.isEmpty()) return new Priced(FeeQuote.unknown("", rates.missing(special.currency(), currency)), promotion);
            ExchangeRate back = terms.get().inverse();
            Money fee = new Money(back.convert(special.fee().feeFor(terms.get().convert(volume.amount()))).setScale(2, RoundingMode.HALF_UP), currency);
            Optional<Money> thirdParty = special.thirdPartyCosts() == null ? Optional.empty()
                    : Optional.of(new Money(back.convert(special.thirdPartyCosts()), currency));
            return new Priced(new FeeQuote(FeeStatus.ESTIMATED, Optional.of(fee), thirdParty, "", "ETF_SPECIAL:" + special.id(),
                    List.of(Finding.info(Finding.Codes.FEE_ESTIMATED, special.label() + " angewendet."))), promotion);
        }
        FeeQuote quote = costs.fee(new FeeRequest(request.broker(), request.depotModel(), venueNames(request.listing()), request.product().provider(),
                PRODUCT_GROUP, side, OrderDraft.Type.LIMIT, quantity, volume, request.at(), 1));
        if (quote.status() != FeeStatus.UNKNOWN) return new Priced(quote, promotion);
        return new Priced(preview(request, side).map(named -> previewed(request, side, named)).orElse(quote), promotion);
    }

    /** What the broker's preview names for one side in the settlement currency; a sale it says nothing about costs what the purchase does. */
    private static Optional<Money> preview(Request request, OrderDraft.Side side) {
        if (request.preview() == null) return Optional.empty();
        Optional<Money> purchase = request.preview().purchaseCosts();
        return (side == OrderDraft.Side.BUY ? purchase : request.preview().saleCosts().or(() -> purchase))
                .filter(named -> named.currency().equals(request.budget().currency()));
    }

    /** The preview names all costs of the order, so nothing is left open beside them. */
    private static FeeQuote previewed(Request request, OrderDraft.Side side, Money named) {
        boolean assumed = side == OrderDraft.Side.SELL && request.preview().saleCosts().isEmpty();
        return new FeeQuote(FeeStatus.ESTIMATED, Optional.of(named), Optional.of(Money.zero(named.currency())), "", BROKER_PREVIEW,
                List.of(Finding.info(Finding.Codes.FEE_ESTIMATED, assumed ? "Der Verkauf ist so teuer gerechnet wie der Kauf."
                        : (side == OrderDraft.Side.BUY ? "Kaufkosten" : "Verkaufskosten") + " laut unverbindlicher Kostenvorschau des Brokers.")));
    }

    /**
     * Smallest valid bid p with q × p − sale costs(q × p) − purchase volume − purchase costs ≥ profit.
     * Sale costs are never negative, so no price below (purchase volume + purchase costs + profit) / q
     * can suffice; from there every valid price is tried in rising order and the first that reaches
     * the target is the smallest one across all tariff ranges. The price is the listing's, everything
     * else counts in the settlement currency.
     */
    private PriceTarget target(Request request, ExchangeRate rate, BigDecimal quantity, Money volume, Optional<Money> purchaseCosts, BigDecimal profit,
                               PriceGrid grid, List<Finding> findings) {
        String currency = request.budget().currency();
        Money wanted = new Money(profit, currency);
        if (purchaseCosts.isEmpty()) {
            return new PriceTarget(wanted, Optional.empty(), FeeQuote.unknown("", "Kaufkosten offen."), Optional.empty(), Optional.empty());
        }
        BigDecimal basis = volume.amount().add(purchaseCosts.get().amount());
        // Rounded down: a price that is a hair too low is turned away below, one that is a hair too high would skip a valid step.
        BigDecimal lowest = basis.add(profit).divide(quantity.multiply(rate.value()), 10, RoundingMode.FLOOR);
        Optional<BigDecimal> candidate = grid.atLeast(lowest);
        FeeQuote last = FeeQuote.unknown("", "Kein gültiger Kurs gefunden.");
        for (int step = 0; step < MAX_STEPS && candidate.isPresent(); step++) {
            BigDecimal price = candidate.get();
            FeeQuote fee = fee(request, rate, OrderDraft.Side.SELL, quantity, price).quote();
            if (fee.total().isEmpty()) return new PriceTarget(wanted, Optional.empty(), fee, Optional.empty(), Optional.empty());
            last = fee;
            BigDecimal result = volume(rate, price, quantity).amount().subtract(fee.total().get().amount()).subtract(basis);
            if (result.compareTo(profit) >= 0) {
                Optional<BigDecimal> move = request.bid() == null || request.bid().signum() <= 0 ? Optional.empty()
                        : Optional.of(price.subtract(request.bid()).multiply(BigDecimal.valueOf(100)).divide(request.bid(), 2, RoundingMode.HALF_UP));
                return new PriceTarget(wanted, Optional.of(price), fee, Optional.of(new Money(result, currency)), move);
            }
            candidate = grid.above(price);
        }
        findings.add(Finding.warning(TARGET_NOT_FOUND, "Für " + cents(wanted) + " Ergebnis wurde kein gültiger Kurs gefunden."));
        return new PriceTarget(wanted, Optional.empty(), last, Optional.empty(), Optional.empty());
    }

    /** When only the volume keeps a promotion from applying: the quantity from which it would apply. */
    private void thresholdHint(Request request, PromotionCheck promotion, BigDecimal quantity, List<Finding> findings) {
        if (promotion.special().isEmpty() || promotion.applies() || request.manualPurchaseFee() != null) return;
        List<PromotionCheck.Condition> obstacles = promotion.obstacles();
        if (obstacles.size() != 1 || !obstacles.get(0).name().equals(PromotionCheck.VOLUME) || obstacles.get(0).outcome() != PromotionCheck.Outcome.NOT_MET) return;
        EtfSpecial special = promotion.special().get();
        Optional<ExchangeRate> rate = rates.rate(unit(request), special.currency());
        if (rate.isEmpty()) return;
        BigDecimal needed = special.operator().minimumQuantity(special.minVolume(), rate.get().convert(request.ask()));
        if (needed.compareTo(quantity) <= 0) return;
        BigDecimal volume = volume(rate.get(), request.ask(), needed).amount().setScale(2, RoundingMode.HALF_UP);
        findings.add(Finding.info(PROMOTION_THRESHOLD, special.label() + " gälte ab " + needed.toPlainString() + " Stück ("
                + volume.toPlainString() + " " + special.currency() + " Ordervolumen); das Budget reicht dafür nicht."));
    }

    private static void note(List<Finding> findings, FeeQuote quote, String side) {
        if (quote.status() == FeeStatus.UNKNOWN) {
            String reason = quote.notes().isEmpty() ? "" : " " + quote.notes().get(0).message();
            findings.add(Finding.warning(Finding.Codes.FEE_UNKNOWN, side + "kosten offen." + reason));
        } else if (!quote.complete()) {
            findings.add(Finding.info(THIRD_PARTY_OPEN, side + ": Handelsplatz- und Fremdkosten sind nicht ausgewiesen und nicht enthalten."));
        }
    }

    /** Without a known grid: the finest step the quotes themselves show, at least a cent. */
    private static BigDecimal assumedTick(Request request) {
        int scale = Math.max(2, request.ask().stripTrailingZeros().scale());
        if (request.bid() != null) scale = Math.max(scale, request.bid().stripTrailingZeros().scale());
        return BigDecimal.ONE.movePointLeft(Math.min(scale, 4));
    }

    private static List<Finding> distinct(List<Finding> findings) {
        return findings.stream().distinct().toList();
    }

    private static String cents(Money money) {
        return money.amount().setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',') + " " + money.currency();
    }

    /** Exchange code and venue name as alternatives, so a tariff rule may name either. */
    static String venueNames(Listing listing) {
        String code = listing.exchangeId() == null ? "" : listing.exchangeId().strip();
        String name = listing.venue() == null ? "" : listing.venue().strip();
        if (name.isEmpty() || name.equalsIgnoreCase(code)) return code;
        return code.isEmpty() ? name : code + "|" + name;
    }
}
