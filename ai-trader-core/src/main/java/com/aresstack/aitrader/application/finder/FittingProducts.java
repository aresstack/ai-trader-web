package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Which warrant, knock-out product or certificate fits a share, a target and a day? The one answer for the
 * search window, every suggestion and the advisors; it works without a window.
 *
 * <p>{@link #search} returns at once. The listener is called on a background thread: soon with the first
 * products, again after every further kind, and last with a finished result. Closing the returned
 * subscription ends the search.
 */
public interface FittingProducts {
    Subscription search(Request request, Consumer<Result> onResult);

    /** The issuer whose products are looked for when a request names none; empty for all. */
    default String usualIssuer() {
        return "";
    }

    /** Remembers an issuer for all later searches and suggestions; empty for all of them. */
    default void chooseIssuer(String issuer) {
    }

    /**
     * What is looked for.
     *
     * @param underlying the share or index
     * @param families   kinds of products in the wanted order; empty for all that suit the expectation and
     *                   what the user trades, the preferred ones first
     * @param issuer     name of the issuer, empty for all; {@code null} for the one the user usually takes
     */
    record Request(Instrument underlying, Expectation expectation, List<ProductFamily> families, String issuer, Limits limits) {
        public Request {
            Objects.requireNonNull(underlying, "underlying");
            Objects.requireNonNull(expectation, "expectation");
            families = families == null ? List.of() : List.copyOf(families);
            limits = limits == null ? Limits.NONE : limits;
        }

        public static Request of(Instrument underlying, Expectation expectation) {
            return new Request(underlying, expectation, List.of(), null, Limits.NONE);
        }

        public Request of(ProductFamily... wanted) {
            return new Request(underlying, expectation, List.of(wanted), issuer, limits);
        }

        public Request from(String wantedIssuer) {
            return new Request(underlying, expectation, families, wantedIssuer, limits);
        }

        public Request within(Limits wanted) {
            return new Request(underlying, expectation, families, issuer, wanted);
        }
    }

    /**
     * Limits beyond the expectation, e.g. for the successor of a product that runs out.
     *
     * @param endsAfter       the product ends later than this day or never; {@code null} for no limit
     * @param highestLeverage percent it moves at most when the underlying moves by one; {@code null} for no limit
     * @param barrierDistance how far the knock-out barrier is away at least, as a part of the price; {@code null} for no limit
     */
    record Limits(LocalDate endsAfter, Double highestLeverage, Double barrierDistance) {
        public static final Limits NONE = new Limits(null, null, null);
    }

    enum State {
        /** More is coming. */
        SEARCHING,
        /** Everything was looked at; there may still be nothing that fits. */
        DONE,
        /** Nothing could be looked at; {@link Result#message()} says why. */
        FAILED
    }

    /** A kind of product without a result, and why. */
    record Gap(ProductFamily family, String reason) {
    }

    /**
     * @param products the products of every kind looked at, the best one first; kinds in the order asked for
     * @param share    the share itself with the same money, for comparison; {@code null} while unknown
     * @param gaps     kinds that have nothing to show
     * @param inputs   price, volatility and rates everything was worked out with; {@code null} while unknown
     * @param currency the currency of the underlying's price and of all levels
     * @param done     kinds looked at so far
     * @param total    kinds that are looked at
     * @param message  what is going on or what went wrong, a sentence for the user; may be empty
     */
    record Result(Request request, State state, Map<ProductFamily, List<FittingProduct>> products, FittingProduct share, List<Gap> gaps,
                  MarketInputs inputs, String currency, int done, int total, String message, Instant at) {
        public Result {
            Objects.requireNonNull(request, "request");
            Objects.requireNonNull(state, "state");
            Map<ProductFamily, List<FittingProduct>> copy = new LinkedHashMap<>();
            if (products != null) products.forEach((family, list) -> copy.put(family, List.copyOf(list)));
            products = java.util.Collections.unmodifiableMap(copy);
            gaps = gaps == null ? List.of() : List.copyOf(gaps);
            currency = currency == null ? "" : currency;
            message = message == null ? "" : message;
        }

        public boolean finished() {
            return state != State.SEARCHING;
        }

        /** The one product to suggest: the best of the first kind that has one which fits the expectation. */
        public Optional<FittingProduct> best() {
            return bestOfEach().stream().filter(product -> product.answer().suitable()).findFirst();
        }

        /** The best product of every kind, in the order of the kinds. */
        public List<FittingProduct> bestOfEach() {
            List<FittingProduct> best = new ArrayList<>();
            products.values().stream().filter(list -> !list.isEmpty()).forEach(list -> best.add(list.getFirst()));
            return best;
        }

        public List<FittingProduct> of(ProductFamily family) {
            return products.getOrDefault(family, List.of());
        }

        /** All products, kind by kind. */
        public List<FittingProduct> all() {
            return products.values().stream().flatMap(List::stream).toList();
        }
    }

    /** Finds nothing and says so; for parts that run without the finders. */
    static FittingProducts none() {
        return (request, onResult) -> {
            onResult.accept(new Result(request, State.FAILED, Map.of(), null, List.of(), null, "", 0, 0, "Die Suche nach Produkten ist hier nicht verfügbar.", Instant.now()));
            return () -> { };
        };
    }
}
