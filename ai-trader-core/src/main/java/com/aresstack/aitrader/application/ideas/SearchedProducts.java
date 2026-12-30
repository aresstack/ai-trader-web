package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Asks the product search of the application for the ideas: target, stop and holding time are those of the idea. */
public final class SearchedProducts implements IdeaProducts {
    /** Certificates that say something about an idea with a target; the others are for quiet or very long times. */
    private static final List<ProductFamily> CERTIFICATES = List.of(ProductFamily.DISCOUNT, ProductFamily.BONUS, ProductFamily.RANGE, ProductFamily.OUTPERFORMANCE);

    private final Supplier<Optional<FittingProducts>> search;
    private final Supplier<TraderProfile> profile;
    private final Duration patience;

    /**
     * @param search   empty while nobody offers a search
     * @param patience how long all ideas together may wait; what has been found by then counts
     */
    public SearchedProducts(Supplier<Optional<FittingProducts>> search, Supplier<TraderProfile> profile, Duration patience) {
        this.search = Objects.requireNonNull(search, "search");
        this.profile = Objects.requireNonNull(profile, "profile");
        this.patience = Objects.requireNonNull(patience, "patience");
    }

    private static final class Running {
        private final CompletableFuture<Void> finished = new CompletableFuture<>();
        private volatile FittingProducts.Result latest;
        private Subscription subscription;

        void heard(FittingProducts.Result result) {
            latest = result;
            if (result.finished()) finished.complete(null);
        }
    }

    @Override public List<Optional<IdeaProduct>> find(TraderProfile.Product kind, List<Wanted> wanted) {
        FittingProducts products = search.get().orElse(null);
        if (products == null || !kind.derivative()) return IdeaProducts.none().find(kind, wanted);
        List<Running> running = new ArrayList<>();
        try {
            for (Wanted one : wanted) {
                Running next = new Running();
                running.add(next);
                next.subscription = products.search(request(families(kind), one), next::heard);
            }
            long until = System.nanoTime() + patience.toNanos();
            for (Running one : running) one.finished.get(Math.max(1, until - System.nanoTime()), TimeUnit.NANOSECONDS);
        } catch (TimeoutException late) {
            // What was found so far is good enough.
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException impossible) {
            throw new IllegalStateException(impossible);
        } finally {
            for (Running one : running) if (one.subscription != null) one.subscription.close();
        }
        List<Optional<IdeaProduct>> found = new ArrayList<>();
        for (int i = 0; i < wanted.size(); i++) {
            FittingProducts.Result result = i < running.size() ? running.get(i).latest : null;
            TypicalProducts.Need need = wanted.get(i).need();
            found.add(Optional.ofNullable(result).flatMap(FittingProducts.Result::best).flatMap(best -> product(kind, best, need, result.inputs())));
        }
        return found;
    }

    @Override public Subscription follow(Wanted wanted, List<IdeaProduct> chosen, Consumer<List<IdeaProduct>> then) {
        FittingProducts products = search.get().orElse(null);
        if (products == null) return () -> { };
        List<TraderProfile.Product> kinds = new ArrayList<>(List.of(TraderProfile.Product.WARRANT, TraderProfile.Product.KNOCK_OUT, TraderProfile.Product.CERTIFICATE));
        if (!wanted.need().rising()) kinds.remove(TraderProfile.Product.CERTIFICATE);
        // What the user usually trades is looked for first.
        TraderProfile.Product preferred = profile.get().preferred();
        kinds.sort(Comparator.comparing(kind -> kind != preferred));
        List<ProductFamily> families = kinds.stream().flatMap(kind -> families(kind).stream()).toList();
        return products.search(request(families, wanted), result -> {
            List<IdeaProduct> found = new ArrayList<>();
            for (TraderProfile.Product kind : kinds) best(result, kind, chosen).flatMap(best -> product(kind, best, wanted.need(), result.inputs())).ifPresent(found::add);
            if (!found.isEmpty()) then.accept(found);
        });
    }

    /** The product the idea was made with while it still fits, else the best one now. */
    private static Optional<FittingProduct> best(FittingProducts.Result result, TraderProfile.Product kind, List<IdeaProduct> chosen) {
        List<ProductFamily> families = families(kind);
        List<FittingProduct> fitting = result.products().entrySet().stream().filter(entry -> families.contains(entry.getKey()))
                .flatMap(entry -> entry.getValue().stream()).filter(product -> product.answer().suitable()).toList();
        return fitting.stream().filter(product -> chosen.stream().anyMatch(before -> !before.typical() && before.terms().product().sameInstrument(product.product())))
                .findFirst().or(() -> result.bestOfEach().stream().filter(fitting::contains)
                        .min(kind == TraderProfile.Product.CERTIFICATE ? FittingProduct.BEST_FIRST : Comparator.comparing(product -> families.indexOf(product.family()))));
    }

    private static List<ProductFamily> families(TraderProfile.Product kind) {
        return switch (kind) {
            case WARRANT -> List.of(ProductFamily.WARRANT, ProductFamily.DISCOUNT_WARRANT);
            case KNOCK_OUT -> List.of(ProductFamily.KNOCK_OUT);
            default -> CERTIFICATES;
        };
    }

    private FittingProducts.Request request(List<ProductFamily> families, Wanted wanted) {
        TypicalProducts.Need need = wanted.need();
        Expectation.View view = need.rising() ? Expectation.View.RISES : Expectation.View.FALLS;
        TraderProfile user = profile.get();
        Expectation expectation = new Expectation(view, need.levels().target(), (int) Math.max(1, ChronoUnit.DAYS.between(need.today(), need.until())),
                user.stakePerTrade(), user.lossPerTrade(), need.levels().stop());
        return FittingProducts.Request.of(instrument(wanted.security()), expectation).in(need.currency()).of(families.toArray(ProductFamily[]::new));
    }

    /** The share as the broker's services want it, with everything an idea knows of it. */
    public static Instrument instrument(IdeaSecurity security) {
        return new Instrument(security.instrumentId().isEmpty() ? security.isin() : security.instrumentId(), security.name(), "", security.currency(),
                security.isin(), "", null, List.of(), security.symbol(), "");
    }

    private static Optional<IdeaProduct> product(TraderProfile.Product kind, FittingProduct found, TypicalProducts.Need need, MarketInputs inputs) {
        ProductAnswer answer = found.answer();
        BigDecimal ask = answer.ask();
        if (ask == null || ask.signum() <= 0 || answer.underlyingPrice() == null || answer.underlyingPrice().signum() <= 0) return Optional.empty();
        double spread = answer.bid() == null ? 0 : Math.max(0, ask.subtract(answer.bid()).doubleValue());
        Double euros = need.euros();
        if (inputs != null) euros = inputs.fxRate().known().filter(rate -> rate.signum() > 0).map(rate -> 1 / rate.doubleValue()).orElse(euros);
        double rate = inputs == null ? need.rate() : inputs.interestRate().known().map(BigDecimal::doubleValue).orElse(0.0);
        BigDecimal atStop = answer.atStop().map(ProductAnswer.Outcome::price).orElse(null);
        IdeaProduct product = new IdeaProduct(kind, answer.terms(), euros, answer.impliedVolatility().map(BigDecimal::doubleValue).orElse(0.0), rate, need.today(),
                answer.underlyingPrice().doubleValue(), ask.doubleValue(), spread, need.until(), 0, 0).aimedAt(need.levels());
        // The search knows the product better than the calculation of an idea does.
        return Optional.of(new IdeaProduct(product.kind(), product.terms(), product.euros(), product.volatility(), product.rate(), product.day(), product.share(),
                product.price(), product.spread(), product.until(), answer.atTarget().price().doubleValue(),
                atStop == null ? product.atStop() : atStop.doubleValue()));
    }
}
