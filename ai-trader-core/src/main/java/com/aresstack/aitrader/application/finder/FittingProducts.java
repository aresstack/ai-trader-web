package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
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
 * <p>{@link #search} returns at once. The listener is called on a background thread: soon with the price of
 * the underlying and the first products, again after every further kind, and last with a finished result.
 * Closing the returned subscription ends the search. The latest search goes first when several wait.
 */
public interface FittingProducts {
    /** What levels of an index are written in. */
    String POINTS = "PKT";

    Subscription search(Request request, Consumer<Result> onResult);

    /**
     * What can be said without asking anybody, from products read some minutes ago; empty when nothing was.
     * For a target that is being dragged. Calculates for some tenths of a second, so call it on a worker.
     */
    default Optional<Result> known(Request request) {
        return Optional.empty();
    }

    /**
     * What products mean that somebody has picked already, out of the provider's own list or because he holds them.
     * Nothing is looked for and no limit applies. Each is worked out for itself with the price it has now, or with
     * the one it was picked with while the broker names none. Asks the broker, so call it on a worker.
     *
     * @return finished, or failed without a price of the underlying. A product that cannot be worked out is missing,
     *         and the reason stands among the gaps
     */
    default Result value(Request request, List<Picked> products) {
        return new Result(request, State.FAILED, null, Map.of(), null, List.of(), null, "", 0, 0, "Das lässt sich hier nicht berechnen.", null);
    }

    /** A product by its WKN or ISIN, also one the provider's lists do not have. Blocks. */
    default Numbered numbered(InstrumentRef number) {
        return Numbered.missing("Das lässt sich hier nicht nachschlagen.");
    }

    /** Issuers the provider offers to choose from, as far as its forms were read. */
    default List<String> issuers() {
        return List.of();
    }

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
     * @param opinion    what it is expected to do; what is left open follows "Mein Handel" and the share itself
     * @param currency   currency of target and stop, e.g. that of the chart they were drawn in; empty for that of
     *                   the {@link Result}
     * @param families   kinds of products in the wanted order; empty for all that suit the expectation and
     *                   what the user trades, the preferred ones first
     * @param issuer     name of the issuer, empty for all; {@code null} for the one the user usually takes
     */
    record Request(Instrument underlying, Opinion opinion, String currency, List<ProductFamily> families, String issuer, Limits limits) {
        public Request {
            Objects.requireNonNull(underlying, "underlying");
            Objects.requireNonNull(opinion, "opinion");
            currency = currency == null ? "" : currency.strip();
            families = families == null ? List.of() : List.copyOf(families);
            limits = limits == null ? Limits.NONE : limits;
        }

        /** Levels in the currency of the {@link Result}, which is usually that of the home exchange. */
        public static Request of(Instrument underlying, Opinion opinion) {
            return new Request(underlying, opinion, "", List.of(), null, Limits.NONE);
        }

        /** The same for somebody who said every part of it. */
        public static Request of(Instrument underlying, Expectation expectation) {
            return of(underlying, Opinion.of(expectation));
        }

        /** What the user usually trades, without any figure of their own. */
        public static Request usual(Instrument underlying, View view) {
            return of(underlying, Opinion.usual(view));
        }

        /** Target and stop are in this currency. */
        public Request in(String levels) {
            return new Request(underlying, opinion, levels, families, issuer, limits);
        }

        public Request of(ProductFamily... wanted) {
            return new Request(underlying, opinion, currency, List.of(wanted), issuer, limits);
        }

        public Request from(String wantedIssuer) {
            return new Request(underlying, opinion, currency, families, wantedIssuer, limits);
        }

        public Request within(Limits wanted) {
            return new Request(underlying, opinion, currency, families, issuer, wanted);
        }

        public View view() {
            return opinion.view();
        }

        /** What was asked for when every part of it was said, levels in {@link #currency}; {@code null} while something is open. */
        public Expectation expectation() {
            return opinion.exact().orElse(null);
        }
    }

    /**
     * Limits beyond the expectation, e.g. for the successor of a product that runs out.
     *
     * @param endsAfter       the product ends later than this day or never; {@code null} for no limit
     * @param highestLeverage percent it moves at most when the underlying moves by one; {@code null} for no limit
     * @param barrierDistance how far the barrier is away at least, as a part of the price; {@code null} for no limit
     */
    record Limits(LocalDate endsAfter, Double highestLeverage, Double barrierDistance) {
        public static final Limits NONE = new Limits(null, null, null);
    }

    /**
     * A product somebody has picked.
     *
     * @param bid  what a piece brought when it was picked; {@code null} when nobody has asked
     * @param ask  what a piece cost then; {@code null} when nobody has asked
     * @param page the provider's page of the product; may be empty
     * @param at   when bid and ask were read; {@code null} when nobody has asked
     */
    record Picked(DerivativeTerms terms, BigDecimal bid, BigDecimal ask, String page, Instant at) {
        public Picked {
            Objects.requireNonNull(terms, "terms");
            page = page == null ? "" : page;
        }

        /** A product of which nobody has asked the price, e.g. one in the depot. */
        public static Picked of(DerivativeTerms terms) {
            return new Picked(terms, null, null, "", null);
        }

        /** A product that was found before. */
        public static Picked of(FittingProduct product, Instant at) {
            return new Picked(product.answer().terms(), product.answer().bid(), product.answer().ask(), product.page(), at);
        }

        /** A row of the provider's list, with the terms that were read from it. */
        public static Picked of(DerivativeHit hit, DerivativeTerms terms, Instant at) {
            return new Picked(terms, FinderRows.bid(hit).orElse(null), FinderRows.ask(hit).orElse(null), hit.url(), at);
        }
    }

    /**
     * What a WKN or ISIN stands for.
     *
     * @param hit        the provider's row of it, or the same made from the product's own page; {@code null} when nobody knows it
     * @param underlying what moves it; {@code null} while that is not known for certain
     * @param listed     whether the provider's finder has it
     * @param message    why there is nothing, a sentence for the user
     */
    record Numbered(DerivativeHit hit, ProductFamily family, Instrument underlying, boolean listed, String source, String message) {
        static Numbered missing(String why) {
            return new Numbered(null, null, null, false, "", why);
        }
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
     * @param expectation what everything was worked out for, target and stop in {@code currency}; {@code null} while
     *                    the price of the underlying is unknown
     * @param products    the products of every kind looked at, the best one first; kinds in the order asked for
     * @param share       the share itself with the same money, for comparison; {@code null} while unknown
     * @param gaps        kinds that have nothing to show
     * @param inputs      price, volatility and rates everything was worked out with; {@code null} while unknown
     * @param currency    the currency of the underlying's price and of all levels
     * @param done        kinds looked at so far
     * @param total       kinds that are looked at
     * @param message     what is going on or what went wrong, a sentence for the user; may be empty
     * @param at          when the oldest of the lists behind the products was read
     */
    record Result(Request request, State state, Expectation expectation, Map<ProductFamily, List<FittingProduct>> products, FittingProduct share,
                  List<Gap> gaps, MarketInputs inputs, String currency, int done, int total, String message, Instant at) {
        public Result {
            Objects.requireNonNull(request, "request");
            Objects.requireNonNull(state, "state");
            Map<ProductFamily, List<FittingProduct>> copy = new LinkedHashMap<>();
            if (products != null) products.forEach((family, list) -> copy.put(family, List.copyOf(list)));
            products = Collections.unmodifiableMap(copy);
            gaps = gaps == null ? List.of() : List.copyOf(gaps);
            currency = currency == null ? "" : currency;
            message = message == null ? "" : message;
        }

        public boolean finished() {
            return state != State.SEARCHING;
        }

        /** What prices and levels of the underlying are written in, for texts: an index has points, not money. */
        public String unit() {
            return FittingProducts.unit(request.underlying(), currency);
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

    /** The unit for a level of this underlying in a text, see {@link Result#unit()}. */
    static String unit(Instrument underlying, String currency) {
        return underlying != null && underlying.isIndex() && !currency.isEmpty() ? POINTS : currency;
    }

    /** Finds nothing and says so; for parts that run without the finders. */
    static FittingProducts none() {
        return (request, onResult) -> {
            onResult.accept(new Result(request, State.FAILED, request.expectation(), Map.of(), null, List.of(), null, "", 0, 0,
                    "Die Suche nach Produkten ist hier nicht verfügbar.", Instant.now()));
            return () -> { };
        };
    }
}
