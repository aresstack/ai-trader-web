package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.adapter.demo.app.DemoBroker;
import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.analysis.derivative.DerivativeModule;
import com.aresstack.aitrader.analysis.derivative.FixtureCosts;
import com.aresstack.aitrader.application.DerivativeFinder;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.finder.FittingProducts.Limits;
import com.aresstack.aitrader.application.finder.FittingProducts.Picked;
import com.aresstack.aitrader.application.finder.FittingProducts.Request;
import com.aresstack.aitrader.application.finder.FittingProducts.Result;
import com.aresstack.aitrader.application.finder.FittingProducts.State;
import com.aresstack.aitrader.application.port.DerivativeFinderPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.derivative.CarrySupply;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.FinderOption;
import com.aresstack.aitrader.domain.finder.FinderQuery;
import com.aresstack.aitrader.domain.finder.FinderResultPage;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An expectation in, products out: the search goes the whole way over the invented products, whose finders behave like the real ones. */
class ProductSearchTest {
    private static final String EURO_SHARE = "DEMOA1";
    private static final String DOLLAR_SHARE = "DMARVX";

    private final TradingEnvironment environment = TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock());
    private final DemoBroker broker = DemoBroker.create(environment);
    /** The finders are public pages; the prices of the broker need a login. */
    private final DemoBroker offline = DemoBroker.create(environment);
    private final DerivativeAnalysis analysis = DerivativeModule.create(environment, new FixtureCosts(TradingFixtures.tariff()),
            new CarrySupply().rates((currency, on, days) -> Sourced.of(new BigDecimal(currency.equals("USD") ? "0.04" : "0.02"), TradingFixtures.NOW, "Test", DataQuality.LIVE)));
    private final Provider provider = new Provider();
    private TraderProfile profile = TraderProfile.standard();
    private String issuer = "";
    private Executor worker = Runnable::run;

    /** The invented finders, with a record of what they were asked. */
    private final class Provider implements DerivativeFinderPort {
        final List<FinderQuery> asked = new ArrayList<>();
        final List<String> resolved = new ArrayList<>();
        String failure = "";
        /** What the provider does to every hit before he lists it; null for one he does not have. */
        UnaryOperator<DerivativeHit> listing = UnaryOperator.identity();

        @Override public FinderForm form(FinderKind kind, String productType) {
            FinderForm form = broker.derivativeFinderPort().form(kind, productType);
            // Forms are kept by the real time of day.
            return new FinderForm(form.kind(), form.productType(), form.productTypes(), form.fields(), Instant.now(), form.source(), form.sourceUrl());
        }

        @Override public FinderResultPage search(FinderQuery query) {
            asked.add(query);
            return failure.isEmpty() ? listed(broker.derivativeFinderPort().search(query))
                    : new FinderResultPage(query, List.of(), Map.of(), "", List.of(), 1, 0, 0, TradingFixtures.NOW, "Test", "", failure);
        }

        private FinderResultPage listed(FinderResultPage page) {
            return new FinderResultPage(page.query(), page.columns(), page.sortKeys(), page.summary(), page.hits().stream().map(listing).filter(Objects::nonNull).toList(),
                    page.page(), page.pageCount(), page.totalHits(), page.collectedAt(), page.source(), page.sourceUrl(), page.error());
        }

        @Override public List<FinderOption> underlyings(FinderKind kind, String text) {
            resolved.add(kind + " " + text);
            return broker.derivativeFinderPort().underlyings(kind, text);
        }
    }

    @AfterEach void close() {
        broker.shutdown();
        offline.shutdown();
    }

    @BeforeEach void connect() {
        broker.connect();
    }

    private ProductSearch search() {
        return search(broker);
    }

    private ProductSearch search(DemoBroker prices) {
        return search(prices, environment.clock());
    }

    private ProductSearch search(DemoBroker prices, Clock clock) {
        return new ProductSearch(new DerivativeFinder(provider), prices.tradingData(), analysis, CurrencyRates::none, () -> profile, ListingPreference.first(),
                () -> issuer, chosen -> issuer = chosen, clock, worker, Duration.ZERO);
    }

    private Instrument instrument(String key) {
        return broker.instrumentSearchPort().search(key).getFirst();
    }

    private static List<Result> all(FittingProducts search, Request request) {
        List<Result> heard = new ArrayList<>();
        search.search(request, heard::add);
        return heard;
    }

    @ParameterizedTest
    @CsvSource({EURO_SHARE + ",RISES", DOLLAR_SHARE + ",RISES", DOLLAR_SHARE + ",FALLS", EURO_SHARE + ",SIDEWAYS"})
    void somebodyWhoOnlyNamesAShareGetsTheBestProductOfEveryKind(String key, View view) {
        ProductSearch search = search();
        List<Result> heard = all(search, Request.usual(instrument(key), view));
        Result first = heard.getFirst();
        assertEquals(State.SEARCHING, first.state());
        assertNotNull(first.expectation(), "price, target and stop are there before the first product");
        assertNotNull(first.share());
        assertFalse(first.message().isBlank());

        Result last = heard.getLast();
        assertEquals(State.DONE, last.state());
        assertEquals(last.total(), last.done());
        List<ProductFamily> expected = ProductFamily.suitedTo(view).stream().filter(family -> family != ProductFamily.INDEX && family != ProductFamily.BASKET).toList();
        assertEquals(List.of(), last.gaps());
        assertEquals(java.util.Set.copyOf(expected), last.products().keySet());
        assertEquals(key.equals(EURO_SHARE) ? "EUR" : "USD", last.currency());
        for (FittingProduct product : last.all()) {
            assertEquals(product.family().type(view).orElseThrow(), product.answer().terms().type(), product.product().name());
            assertTrue(product.answer().terms().underlying().isPresent() && !product.product().name().isBlank());
        }
        for (FittingProduct best : last.bestOfEach()) assertTrue(best.broken().isEmpty() || !best.answer().suitable(), best.product().name() + " " + best.broken());
        // The bad case never costs more than the profile allows.
        assertTrue(last.all().stream().filter(product -> product.answer().suitable())
                .allMatch(product -> product.answer().badCaseLoss().compareTo(Money.eur("100")) <= 0));
        FittingProduct best = last.best().orElseThrow();
        assertTrue(best.recommended(), best.product().name());
        if (view != View.SIDEWAYS) assertEquals(ProductFamily.WARRANT, best.family(), "the user prefers warrants");
    }

    @Test void aSuggestedWarrantIsAmongTheBestOfAllThereAre() {
        ProductSearch search = search();
        Instrument share = instrument(DOLLAR_SHARE);
        Result result = all(search, Request.usual(share, View.RISES).of(ProductFamily.WARRANT)).getLast();
        FinderRows everything = new FinderRows(new DerivativeFinder(provider), analysis, () -> { }, environment.clock());
        FinderForm form = everything.form(ProductFamily.WARRANT).orElseThrow();
        FinderQuery calls = ProductQueries.query(ProductFamily.WARRANT, form, everything.underlying(share, FinderKind.WARRANTS).orElseThrow(),
                new ProductQueries.Aim(result.inputs().underlyingPrice().value().doubleValue(), 5, result.expectation(), LocalDate.now(environment.clock()), Limits.NONE), "", "", true).orElseThrow();
        List<FinderRows.Row> rows = new ArrayList<>();
        FinderRows.Fetched page;
        do {
            page = everything.fetch(calls, result.best().orElseThrow().answer().terms().type(), share, "", result.inputs().underlyingPrice(), result.currency());
            rows.addAll(page.rows());
            calls = calls.withPage(calls.page() + 1);
        } while (page.more());
        ProductEvaluation evaluation = new ProductEvaluation(analysis, new UnderlyingReader(broker.tradingData(), CurrencyRates::none, ListingPreference.first(), environment.clock()), environment.clock());
        List<FittingProduct> order = evaluation.evaluate(ProductFamily.WARRANT, rows, List.of(),
                new ProductEvaluation.Conditions(result.inputs().volatility().value().doubleValue(), result.inputs().fxRate(), false), result.expectation(), Limits.NONE);
        int place = order.stream().map(FittingProduct::product).toList().indexOf(result.best().orElseThrow().product());
        assertTrue(rows.size() > 200 && place >= 0 && place < order.size() / 10, "Platz " + (place + 1) + " von " + order.size());
    }

    @Test void theSecondSearchAsksNothingTheFirstOneAnswered() {
        ProductSearch search = search();
        Request request = Request.usual(instrument(EURO_SHARE), View.RISES).of(ProductFamily.WARRANT, ProductFamily.KNOCK_OUT);
        assertTrue(search.known(request).isEmpty());
        Result first = all(search, request).getLast();
        int asked = provider.asked.size();
        List<Result> again = all(search, request);
        assertEquals(asked, provider.asked.size());
        assertEquals(2, again.getFirst().products().size(), "what was found is there at once");
        assertEquals(names(first), names(again.getLast()));

        // Another target needs no new question at all.
        Expectation higher = first.expectation().withTarget(first.expectation().target().multiply(new BigDecimal("1.1")));
        Result known = search.known(Request.of(request.underlying(), higher).of(ProductFamily.WARRANT)).orElseThrow();
        assertTrue(known.finished());
        assertEquals(asked, provider.asked.size());
        BigDecimal before = first.best().orElseThrow().answer().atTarget().percent();
        assertTrue(known.best().orElseThrow().answer().atTarget().percent().compareTo(before) > 0);
        assertEquals(List.of("WARRANTS", "CERTIFICATES"), provider.resolved.stream().map(question -> question.split(" ")[0]).distinct().toList());
        assertEquals(provider.resolved.stream().distinct().toList(), provider.resolved, "the share is looked up once per finder");
    }

    @Test void theTimeOfAnAnswerIsThatOfItsPrices() {
        Instant[] now = {TradingFixtures.NOW};
        ProductSearch search = search(broker, new Clock() {
            @Override public ZoneId getZone() {
                return environment.clock().getZone();
            }

            @Override public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override public Instant instant() {
                return now[0];
            }
        });
        Request request = Request.usual(instrument(EURO_SHARE), View.RISES).of(ProductFamily.WARRANT);
        assertEquals(TradingFixtures.NOW, all(search, request).getLast().at());
        int asked = provider.asked.size();

        // Whoever asks again after four minutes gets the same lists; that does not make them four minutes younger.
        now[0] = TradingFixtures.NOW.plus(Duration.ofMinutes(4));
        assertEquals(TradingFixtures.NOW, all(search, request).getLast().at());
        assertEquals(asked, provider.asked.size());

        // Later the old prices are there at once with their time, and new ones replace them.
        now[0] = TradingFixtures.NOW.plus(Duration.ofMinutes(12));
        List<Result> later = all(search, request);
        assertEquals(TradingFixtures.NOW, later.getFirst().at());
        assertEquals(now[0], later.getLast().at());
        assertTrue(provider.asked.size() > asked);
    }

    private static List<String> names(Result result) {
        return result.all().stream().map(product -> product.product().wkn()).toList();
    }

    @Test void theUsualIssuerComesFirstAndOthersFillItsGaps() {
        ProductSearch search = search();
        Instrument share = instrument(EURO_SHARE);
        all(search, Request.usual(share, View.RISES).of(ProductFamily.WARRANT));
        assertTrue(search.issuers().size() > 2);
        String chosen = search.issuers().stream().filter(name -> !name.equals("Demo Emittent")).findFirst().orElseThrow();
        search.chooseIssuer(chosen);
        assertEquals(chosen, search.usualIssuer());
        Result usual = all(search, Request.usual(share, View.RISES).of(ProductFamily.WARRANT)).getLast();
        assertTrue(usual.all().stream().allMatch(product -> product.answer().terms().issuer().equals(chosen)), usual.all().toString());
        // Its volatility was compared with that of the others all the same.
        assertTrue(usual.best().orElseThrow().checks().stream().anyMatch(check -> check.rule() == ProductRules.Rule.VOLATILITY));

        // A saved default criterion is the provider's own key; the user reads the name.
        FinderOption option = provider.form(FinderKind.WARRANTS, "").field("ID_GROUP_ISSUER").orElseThrow().options().stream().filter(offered -> offered.label().startsWith(chosen)).findFirst().orElseThrow();
        issuer = option.value();
        assertEquals(chosen, search.usualIssuer());
        assertEquals(names(usual), names(all(search, Request.usual(share, View.RISES).of(ProductFamily.WARRANT)).getLast()));
        issuer = "4711";
        assertEquals("", search.usualIssuer(), "a key without a name is nothing to read");

        issuer = "Unbekannte Bank";
        assertFalse(all(search, Request.usual(share, View.RISES).of(ProductFamily.WARRANT)).getLast().all().isEmpty());
        // Whoever asks for exactly this issuer is told that it has none.
        Result none = all(search, Request.usual(share, View.RISES).of(ProductFamily.WARRANT).from("Unbekannte Bank")).getLast();
        assertTrue(none.all().isEmpty());
        assertEquals("Keine passenden Optionsscheine von Unbekannte Bank gefunden.", none.gaps().getFirst().reason());
    }

    @Test void aTargetDrawnInEuroIsMeantInEuro() {
        ProductSearch search = search();
        Instrument share = instrument(DOLLAR_SHARE);
        Expectation dollars = all(search, Request.usual(share, View.RISES).of(ProductFamily.KNOCK_OUT)).getLast().expectation();
        BigDecimal rate = new BigDecimal(TradingFixtures.USD_PER_EUR);
        Expectation euro = new Expectation(View.RISES, dollars.target().divide(rate), dollars.days(), dollars.stake(), dollars.maxLoss(), dollars.stop().divide(rate));
        Result result = all(search, Request.of(share, euro).in("EUR").of(ProductFamily.KNOCK_OUT)).getLast();
        assertEquals("USD", result.currency());
        assertEquals(0, result.expectation().target().compareTo(dollars.target()));
        assertEquals(0, result.expectation().stop().compareTo(dollars.stop()));
    }

    @Test void aSuccessorKeepsItsLimits() {
        ProductSearch search = search();
        LocalDate end = LocalDate.of(2026, 9, 18);
        Result result = all(search, Request.usual(instrument(EURO_SHARE), View.RISES).of(ProductFamily.WARRANT, ProductFamily.KNOCK_OUT).within(new Limits(end, 8.0, 0.2))).getLast();
        assertEquals(2, result.bestOfEach().size(), result.gaps().toString());
        for (FittingProduct product : result.all()) {
            LocalDate last = product.answer().terms().valuationDate();
            assertTrue(last == null || last.isAfter(end), product.product().name());
            assertTrue(product.answer().leverage().doubleValue() <= 8, product.product().name());
            product.answer().barrierDistance().ifPresent(distance -> assertTrue(distance.doubleValue() >= 0.2, product.product().name()));
        }
    }

    @Test void theLatestSearchGoesFirstAndAClosedOneStaysSilent() {
        Deque<Runnable> waiting = new ArrayDeque<>();
        worker = waiting::add;
        ProductSearch search = search();
        List<String> order = new ArrayList<>();
        Subscription closed = search.search(Request.usual(instrument(EURO_SHARE), View.SIDEWAYS).of(ProductFamily.DISCOUNT), result -> order.add("closed"));
        List<Subscription> later = new ArrayList<>();
        search.search(Request.usual(instrument(EURO_SHARE), View.RISES).of(ProductFamily.WARRANT, ProductFamily.KNOCK_OUT), result -> {
            // While the first one is on its way, somebody asks for something else.
            if (later.isEmpty()) later.add(search.search(Request.usual(instrument(DOLLAR_SHARE), View.FALLS).of(ProductFamily.WARRANT), more -> order.add("second " + more.finished())));
            order.add("first " + result.finished());
        });
        closed.close();
        assertEquals(1, waiting.size(), "one worker is enough");
        waiting.poll().run();
        assertFalse(order.contains("closed"));
        assertTrue(order.indexOf("second true") < order.indexOf("first true"), order.toString());
        assertEquals(1, order.stream().filter("first true"::equals).count());
    }

    @Test void aProviderThatDoesNotAnswerIsAskedTwiceAndNotElevenTimes() {
        ProductSearch search = search();
        provider.failure = "comdirect ist gerade nicht erreichbar.";
        Result result = all(search, Request.usual(instrument(EURO_SHARE), View.RISES)).getLast();
        assertEquals(State.FAILED, result.state());
        assertEquals("comdirect ist gerade nicht erreichbar.", result.message());
        assertEquals(2, provider.asked.size());
        provider.failure = "";
        assertEquals(State.DONE, all(search, Request.usual(instrument(EURO_SHARE), View.RISES).of(ProductFamily.WARRANT)).getLast().state());
    }

    @Test void whatWasFoundStaysWhenTheProviderFailsLater() {
        ProductSearch search = search();
        Request request = Request.usual(instrument(EURO_SHARE), View.RISES).of(ProductFamily.WARRANT);
        Result before = all(search, request).getLast();
        provider.failure = "comdirect ist gerade nicht erreichbar.";
        Result after = all(search, Request.usual(instrument(EURO_SHARE), View.RISES).of(ProductFamily.WARRANT, ProductFamily.BONUS)).getLast();
        assertEquals(State.DONE, after.state());
        assertEquals(names(before), names(after));
        assertEquals("comdirect ist gerade nicht erreichbar.", after.gaps().getFirst().reason());
    }

    @Test void withoutALoginTheProviderNamesThePriceItself() {
        Instrument share = instrument(EURO_SHARE);
        Result result = all(search(offline), Request.usual(share, View.RISES).of(ProductFamily.WARRANT, ProductFamily.DISCOUNT)).getLast();
        assertEquals(State.DONE, result.state(), result.message());
        assertEquals("comdirect", result.inputs().underlyingPrice().source());
        assertTrue(result.best().orElseThrow().recommended());
    }

    @Test void withoutAnExchangeRateNothingIsPretended() {
        Instrument share = instrument(DOLLAR_SHARE);
        Result result = all(search(offline), Request.usual(share, View.RISES).of(ProductFamily.WARRANT)).getLast();
        assertEquals(State.FAILED, result.state());
        assertTrue(result.message().contains("Wechselkurs"), result.message());
        assertNull(result.share());
    }

    @Test void anIndexIsWrittenInPointsAndPaidInMoney() {
        Instrument index = instrument("DEMOIX");
        assertTrue(index.isIndex());
        Result result = all(search(), Request.usual(index, View.RISES).of(ProductFamily.WARRANT, ProductFamily.KNOCK_OUT, ProductFamily.INDEX)).getLast();
        assertEquals(State.DONE, result.state(), result.message());
        assertEquals("EUR", result.currency());
        assertEquals(List.of(), result.gaps());
        assertNull(result.share(), "nobody can buy the index itself");
        FittingProduct best = result.best().orElseThrow();
        assertTrue(best.recommended(), best.product().name() + " " + best.broken());
        assertTrue(AnswerText.of(result, LocalDate.now(environment.clock())).orElseThrow().story(best).contains(" Pkt."), "the target is no amount of money");
    }

    @Test void whatCannotBeLookedForIsNamedWithItsReason() {
        ProductSearch search = search();
        Result result = all(search, Request.usual(instrument(EURO_SHARE), View.FALLS).of(ProductFamily.DISCOUNT, ProductFamily.INDEX, ProductFamily.BASKET)).getLast();
        assertTrue(result.finished() && result.all().isEmpty());
        assertEquals(3, result.gaps().size());
        assertEquals("Discount-Zertifikate verdienen nicht an fallenden Kursen.", result.gaps().stream().filter(gap -> gap.family() == ProductFamily.DISCOUNT).findFirst().orElseThrow().reason());
    }

    @Test void onlyWhatTheUserTradesIsSuggestedAndThePreferredKindFirst() {
        Request request = Request.usual(instrument(EURO_SHARE), View.RISES);
        profile = TraderProfile.standard().withProducts(List.of(TraderProfile.Product.SHARE, TraderProfile.Product.KNOCK_OUT, TraderProfile.Product.WARRANT)).withPreferred(TraderProfile.Product.KNOCK_OUT);
        assertEquals(List.of(ProductFamily.KNOCK_OUT, ProductFamily.WARRANT, ProductFamily.DISCOUNT_WARRANT), SearchRun.families(request, profile));
        // Somebody who only trades shares and opens the search all the same sees every kind.
        assertEquals(11, SearchRun.families(request, TraderProfile.standard().withProducts(List.of(TraderProfile.Product.SHARE))).size());
    }

    // ── Products somebody has picked ────────────────────────────

    @Test void whatSomebodyHasPickedMeansTheSameAsInTheSearch() {
        ProductSearch search = search();
        Request request = Request.usual(instrument(DOLLAR_SHARE), View.RISES).of(ProductFamily.WARRANT, ProductFamily.KNOCK_OUT, ProductFamily.DISCOUNT);
        Result found = all(search, request).getLast();
        int asked = provider.asked.size();
        List<FittingProduct> best = found.bestOfEach();
        assertEquals(3, best.size());
        // The order is that of whoever picked them, not that of the search.
        Result valued = search.value(Request.usual(request.underlying(), View.RISES), best.reversed().stream().map(product -> Picked.of(product, found.at())).toList());
        assertEquals(State.DONE, valued.state(), valued.message());
        assertEquals(asked, provider.asked.size(), "nothing is looked for");
        assertEquals(best.reversed().stream().map(FittingProduct::product).toList(), valued.all().stream().map(FittingProduct::product).toList());
        assertEquals(found.expectation(), valued.expectation());
        assertEquals(found.share().answer().atTarget(), valued.share().answer().atTarget());
        for (FittingProduct product : best) {
            FittingProduct again = valued.all().stream().filter(other -> other.product().equals(product.product())).findFirst().orElseThrow();
            assertEquals(product.answer().atTarget(), again.answer().atTarget(), product.product().name());
            assertEquals(product.answer().badCase(), again.answer().badCase(), product.product().name());
            assertEquals(product.answer().quantity(), again.answer().quantity());
        }
    }

    @Test void aPickedProductIsWorkedOutEvenWhenItGoesTheOtherWay() {
        ProductSearch search = search();
        Instrument share = instrument(EURO_SHARE);
        FittingProduct put = all(search, Request.usual(share, View.FALLS).of(ProductFamily.WARRANT).within(new Limits(LocalDate.of(2026, 6, 1), null, null))).getLast().best().orElseThrow();
        // Of something in the depot nobody knows the price before.
        Result valued = search.value(Request.usual(share, View.RISES), List.of(Picked.of(put.answer().terms())));
        FittingProduct same = valued.all().getFirst();
        assertEquals(put.product(), same.product());
        assertEquals(0, put.answer().ask().compareTo(same.answer().ask()));
        assertTrue(same.answer().atTarget().result().signum() < 0, "a put loses when the share rises");
        assertFalse(same.answer().suitable());
        assertEquals(List.of(), valued.gaps());
        assertEquals(TradingFixtures.NOW, valued.at());
    }

    @Test void whileTheBrokerIsAwayAPickedProductKeepsItsPrice() {
        ProductSearch search = search(offline);
        Request request = Request.usual(instrument(EURO_SHARE), View.RISES).of(ProductFamily.WARRANT);
        Instant before = TradingFixtures.NOW.minus(Duration.ofMinutes(3));
        // Without a price of the share nothing can be said.
        Result none = search.value(request, List.of());
        assertEquals(State.FAILED, none.state());
        assertEquals("Für " + request.underlying().name() + " gibt es gerade keinen Kurs.", none.message());

        FittingProduct best = all(search, request).getLast().best().orElseThrow();
        Result valued = search.value(request, List.of(Picked.of(best, before), Picked.of(best.answer().terms())));
        assertEquals(State.DONE, valued.state(), valued.message());
        assertEquals(1, valued.all().size());
        assertEquals(before, valued.at(), "the answer is as old as its prices");
        assertEquals("Dafür gibt es gerade keinen Kurs.", valued.gaps().getFirst().reason());
    }

    @Test void everyWindowWorksWithTheSameFluctuation() {
        ProductSearch search = search();
        Request discount = Request.usual(instrument(DOLLAR_SHARE), View.RISES).of(ProductFamily.DISCOUNT);
        BigDecimal past = all(search, discount).getLast().inputs().volatility().value();
        BigDecimal expected = all(search, discount.of(ProductFamily.WARRANT)).getLast().inputs().volatility().value();
        assertTrue(Math.abs(expected.doubleValue() / past.doubleValue() - 1) > 0.001, "otherwise this says nothing");
        // Once the warrants have told what the market expects, the certificates are worked out with it as well.
        assertEquals(expected, all(search, discount).getLast().inputs().volatility().value());
        assertEquals(expected, search.value(discount, List.of()).inputs().volatility().value());
    }

    @Test void anIndexHasCertificatesOfItsOwn() {
        ProductSearch search = search();
        Instrument index = broker.instrumentSearchPort().search("DAX").stream().filter(Instrument::isIndex).findFirst().orElse(null);
        if (index == null) return;
        Result result = all(search, Request.usual(index, View.RISES).of(ProductFamily.INDEX, ProductFamily.WARRANT)).getLast();
        assertNull(result.share(), "nobody can buy an index itself");
        assertTrue(result.finished());
    }

    // ── One product by its number (ticket 631) ──────────────────

    /** A call that runs far longer than anybody expects something of a share, from an issuer who is not the first. */
    private DerivativeHit longRunning(Instrument share) {
        FinderForm form = provider.form(FinderKind.WARRANTS, "");
        FormFiller filler = new FormFiller(form);
        assertTrue(filler.underlying(new FinderOption(share.wkn(), share.name())) && filler.issuer("Musterbank"));
        LocalDate today = LocalDate.now(environment.clock());
        filler.maturity(today, today.plusMonths(18), today.plusMonths(24));
        return broker.derivativeFinderPort().search(filler.query("")).hits().stream().filter(hit -> hit.cell("Typ").equals("Call")).findFirst().orElseThrow();
    }

    @Test void aProductIsFoundByItsNumberHoweverLittleItFitsTheExpectation() {
        ProductSearch search = search();
        Instrument share = instrument(DOLLAR_SHARE);
        DerivativeHit wanted = longRunning(share);
        Result suggested = all(search, Request.usual(share, View.RISES).of(ProductFamily.WARRANT)).getLast();
        assertTrue(suggested.all().stream().noneMatch(product -> product.answer().terms().product().wkn().equals(wanted.wkn())), "otherwise this says nothing");

        for (InstrumentRef number : List.of(InstrumentRef.ofWkn(wanted.wkn(), ""), new InstrumentRef("", "", wanted.isin(), ""))) {
            FittingProducts.Numbered found = search.numbered(number);
            assertEquals("", found.message());
            assertTrue(found.listed());
            assertEquals(wanted, found.hit(), "the provider's own row");
            assertEquals(ProductFamily.WARRANT, found.family());
            assertEquals(share.wkn(), found.underlying().wkn(), "with the share it is about");
        }
    }

    @Test void aProductTheListLeavesOutIsShownFromItsOwnPageAndSaidToBeMissing() {
        Instrument share = instrument(DOLLAR_SHARE);
        DerivativeHit wanted = longRunning(share);
        provider.listing = hit -> hit.wkn().equals(wanted.wkn()) ? null : hit;
        FittingProducts.Numbered found = search().numbered(InstrumentRef.ofWkn(wanted.wkn(), ""));
        assertFalse(found.listed());
        assertEquals(share.wkn(), found.underlying().wkn());
        for (String column : List.of("WKN", "Typ", "Emittent", "Geld", "Brief")) assertEquals(wanted.cell(column), found.hit().cell(column), column);
        assertEquals(wanted.amount("Basispreis"), found.hit().amount("Basispreis"));

        provider.failure = "comdirect ist gerade nicht erreichbar.";
        assertEquals(wanted.wkn(), search().numbered(InstrumentRef.ofWkn(wanted.wkn(), "")).hit().wkn(), "also while the list does not answer");
    }

    @Test void aNumberNobodyKnowsAndAShareAreNoProduct() {
        assertNull(search().numbered(InstrumentRef.ofWkn("ZZZZZZ", "")).hit());
        FittingProducts.Numbered share = search().numbered(InstrumentRef.ofWkn(EURO_SHARE, ""));
        assertNull(share.hit());
        assertTrue(share.message().contains(EURO_SHARE), share.message());
    }

    @Test void productsWithoutAPriceAreNotPassedOverInSilence() {
        provider.listing = hit -> {
            Map<String, String> cells = new java.util.LinkedHashMap<>(hit.cells());
            cells.put("Geld", "--");
            cells.put("Brief", "--");
            return new DerivativeHit(hit.wkn(), hit.isin(), hit.name(), hit.url(), cells);
        };
        Result none = all(search(), Request.usual(instrument(DOLLAR_SHARE), View.RISES).of(ProductFamily.WARRANT)).getLast();
        assertTrue(none.all().isEmpty());
        assertTrue(none.gaps().getFirst().reason().contains("gerade keine Kurse"), none.gaps().toString());
    }
}
