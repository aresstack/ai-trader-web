package demo.ui.fx.trading;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.trading.plan.PlanBasis;
import com.aresstack.aitrader.application.trading.plan.PlanEditor;
import com.aresstack.aitrader.application.trading.plan.PlanOutlook;
import com.aresstack.aitrader.application.trading.plan.PlanProduct;
import com.aresstack.aitrader.application.trading.plan.PlanProducts;
import com.aresstack.aitrader.application.trading.plan.PlanProducts.Offer;
import com.aresstack.aitrader.application.trading.plan.PlanProducts.Wish;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import demo.ui.fx.AssembledDesk;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a plan is offered to buy, worked out by the real desk on the demo market. */
class PlanProductsTest {
    @TempDir Path home;
    private AssembledDesk assembled;
    private PlanBasis basis;
    private FittingProducts search = FittingProducts.none();
    private ProductLinks links = ProductLinks.none();
    private final List<Offer> heard = new ArrayList<>();

    @BeforeEach void open() {
        assembled = AssembledDesk.demo(home);
        basis = PlanBasis.read(assembled.desk(), DemoMarket.UNDERLYING, null, null);
    }

    @AfterEach void close() {
        assembled.close();
    }

    private Wish wish(TraderProfile.Product kind) {
        PlanEditor editor = new PlanEditor(assembled.desk().plans(), assembled.desk().environment().clock());
        editor.begin(basis, TraderProfile.standard().withPreferred(kind));
        return editor.wish().orElseThrow();
    }

    private Offer find(Wish wish) {
        heard.clear();
        products().find(wish, heard::add).close();
        return heard.get(heard.size() - 1);
    }

    private PlanProducts products() {
        return new PlanProducts(assembled.desk(), () -> search, () -> links, ListingPreference.first());
    }

    private static ProductLinks known(ProductLink... all) {
        return new ProductLinks() {
            @Override public ProductLink find(Instrument instrument) {
                return List.of(all).stream().filter(link -> link.instrument().id().equals(instrument.id())).findFirst().orElse(ProductLink.itself(instrument));
            }
            @Override public List<ProductLink> on(Instrument underlying) { return List.of(all); }
            @Override public Subscription onChange(Consumer<ProductLink> listener) { return () -> { }; }
            @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) { }
            @Override public void choose(Instrument product, Instrument underlying) { }
        };
    }

    private static ProductLink link(Instrument product, DerivativeTerms terms) {
        return ProductLink.searching(product).withTerms(terms, null, TradingFixtures.NOW).to(DemoMarket.UNDERLYING, null);
    }

    /** Eleven euros in the money for a tenth of a share, quoted at one and a half. */
    private static DerivativeTerms secondCall() {
        DerivativeTerms first = TradingFixtures.discountCall();
        return new DerivativeTerms(TradingFixtures.SECOND_PRODUCT, ProductType.CLASSIC_CALL, first.underlying(), "EUR", "EUR", first.strike(), null, null, first.ratio(),
                first.valuationDate(), first.maturity(), first.minimumAmount(), false, false, first.issuer(), Set.of(), "", TradingFixtures.NOW);
    }

    private static MarketInputs at(BigDecimal price) {
        return new MarketInputs(Sourced.of(price, TradingFixtures.NOW, "", DataQuality.MODEL), null, null, null, TradingFixtures.NOW);
    }

    private FittingProduct fitting(DerivativeTerms terms, String bid, String ask, MarketInputs inputs, Expectation expectation) {
        ProductAnswer answer = assembled.desk().derivatives().answer(terms, new BigDecimal(bid), new BigDecimal(ask), inputs, expectation, new ArrayList<>()).orElseThrow();
        return new FittingProduct(ProductFamily.of(terms.type()).orElseThrow(), answer, List.of(), "");
    }

    private static Expectation inDollars(Expectation euros) {
        BigDecimal rate = new BigDecimal("1.25");
        return new Expectation(euros.view(), euros.target().multiply(rate), euros.days(), euros.stake(), euros.maxLoss(), euros.stop().multiply(rate));
    }

    private static FittingProducts.Result result(FittingProducts.Request request, FittingProducts.State state, MarketInputs inputs, String currency, FittingProduct... products) {
        return new FittingProducts.Result(request, state, request.expectation(), products.length == 0 ? Map.of() : Map.of(products[0].family(), List.of(products)), null, List.of(), inputs, currency, 1, 1,
                "",
                TradingFixtures.NOW);
    }

    @Test void aTypicalWarrantStandsInUntilSomethingIsFound() {
        Offer last = find(wish(TraderProfile.Product.WARRANT));
        assertTrue(heard.get(0).searching());
        PlanProduct typical = last.suggestion().orElseThrow();
        assertEquals(PlanProduct.Source.CALCULATED, typical.source());
        assertFalse(typical.real());
        assertTrue(typical.name().startsWith("Call "), typical.name());
        assertEquals("Die Suche nach Produkten ist hier nicht verfügbar.", last.message());
        assertFalse(last.searching());
        assertEquals("Demo Industrie AG", last.share().name());
        PlanLevels levels = wish(TraderProfile.Product.WARRANT).levels();
        PlanOutlook warrant = typical.outlook(levels, 28, TraderProfile.standard(), null);
        PlanOutlook share = last.share().outlook(levels, 28, TraderProfile.standard(), null);
        assertTrue(warrant.quantity().signum() > 0);
        assertTrue(warrant.risk().amount().doubleValue() <= 100 && share.risk().amount().doubleValue() <= 100, warrant + " / " + share);
        assertTrue(warrant.stake().amount().doubleValue() < share.stake().amount().doubleValue(), "a warrant ties up less for the same risk");
        assertTrue(warrant.chance().signum() > 0 && share.chance().signum() > 0);
    }

    @Test void everyKindHasATypicalProduct() {
        for (TraderProfile.Product kind : List.of(TraderProfile.Product.WARRANT, TraderProfile.Product.KNOCK_OUT, TraderProfile.Product.CERTIFICATE)) {
            PlanProduct typical = find(wish(kind)).suggestion().orElseThrow();
            assertEquals(kind, typical.kind());
            assertTrue(typical.leverage() > 0, typical.toString());
        }
        Offer shares = find(wish(TraderProfile.Product.SHARE));
        assertEquals(List.of(), shares.products());
        assertEquals(PlanProduct.Source.SHARE, shares.suggestion().orElseThrow().source());
        assertEquals("", shares.message());
        assertEquals(1, heard.size(), "nothing to look for");
    }

    @Test void productsSomebodyHasLookedAtAreOfferedWhenTheSearchHasNone() {
        links = known(link(DemoMarket.TURBO, TradingFixtures.turboLong()), link(DemoMarket.SECOND_PRODUCT, secondCall()));
        Offer turbos = find(wish(TraderProfile.Product.KNOCK_OUT));
        assertEquals(1, turbos.products().size());
        PlanProduct turbo = turbos.products().get(0);
        assertEquals(PlanProduct.Source.KNOWN, turbo.source());
        assertEquals("DEMO04", turbo.product().wkn());
        assertEquals("", turbos.message());
        assertTrue(turbo.outlook(wish(TraderProfile.Product.KNOCK_OUT).levels(), 28, TraderProfile.standard(), null).quantity().signum() > 0);
        assertEquals("DEMO02", find(wish(TraderProfile.Product.WARRANT)).products().get(0).product().wkn());
    }

    @Test void whatTheSearchFindsReplacesTheTypicalProduct() {
        MarketInputs inputs = at(basis.price());
        search = (request, onResult) -> {
            assertEquals(List.of(ProductFamily.WARRANT, ProductFamily.DISCOUNT_WARRANT), request.families());
            FittingProduct first = fitting(TradingFixtures.discountCall(), "1.05", "1.06", inputs, request.expectation());
            onResult.accept(result(request, FittingProducts.State.SEARCHING, inputs, "EUR"));
            onResult.accept(result(request, FittingProducts.State.SEARCHING, inputs, "EUR", first));
            onResult.accept(result(request, FittingProducts.State.DONE, inputs, "EUR", first));
            return () -> { };
        };
        Offer last = find(wish(TraderProfile.Product.WARRANT));
        assertEquals(List.of(PlanProduct.Source.CALCULATED, PlanProduct.Source.CALCULATED, PlanProduct.Source.FOUND, PlanProduct.Source.FOUND),
                heard.stream().map(offer -> offer.products().get(0).source()).toList());
        assertEquals(List.of(true, true, true, false), heard.stream().map(Offer::searching).toList());
        PlanProduct found = last.products().get(0);
        assertEquals(new BigDecimal("1.06"), found.ask());
        // Bought where the user buys, so the tariff knows the fee.
        PlanOutlook outlook = found.outlook(wish(TraderProfile.Product.WARRANT).levels(), 28, TraderProfile.standard(), null);
        assertFalse(outlook.costsAssumed());
        assertEquals(0, outlook.costs().amount().compareTo(new BigDecimal("7.80")), outlook.toString());
    }

    @Test void aSearchThatCountsInDollarsKnowsThatThePlanIsInEuros() {
        MarketInputs dollars = new MarketInputs(Sourced.of(basis.price().multiply(new BigDecimal("1.25")), TradingFixtures.NOW, "", DataQuality.MODEL), null, null,
                Sourced.of(new BigDecimal("1.25"), TradingFixtures.NOW, "", DataQuality.MODEL), TradingFixtures.NOW);
        List<FittingProducts.Request> asked = new ArrayList<>();
        DerivativeTerms euro = TradingFixtures.turboLong();
        DerivativeTerms terms = new DerivativeTerms(euro.product(), ProductType.TURBO_LONG, euro.underlying(), "USD", "EUR", new BigDecimal("112.5"), null, new BigDecimal("112.5"),
                euro.ratio(), null, null, euro.minimumAmount(), false, false, euro.issuer(), Set.of(), "", TradingFixtures.NOW);
        search = (request, onResult) -> {
            asked.add(request);
            onResult.accept(result(request, FittingProducts.State.DONE, dollars, "USD", fitting(terms, "1.05", "1.06", dollars, inDollars(request.expectation()))));
            return () -> { };
        };
        Wish wish = wish(TraderProfile.Product.KNOCK_OUT);
        PlanProduct found = find(wish).products().get(0);
        assertEquals(1, asked.size());
        assertEquals("EUR", asked.get(0).currency());
        assertEquals(wish.levels().target(), asked.get(0).expectation().target());
        // The plan stays in euros: at 90 euros the share stands at 112.50 dollars, where this product ends.
        assertEquals(0, found.piece().sale(90, 5), 0.0011, "nothing but the least an issuer pays");
        assertTrue(found.piece().sale(100, 5) > 0);
    }

    @Test void theProductOfThePlanComesFirst() {
        links = known(link(DemoMarket.TURBO, TradingFixtures.turboLong()));
        Wish wish = wish(TraderProfile.Product.KNOCK_OUT);
        Wish kept = new Wish(wish.basis(), wish.kind(), wish.levels(), wish.holdingDays(), wish.limits(), InstrumentRef.of(DemoMarket.TURBO), TradingFixtures.turboLong());
        Offer last = find(kept);
        assertEquals("DEMO04", heard.get(0).products().get(0).product().wkn(), "it is there before the search answers");
        assertEquals(1, last.products().size(), "and does not appear twice");
    }

    @Test void anIndexCanOnlyBeBoughtThroughAProduct() {
        Instrument index = new Instrument("DEMO-A", "Demo Index", "", "", "", "", BigDecimal.ONE, List.of("XETRA"), "", "Index");
        basis = PlanBasis.read(assembled.desk(), index, TradingFixtures.UNDERLYING_LISTING, null);
        assertEquals("", basis.currency());
        assertNull(find(wish(TraderProfile.Product.WARRANT)).share());
        assertTrue(heard.get(0).suggestion().isPresent());
        Wish warrants = wish(TraderProfile.Product.SHARE);
        assertEquals(TraderProfile.Product.WARRANT, warrants.kind(), "the editor does not even ask for the index itself");
        Offer shares = find(new Wish(basis, TraderProfile.Product.SHARE, warrants.levels(), 20, warrants.limits(), null, null));
        assertTrue(shares.suggestion().isEmpty());
        assertEquals("Einen Index kann man nicht kaufen, nur Papiere darauf.", shares.message());
    }

    @Test void whoHasClosedItHearsNothingMore() {
        List<Consumer<FittingProducts.Result>> late = new ArrayList<>();
        List<FittingProducts.Request> requests = new ArrayList<>();
        boolean[] closed = {false};
        search = (request, onResult) -> {
            requests.add(request);
            late.add(onResult);
            return () -> closed[0] = true;
        };
        Subscription running = products().find(wish(TraderProfile.Product.WARRANT), heard::add);
        assertEquals(1, heard.size());
        running.close();
        late.get(0).accept(result(requests.get(0), FittingProducts.State.DONE, at(basis.price()), "EUR"));
        assertEquals(1, heard.size());
        assertTrue(closed[0]);
    }

    @Test void theWholeWayFromIdeaToPlan() {
        links = known(link(DemoMarket.TURBO, TradingFixtures.turboLong()));
        PlanEditor editor = new PlanEditor(assembled.desk().plans(), assembled.desk().environment().clock());
        editor.begin(basis, TraderProfile.standard().withPreferred(TraderProfile.Product.KNOCK_OUT));
        products().find(editor.wish().orElseThrow(), editor::offer);
        editor.idea("Erholung nach dem Rückgang");
        TradePlan plan = editor.save(TradePlan.OpenedFrom.CHART);
        assertEquals("DEMO04", plan.current().product().orElseThrow().wkn());
        PlanLevels levels = plan.current().levels().orElseThrow();
        assertTrue(levels.quantity().signum() > 0);
        assertTrue(levels.stop().compareTo(levels.entry()) < 0 && levels.target().compareTo(levels.entry()) > 0);
    }
}
