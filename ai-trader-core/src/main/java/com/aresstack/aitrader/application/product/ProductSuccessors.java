package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.cost.DirectTrading;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.desk.TypicalCosts;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.product.Holding;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductSituation.Level;
import com.aresstack.aitrader.domain.product.ProductSituation.Prices;
import com.aresstack.aitrader.domain.product.ProductSwitch;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.ProductCurve;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * What can take the place of a product whose time runs out or whose barrier is near: the same kind on the same
 * underlying, with a later last day or a barrier further away. For a product somebody holds also what the change
 * costs and how it compares with keeping the old one. Take it from {@code ResearchServices}.
 */
public final class ProductSuccessors {
    /** Nobody compares more than a handful. */
    private static final int MOST = 3;
    /** A successor lives at least this many days longer. */
    private static final int LATER = 30;
    /** Fractions of the underlying's price: a barrier that would not be called near again at once, and one nobody has to exceed. */
    private static final double FAR_ENOUGH = ProductReminders.USUAL.barrier() * 1.5 / 100;
    private static final double FAR_AWAY = 0.5;
    /** Two products this close to each other are one suggestion, not two. */
    private static final double SAME_LEVEL = 0.03;
    private static final int SAME_END = 30;
    /** Kinds that trade in percent of an amount, not at a price for a piece. */
    private static final Set<ProductFamily> IN_PERCENT = Set.of(ProductFamily.REVERSE_CONVERTIBLE, ProductFamily.EXPRESS, ProductFamily.CAPITAL_PROTECTION);
    /** Fees are known in this currency only. */
    private static final String EURO = TypicalCosts.ASSUMED.currency();

    /**
     * @param situation the successor in the size the money buys; one piece bought now when there is no change to tell of
     * @param change    what the change costs and brings; empty when nothing is held
     * @param gap       why there is none although something is held, a sentence for the user; empty otherwise
     */
    public record Successor(FittingProduct product, ProductSituation situation, Optional<ProductSwitch> change, String gap) {
    }

    /**
     * @param finished   whether the search is over; until then better ones may come
     * @param successors the best first
     * @param message    why there is nothing, or what is going on, a sentence for the user; may be empty
     */
    public record Answer(boolean finished, List<Successor> successors, String message) {
        public Answer {
            successors = List.copyOf(successors);
        }
    }

    private final Supplier<Optional<FittingProducts>> search;
    private final ProductSituations situations;
    private final DerivativeAnalysis derivatives;
    private final CostPlanning costs;
    private final TradingEnvironment environment;

    /** @param search asked every time, for the search may come later than this */
    public ProductSuccessors(Supplier<Optional<FittingProducts>> search, ProductSituations situations, DerivativeAnalysis derivatives, CostPlanning costs,
                             TradingEnvironment environment) {
        this.search = Objects.requireNonNull(search, "search");
        this.situations = Objects.requireNonNull(situations, "situations");
        this.derivatives = Objects.requireNonNull(derivatives, "derivatives");
        this.costs = Objects.requireNonNull(costs, "costs");
        this.environment = Objects.requireNonNull(environment, "environment");
    }

    /** Whether there can be a successor at all; a share needs none. */
    public static boolean possible(ProductSituation situation) {
        return refusal(situation).isEmpty();
    }

    /** Whether it is time to think of one: the end is near, time costs much, or the barrier is close. */
    public static boolean due(ProductSituation situation) {
        ProductReminders usual = ProductReminders.USUAL;
        if (!possible(situation) || situation.knockedOut()) return false;
        if (situation.daysLeft().orElse(Long.MAX_VALUE) <= usual.expiryDays()) return true;
        if (!situation.link().endless() && situation.lossPerDayShare().filter(share -> share.doubleValue() * 100 >= usual.decay()).isPresent()) return true;
        return situation.link().type().hasBarrier() && distance(situation).filter(move -> move * 100 <= usual.barrier()).isPresent();
    }

    /**
     * Looks for successors and tells of them as they are found. Returns at once.
     *
     * @param listener called on a background thread, the last time with a finished answer
     */
    public Subscription find(ProductSituation old, Consumer<Answer> listener) {
        String refusal = refusal(old);
        if (!refusal.isEmpty()) {
            environment.worker().execute(() -> listener.accept(new Answer(true, List.of(), refusal)));
            return () -> { };
        }
        ProductFamily family = ProductFamily.of(old.link().type()).orElseThrow();
        Sale sale = new Sale(old);
        long begun = System.nanoTime();
        return search.get().orElseGet(FittingProducts::none).search(request(old).orElseThrow(), result -> {
            Answer answer = answer(sale, result.of(family), result);
            if (answer.finished()) ProductLog.succeeded(old.link(), answer, Duration.ofNanos(System.nanoTime() - begun));
            listener.accept(answer);
        });
    }

    /** What successors are looked for with, e.g. to open the window of the search with it; empty when there can be none. */
    public static Optional<FittingProducts.Request> request(ProductSituation old) {
        if (!possible(old)) return Optional.empty();
        ProductLink link = old.link();
        return Optional.of(FittingProducts.Request.usual(link.subject(), link.type().gainsWhenUnderlyingRises() ? View.RISES : View.FALLS)
                .of(ProductFamily.of(link.type()).orElseThrow()).within(limits(old)));
    }

    /** The same for a caller who may wait; what was found by then counts. Blocks. */
    public Answer await(ProductSituation old, Duration patience) {
        CompletableFuture<Answer> finished = new CompletableFuture<>();
        AtomicReference<Answer> latest = new AtomicReference<>(new Answer(false, List.of(), "Die Suche nach einem Nachfolger dauert gerade zu lange."));
        try (Subscription ignored = find(old, answer -> {
            if (!answer.successors().isEmpty() || answer.finished()) latest.set(answer);
            if (answer.finished()) finished.complete(answer);
        })) {
            return finished.get(patience.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException | ExecutionException late) {
            return latest.get();
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return latest.get();
        }
    }

    /** Why there can be no successor; empty when there can. */
    private static String refusal(ProductSituation old) {
        ProductLink link = old.link();
        if (!link.product()) return "Eine Aktie braucht keinen Nachfolger.";
        if (!link.known()) return "Der Basiswert ist nicht bekannt.";
        Optional<ProductFamily> family = ProductFamily.of(link.type());
        if (family.isEmpty()) return "Die Art des Papiers ist nicht bekannt.";
        if (IN_PERCENT.contains(family.get())) return family.get().plural() + " werden in Prozent gehandelt, dafür lässt sich kein Wechsel berechnen.";
        return link.endless() && !link.type().hasBarrier() ? "Das Papier läuft ohne Ende und braucht keinen Nachfolger." : "";
    }

    private static FittingProducts.Limits limits(ProductSituation old) {
        LocalDate after = old.lastDay().map(last -> (last.isBefore(old.today()) ? old.today() : last).plusDays(LATER)).orElse(null);
        Double barrier = !old.link().type().hasBarrier() ? null
                : old.knockedOut() ? FAR_ENOUGH : Math.min(FAR_AWAY, Math.max(FAR_ENOUGH, distance(old).orElse(FAR_ENOUGH)));
        return new FittingProducts.Limits(after, null, barrier);
    }

    private static Optional<Double> distance(ProductSituation situation) {
        return situation.barrier().map(Level::move).map(move -> Math.abs(move.doubleValue()));
    }

    // ── What was found ──────────────────────────────────────────

    private Answer answer(Sale sale, List<FittingProduct> found, FittingProducts.Result result) {
        List<Successor> successors = result.inputs() == null ? List.of() : chosen(found, InstrumentRef.of(sale.old.link().instrument())).stream()
                .map(product -> successor(sale, product, result)).flatMap(Optional::stream).toList();
        String message = !successors.isEmpty() ? "" : result.finished() ? nothing(result) : "Sucht einen Nachfolger …";
        return new Answer(result.finished(), successors, message);
    }

    private static String nothing(FittingProducts.Result result) {
        return Optional.of(result.message()).filter(text -> !text.isBlank()).or(() -> result.gaps().stream().map(FittingProducts.Gap::reason).findFirst())
                .orElse("Es gibt gerade keinen passenden Nachfolger.");
    }

    /** The best ones that differ from each other; similar ones only fill up. */
    private static List<FittingProduct> chosen(List<FittingProduct> found, InstrumentRef old) {
        List<FittingProduct> fitting = found.stream().filter(one -> one.answer().suitable() && !one.product().sameInstrument(old)).toList();
        List<FittingProduct> chosen = new ArrayList<>();
        for (FittingProduct one : fitting) {
            if (chosen.size() < MOST && chosen.stream().noneMatch(other -> alike(one.answer().terms(), other.answer().terms()))) chosen.add(one);
        }
        fitting.stream().filter(one -> !chosen.contains(one)).limit(MOST - chosen.size()).toList().forEach(chosen::add);
        return fitting.stream().filter(chosen::contains).toList();
    }

    private static boolean alike(DerivativeTerms one, DerivativeTerms other) {
        BigDecimal level = level(one);
        BigDecimal otherLevel = level(other);
        boolean sameLevel = level == null || otherLevel == null || otherLevel.signum() == 0 || Math.abs(level.doubleValue() / otherLevel.doubleValue() - 1) < SAME_LEVEL;
        LocalDate end = one.valuationDate();
        LocalDate otherEnd = other.valuationDate();
        return sameLevel && (end == null || otherEnd == null ? end == otherEnd : Math.abs(ChronoUnit.DAYS.between(end, otherEnd)) < SAME_END);
    }

    /** The price of the underlying that tells products of one kind apart. */
    private static BigDecimal level(DerivativeTerms terms) {
        return terms.type().hasBarrier() ? terms.barrier() : terms.strike() == null ? terms.cap() : terms.strike();
    }

    private Optional<Successor> successor(Sale sale, FittingProduct product, FittingProducts.Result result) {
        ProductAnswer answer = product.answer();
        MarketInputs market = result.inputs();
        // A list states the price of the underlying its quotes belong to.
        MarketInputs inputs = new MarketInputs(market.underlyingPrice().map(price -> answer.underlyingPrice()), market.volatility(), market.interestRate(), market.fxRate(), market.at());
        ProductCurve curve = derivatives.curve(answer.terms(), answer.bid(), answer.ask(), inputs, new ArrayList<>()).orElse(null);
        if (curve == null) return Optional.empty();
        ProductLink link = ProductLink.searching(ProductLinks.instrument(product.product())).withTerms(answer.terms(), Optional.empty(), result.at())
                .to(sale.old.link().subject(), sale.old.link().listing());
        Prices prices = new Prices(answer.bid(), answer.ask(), answer.underlyingPrice(), result.at());
        ProductSituation one = new ProductSituation(link, null, prices, curve, "", sale.old.today());
        if (sale.old.holding().isEmpty()) return Optional.of(new Successor(product, one, Optional.empty(), ""));
        String gap = sale.gap(one);
        Optional<ProductSwitch> change = gap.isEmpty() ? sale.into(one, curve) : Optional.empty();
        return Optional.of(new Successor(product, change.map(ProductSwitch::next).orElse(one), change,
                gap.isEmpty() && change.isEmpty() ? "Der Verkauf bringt nach Gebühren nicht genug für ein Stück." : gap));
    }

    // ── What the change costs ───────────────────────────────────

    /** The sale of the old product, which pays for every successor. */
    private final class Sale {
        private final ProductSituation old;
        private Listing listing;
        private TypicalCosts.Fee fee;

        Sale(ProductSituation old) {
            this.old = old;
        }

        /** Why there is no money or nothing to compare; empty when there is. */
        String gap(ProductSituation next) {
            String product = ProductText.productAsObject(old.link());
            if (old.knockedOut() || old.link().ended(old.today())) return "Für " + product + " gibt es nichts mehr.";
            if (old.prices().bid() == null || old.prices().bid().signum() <= 0) return "Gerade kauft niemand " + product + ".";
            if (!old.currency().equals(EURO) || !next.currency().equals(EURO)) return "Die Kosten sind nur für Papiere bekannt, die in Euro gehandelt werden.";
            return old.underlyingCurrency().equals(next.underlyingCurrency()) ? "" : "Beide Papiere rechnen in verschiedenen Währungen.";
        }

        /** What the money from the sale buys, the fees of both orders paid; empty when that is not one piece. Blocks. */
        synchronized Optional<ProductSwitch> into(ProductSituation next, ProductCurve curve) {
            Money proceeds = old.value().orElseThrow();
            BigDecimal ask = next.prices().ask();
            if (fee == null) {
                listing = situations.venue(old.link()).orElse(null);
                fee = fee(old, OrderDraft.Side.SELL, old.holding().orElseThrow().quantity(), proceeds);
            }
            BigDecimal left = proceeds.amount().subtract(fee.amount().amount());
            BigDecimal pieces = whole(left, ask);
            if (pieces.signum() <= 0) return Optional.empty();
            // The fee depends on the volume, and it is paid from the same money.
            pieces = whole(left.subtract(purchase(next, pieces, ask).amount().amount()), ask);
            if (pieces.signum() <= 0) return Optional.empty();
            TypicalCosts.Fee purchase = purchase(next, pieces, ask);
            ProductSituation bought = new ProductSituation(next.link(), new Holding(pieces, Optional.of(ask)), next.prices(), curve, "", next.today());
            return Optional.of(new ProductSwitch(old, bought, new ProductSwitch.Fees(fee.amount(), purchase.amount(), fee.assumed() || purchase.assumed())));
        }

        private TypicalCosts.Fee purchase(ProductSituation next, BigDecimal pieces, BigDecimal ask) {
            return fee(next, OrderDraft.Side.BUY, pieces, new Money(ask.multiply(pieces).setScale(2, RoundingMode.HALF_UP), next.currency()));
        }

        private TypicalCosts.Fee fee(ProductSituation product, OrderDraft.Side side, BigDecimal pieces, Money volume) {
            DerivativeTerms terms = product.link().terms().orElseThrow();
            return TypicalCosts.fee(costs, DirectTrading.names(listing, terms.issuer()), terms.issuer(), terms.type().tariffGroup(), side, pieces, volume, environment.clock().instant());
        }
    }

    private static BigDecimal whole(BigDecimal money, BigDecimal price) {
        return price.signum() <= 0 ? BigDecimal.ZERO : money.divide(price, 0, RoundingMode.DOWN);
    }
}
