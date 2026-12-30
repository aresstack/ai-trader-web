package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.application.finder.FinderRows.Fetched;
import com.aresstack.aitrader.application.finder.FinderRows.Row;
import com.aresstack.aitrader.application.finder.FinderRows.Unreachable;
import com.aresstack.aitrader.application.finder.FittingProducts.Gap;
import com.aresstack.aitrader.application.finder.FittingProducts.Request;
import com.aresstack.aitrader.application.finder.FittingProducts.Result;
import com.aresstack.aitrader.application.finder.FittingProducts.State;
import com.aresstack.aitrader.application.finder.Markets.Market;
import com.aresstack.aitrader.application.finder.ProductEvaluation.Conditions;
import com.aresstack.aitrader.application.trading.derivative.UnderlyingLink;
import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.FinderOption;
import com.aresstack.aitrader.domain.finder.FinderQuery;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;

/**
 * One search on its way: what is known so far and which question comes next. What a finder answered is
 * remembered in {@link FinderRows}, so a step that was called off halfway is quickly done again.
 */
final class SearchRun {
    /** What all searches share. */
    record Sources(Markets markets, UnderlyingReader currencies, FinderRows finder, ProductEvaluation evaluation, Duration patience, Clock clock) {
    }

    /** With fewer fitting products than this, less strict limits are tried as well. */
    private static final int ENOUGH = 3;
    /** How often the best warrant is compared with other issuers; after each time another one may be the best. */
    private static final int COMPARISONS = 3;
    /** Another volatility changes the order of the products only beyond this part of itself. */
    private static final double NOTICEABLE = 0.05;
    /** After this many failures in a row the provider is out of reach, and asking on only costs time. */
    private static final int GIVE_UP = 2;

    private final Request request;
    private final TraderProfile profile;
    private final Sources sources;
    private final List<String> issuers;
    private final List<ProductFamily> families;

    private final Map<ProductFamily, List<Row>> rows = new EnumMap<>(ProductFamily.class);
    private final Map<ProductFamily, List<FittingProduct>> products = new EnumMap<>(ProductFamily.class);
    private final Map<ProductFamily, String> gaps = new EnumMap<>(ProductFamily.class);
    /** Warrants of other issuers, only to compare with. */
    private final List<Row> others = new ArrayList<>();
    private final Set<String> compared = new HashSet<>();
    private Market market;
    private Expectation expectation;
    private double volatility;
    private boolean recalled;
    private boolean started;
    private int done;
    private int failures;
    private String trouble = "";
    private State state = State.SEARCHING;

    /** @param usualIssuer the issuer to prefer when the request names none; empty for all */
    SearchRun(Request request, TraderProfile profile, String usualIssuer, Sources sources) {
        this.request = request;
        this.profile = profile;
        this.sources = sources;
        this.issuers = request.issuer() != null ? List.of(request.issuer().strip()) : usualIssuer.isBlank() ? List.of("") : List.of(usualIssuer, "");
        this.families = families(request, profile);
        for (ProductFamily family : request.families()) refusal(family, request).ifPresent(reason -> gaps.put(family, reason));
    }

    /** The kinds worth looking at; what the user buys most of the time comes first. */
    static List<ProductFamily> families(Request request, TraderProfile profile) {
        List<ProductFamily> wanted = request.families().isEmpty() ? ProductFamily.suitedTo(request.view()) : request.families();
        List<ProductFamily> possible = wanted.stream().distinct().filter(family -> family != ProductFamily.SHARE && refusal(family, request).isEmpty()).toList();
        if (!request.families().isEmpty()) return possible;
        List<ProductFamily> traded = possible.stream().filter(family -> profile.products().contains(family.product())).toList();
        return (traded.isEmpty() ? possible : traded).stream().sorted(Comparator.comparing((ProductFamily family) -> family.product() != profile.preferred())).toList();
    }

    /** Why a kind cannot be looked for at all. */
    private static Optional<String> refusal(ProductFamily family, Request request) {
        if (family == ProductFamily.BASKET) return Optional.of("Ein Basket enthält mehrere Aktien und lässt sich nicht nach einer einzelnen suchen.");
        if (family == ProductFamily.INDEX && !request.underlying().isIndex()) return Optional.of("Index-Zertifikate gibt es nur auf ganze Indizes.");
        if (family.type(request.view()).isPresent()) return Optional.empty();
        return Optional.of(family.plural() + " verdienen nicht an " + (request.view() == View.FALLS ? "fallenden" : "ruhigen") + " Kursen.");
    }

    /**
     * Takes what earlier searches read and asks nobody.
     *
     * @return false when that is not enough to say anything
     */
    boolean recall(Duration age) {
        Optional<Market> known = sources.markets().remembered(request.underlying(), age);
        if (known.isEmpty() || !adopt(known.get())) return false;
        for (ProductFamily family : families) {
            Optional<FinderOption> underlying = sources.finder().knownUnderlying(request.underlying(), family.finder().orElseThrow());
            if (underlying.isEmpty()) continue;
            ProductType type = type(family);
            for (String issuer : issuers) {
                List<Row> found = sources.finder().rows(underlying.get(), type, issuer, age);
                if (!found.isEmpty()) rows.putIfAbsent(family, found);
            }
            if (family == ProductFamily.WARRANT) others.addAll(sources.finder().rows(underlying.get(), type, "", age));
        }
        rows.keySet().forEach(this::evaluate);
        return !products.isEmpty();
    }

    /** Asks the next question; nothing is lost when the provider's answer is called off. */
    void step() {
        if (!recalled) {
            recalled = true;
            // What an earlier search found is there at once; everything is read again all the same.
            if (recall(FinderRows.USABLE)) return;
        }
        if (!started) {
            start();
            started = true;
        } else if (done < families.size()) {
            look(families.get(done));
            done++;
        } else {
            uncompared().ifPresent(this::compare);
        }
        if (failures >= GIVE_UP || done == families.size() && uncompared().isEmpty()) finish();
    }

    /** Nothing more is asked. */
    void finish() {
        if (state == State.SEARCHING) state = nothing() && !trouble.isBlank() ? State.FAILED : State.DONE;
    }

    private boolean nothing() {
        return products.values().stream().allMatch(List::isEmpty);
    }

    /** Price and fluctuation of the underlying, and with them what the user usually expects. */
    private void start() {
        Optional<Market> now = sources.markets().read(request.underlying());
        if (now.isEmpty()) return;
        if (startFrom(now.get())) rows.keySet().forEach(this::evaluate); else state = State.FAILED;
    }

    private boolean startFrom(Market now) {
        boolean rates = sources.currencies().awaitRate(now.currency(), sources.patience())
                && (request.currency().isBlank() || sources.currencies().awaitRate(request.currency(), sources.patience()));
        return adopt(now) && rates;
    }

    /** Calculates with a price from now on; false while an exchange rate is missing, without which nothing can be said. */
    private boolean adopt(Market now) {
        market = now;
        if (volatility == 0) volatility = now.fluctuation().orElse(UsualExpectation.ASSUMED_VOLATILITY);
        Expectation wanted = request.expectation();
        if (wanted == null) {
            expectation = UsualExpectation.of(profile, now.price().value(), now.fluctuation().orElse(0), request.view());
        } else {
            BigDecimal target = level(wanted.target());
            BigDecimal stop = wanted.stop() == null ? null : level(wanted.stop());
            expectation = target == null ? null : new Expectation(wanted.view(), target, wanted.days(), wanted.stake(), wanted.maxLoss(), stop);
        }
        String foreign = expectation == null ? request.currency() : now.currency();
        if (expectation != null && (foreign.equals("EUR") || sources.currencies().perEuro(foreign).isPresent())) return true;
        trouble = sources.currencies().missingRate(foreign);
        return false;
    }

    /** A level of the request in the currency of the products; {@code null} without a rate. */
    private BigDecimal level(BigDecimal wanted) {
        return request.currency().isBlank() ? wanted : sources.currencies().convert(wanted, request.currency(), market.currency());
    }

    private void look(ProductFamily family) {
        try {
            find(family);
            failures = 0;
        } catch (Unreachable e) {
            failures++;
            trouble = e.getMessage();
            gaps.put(family, trouble);
        }
    }

    private void find(ProductFamily family) {
        FinderRows finder = sources.finder();
        Optional<FinderForm> form = finder.form(family);
        if (form.isEmpty()) {
            gaps.put(family, family.plural() + " bietet der Finder nicht an.");
            return;
        }
        Optional<FinderOption> underlying = finder.underlying(request.underlying(), form.get().kind());
        if (underlying.isEmpty()) {
            gaps.put(family, "Auf " + request.underlying().name() + " gibt es keine " + family.plural() + ".");
            return;
        }
        if (market == null && !startWithout(form.get(), underlying.get())) return;
        boolean offered = false;
        for (String issuer : issuers) {
            if (!new FormFiller(form.get()).issuer(issuer)) continue;
            List<Row> found = read(family, form.get(), underlying.get(), issuer);
            if (found.isEmpty()) continue;
            offered = true;
            rows.put(family, found);
            evaluate(family);
            if (fitting(products.get(family)) > 0) return;
        }
        if (offered && !products.getOrDefault(family, List.of()).isEmpty()) return;
        rows.remove(family);
        products.remove(family);
        String from = request.issuer() == null || request.issuer().isBlank() ? "" : " von " + request.issuer().strip();
        gaps.put(family, "Keine passenden " + family.plural() + from + " gefunden.");
    }

    /** Without a price from the broker the provider's own list says what the underlying costs. */
    private boolean startWithout(FinderForm form, FinderOption underlying) {
        Optional<Map.Entry<BigDecimal, String>> price = ProductQueries.open(form, underlying).flatMap(query -> FinderRows.price(sources.finder().page(query)));
        if (price.isEmpty()) trouble = "Für " + request.underlying().name() + " gibt es gerade keinen Kurs.";
        if (price.isPresent() && startFrom(sources.markets().stated(request.underlying(), price.get().getKey(), price.get().getValue()))) return true;
        state = State.FAILED;
        return false;
    }

    private List<Row> read(ProductFamily family, FinderForm form, FinderOption underlying, String issuer) {
        FinderRows finder = sources.finder();
        String order = finder.spreadKey(form);
        Optional<Fetched> first = ask(family, form, underlying, issuer, false);
        String written = first.map(Fetched::currency).orElse("");
        if (!written.isBlank() && !written.equals(market.currency())) {
            // The levels are not in the currency of the home exchange, so the limits did not fit them.
            Optional<Market> other = sources.markets().read(request.underlying(), written);
            if (other.isPresent() && startFrom(other.get())) {
                finder.forget(underlying);
                first = ask(family, form, underlying, issuer, false);
            }
        }
        // Only a list that was read tells how to sort by the difference between ask and bid.
        if (first.isPresent() && first.get().more() && !finder.spreadKey(form).equals(order)) ask(family, form, underlying, issuer, false);
        List<Row> found = finder.rows(underlying, type(family), issuer, FinderRows.CURRENT);
        if (fitting(evaluate(family, found, List.of())) >= ENOUGH) return found;
        ask(family, form, underlying, issuer, true);
        return finder.rows(underlying, type(family), issuer, FinderRows.CURRENT);
    }

    private Optional<Fetched> ask(ProductFamily family, FinderForm form, FinderOption underlying, String issuer, boolean wide) {
        // The past fluctuation stays the same all day, so the next search asks the same questions and gets its answers from memory.
        ProductQueries.Aim aim = new ProductQueries.Aim(market.price().value().doubleValue(), market.fluctuation().orElse(volatility), expectation, today(), request.limits());
        return ProductQueries.query(family, form, underlying, aim, issuer, sources.finder().spreadKey(form), wide).map(query -> fetch(query, type(family), issuer));
    }

    private Fetched fetch(FinderQuery query, ProductType type, String issuer) {
        return sources.finder().fetch(query, type, request.underlying(), issuer, market.price(), market.currency());
    }

    /** The best warrant while nobody knows whether others with the same strike and last day are cheaper. */
    private Optional<FittingProduct> uncompared() {
        if (compared.size() >= COMPARISONS) return Optional.empty();
        return products.getOrDefault(ProductFamily.WARRANT, List.of()).stream().filter(product -> product.answer().suitable()).findFirst()
                .filter(best -> best.checks().stream().noneMatch(check -> check.rule() == ProductRules.Rule.VOLATILITY) && !compared.contains(best.product().key()));
    }

    private void compare(FittingProduct warrant) {
        DerivativeTerms terms = warrant.answer().terms();
        try {
            FinderForm form = sources.finder().form(ProductFamily.WARRANT).orElseThrow();
            FinderOption underlying = sources.finder().underlying(request.underlying(), FinderKind.WARRANTS).orElseThrow();
            ProductQueries.like(terms, form, underlying, today(), sources.finder().spreadKey(form)).ifPresent(query -> others.addAll(fetch(query, terms.type(), "").rows()));
            evaluate(ProductFamily.WARRANT);
        } catch (Unreachable e) {
            // The products are found; only one rule stays unchecked.
            failures++;
        }
        compared.add(terms.product().key());
    }

    private void evaluate(ProductFamily family) {
        products.put(family, evaluate(family, rows.get(family), others));
        if (family != ProductFamily.WARRANT) return;
        OptionalDouble expected = ProductEvaluation.expected(products.get(family), today());
        if (expected.isEmpty() || Math.abs(expected.getAsDouble() / volatility - 1) < NOTICEABLE) return;
        // What the market expects of the coming weeks says more than the past, and it counts for every kind.
        volatility = expected.getAsDouble();
        products.replaceAll((other, before) -> evaluate(other, rows.get(other), others));
    }

    private List<FittingProduct> evaluate(ProductFamily family, List<Row> found, List<Row> neighbours) {
        return sources.evaluation().evaluate(family, found, family == ProductFamily.WARRANT ? neighbours : List.of(), conditions(), expectation, request.limits());
    }

    private static long fitting(List<FittingProduct> products) {
        return products.stream().filter(product -> product.answer().suitable()).count();
    }

    private Conditions conditions() {
        return new Conditions(volatility, sources.currencies().perEuro(market.currency()).orElse(null));
    }

    /** The share for the same money; {@code null} for an index, which nobody can buy. */
    private FittingProduct share() {
        if (request.underlying().isIndex()) return null;
        BigDecimal euro = sources.currencies().convert(market.price().value(), market.currency(), "EUR");
        BigDecimal bid = market.bidEuro() == null ? euro : market.bidEuro();
        BigDecimal ask = market.askEuro() == null ? euro : market.askEuro();
        if (bid == null || ask == null) return null;
        DerivativeTerms terms = new DerivativeTerms(InstrumentRef.of(request.underlying()), ProductType.UNDERLYING, UnderlyingLink.of(request.underlying()), market.currency(), "EUR",
                null, null, null, BigDecimal.ONE, null, null, null, false, false, "", Set.of(), market.price().source(), sources.clock().instant());
        return sources.evaluation().evaluate(ProductFamily.SHARE, List.of(new Row(terms, bid, ask, "", market.price())), List.of(), conditions(), expectation, FittingProducts.Limits.NONE)
                .stream().findFirst().orElse(null);
    }

    private ProductType type(ProductFamily family) {
        return family.type(request.view()).orElseThrow();
    }

    private LocalDate today() {
        return LocalDate.now(sources.clock());
    }

    boolean finished() {
        return state != State.SEARCHING;
    }

    /** Ends the search for a reason the user is told. */
    void fail(String reason) {
        trouble = reason;
        state = State.FAILED;
    }

    Result result() {
        Map<ProductFamily, List<FittingProduct>> ordered = new LinkedHashMap<>();
        for (ProductFamily family : families) if (products.containsKey(family)) ordered.put(family, products.get(family));
        boolean calculated = market != null && expectation != null && state != State.FAILED;
        return new Result(request, state, expectation, ordered, calculated ? share() : null, gaps.entrySet().stream().map(gap -> new Gap(gap.getKey(), gap.getValue())).toList(),
                calculated ? sources.evaluation().inputs(market.price(), conditions()) : null, market == null ? "" : market.currency(), done, families.size(), message(), sources.clock().instant());
    }

    private String message() {
        return switch (state) {
            case FAILED -> trouble;
            case SEARCHING -> done < families.size() ? "Suche " + families.get(done).plural() + " …" : "Vergleiche mit anderen Emittenten …";
            case DONE -> nothing() ? "Keine passenden Produkte gefunden." : "";
        };
    }
}
