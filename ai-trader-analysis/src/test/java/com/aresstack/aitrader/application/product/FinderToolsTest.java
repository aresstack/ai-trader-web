package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.adapter.demo.app.DemoBroker;
import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.analysis.derivative.DerivativeModule;
import com.aresstack.aitrader.analysis.derivative.FixtureCosts;
import com.aresstack.aitrader.application.DerivativeFinder;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.company.SecurityLookup;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.finder.FittingProducts.Request;
import com.aresstack.aitrader.application.finder.FittingProducts.Result;
import com.aresstack.aitrader.application.finder.ProductSearch;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.data.NamedSecurities;
import com.aresstack.aitrader.application.trading.derivative.CarrySupply;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** What the advisors find on request: the whole search over the invented products, asked in the words of a user. */
class FinderToolsTest {
    private static final String SHARE = "DMARVX";

    private final TradingEnvironment environment = TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock());
    private final DemoBroker broker = DemoBroker.create(environment);
    private final DerivativeAnalysis analysis = DerivativeModule.create(environment, new FixtureCosts(TradingFixtures.tariff()),
            new CarrySupply().rates((currency, on, days) -> Sourced.of(new BigDecimal(currency.equals("USD") ? "0.04" : "0.02"), TradingFixtures.NOW, "Test", DataQuality.LIVE)));
    private final ProductSearch search = new ProductSearch(new DerivativeFinder(broker.derivativeFinderPort()), broker.tradingData(), analysis, CurrencyRates::none, TraderProfile::standard,
            ListingPreference.first(), () -> "", chosen -> { }, environment.clock(), Runnable::run);
    /** What a search has found is known by its number from then on, as in the program. */
    private final Map<String, FittingProduct> found = new LinkedHashMap<>();
    private final Map<String, Instrument> shares = new LinkedHashMap<>();
    private final List<Request> opened = new ArrayList<>();
    private final List<Integer> compared = new ArrayList<>();
    private final DeskToolbox toolbox = new DeskToolbox();

    @BeforeEach void install() {
        broker.connect();
        MarketOverview market = new MarketOverview(query -> found.containsKey(query) ? List.of(ProductLinks.instrument(found.get(query).product())) : broker.instrumentSearchPort().search(query),
                instrument -> List.of(), null, null, List::of);
        NamedSecurities securities = new NamedSecurities(market, new SecurityLookup(List.of(), null));
        new FinderTools(() -> securities, links(), () -> search, new FinderTools.Window() {
            @Override public void search(Request request) {
                opened.add(request);
            }

            @Override public void compare(Request request, List<FittingProduct> products) {
                opened.add(request);
                compared.add(products.size());
            }
        }, environment).register(toolbox);
    }

    private ProductLinks links() {
        return new ProductLinks() {
            @Override public ProductLink find(Instrument instrument) {
                FittingProduct product = found.get(instrument.wkn());
                if (product == null) return ProductLink.itself(instrument);
                return ProductLink.searching(instrument).withTerms(product.answer().terms(), Optional.empty(), TradingFixtures.NOW).to(shares.get(instrument.wkn()), null);
            }

            @Override public List<ProductLink> on(Instrument underlying) { return List.of(); }
            @Override public Subscription onChange(Consumer<ProductLink> listener) { return () -> { }; }
            @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) { }
            @Override public void choose(Instrument product, Instrument underlying) { }
        };
    }

    @AfterEach void close() {
        broker.shutdown();
    }

    private Instrument instrument(String key) {
        return broker.instrumentSearchPort().search(key).getFirst();
    }

    /** What the search finds on a share, as if the user had looked at it before. */
    private List<FittingProduct> known(String share, ProductFamily family) {
        List<Result> heard = new ArrayList<>();
        Instrument underlying = instrument(share);
        search.search(Request.usual(underlying, View.RISES).of(family), heard::add);
        List<FittingProduct> products = heard.getLast().of(family);
        products.forEach(product -> {
            found.put(product.product().wkn(), product);
            shares.put(product.product().wkn(), underlying);
        });
        return products;
    }

    private String call(String tool, Object... arguments) throws Exception {
        Map<String, Object> given = new LinkedHashMap<>();
        for (int i = 0; i < arguments.length; i += 2) given.put((String) arguments[i], arguments[i + 1]);
        return ((DeskToolResult.Text) toolbox.find(tool).orElseThrow().call(given)).text();
    }

    private String refused(String tool, Object... arguments) {
        return assertThrows(IllegalArgumentException.class, () -> call(tool, arguments)).getMessage();
    }

    private static void says(String text, String... parts) {
        for (String part : parts) assertTrue(text.contains(part), () -> "missing: " + part + "\n\n" + text);
    }

    // ── Searching ───────────────────────────────────────────────

    @Test void oneSentenceIsEnough() throws Exception {
        String text = call("product_find", "security", SHARE);
        says(text, "Auf Arvenix Systems (WKN DMARVX", " Das Ziel ist angenommen: So weit kommt der Kurs in dieser Zeit oft.", "\n1. ", "\n3. ", "\nDie Aktie selbst: ", "Gerechnet mit dem Modell");
        assertFalse(text.contains("\n4. "));
        assertEquals(List.of(), opened, "nobody asked for the window");
    }

    /** "Such mir einen Call auf Arvenix bis Juni mit Hebel 5." */
    @Test void aCallUntilJuneWithALeverage() throws Exception {
        String text = call("product_find", "security", SHARE, "kind", "Call", "until", "Juni", "target", "+15 %", "leverage", 5, "count", 5, "show", true);
        says(text, "bis 30. Juni auf ", "(+15 %)", "Das Fenster mit der Suche steht jetzt auf dem Bildschirm des Nutzers.");
        List<String> factors = text.lines().filter(line -> line.matches("\\d\\. .*")).map(line -> line.replaceAll(".* etwa ([\\d,]+)-mal .*", "$1")).toList();
        assertFalse(factors.isEmpty());
        for (String factor : factors) assertEquals(5, Double.parseDouble(factor.replace(',', '.')), 1.55, factors.toString());
        assertTrue(text.lines().filter(line -> line.matches("\\d\\. .*")).allMatch(line -> line.contains(". Call ")), text);
        assertEquals(List.of(ProductFamily.WARRANT), opened.getFirst().families());
        assertEquals(View.RISES, opened.getFirst().view());
    }

    @Test void aPutAndAFallingTargetMeanFallingPrices() throws Exception {
        says(call("product_find", "security", SHARE, "kind", "Put"), "\n1. Put ");
        says(call("product_find", "security", SHARE, "kind", "Turbo", "target", "-8 %"), "(−8 %)", "Short");
        says(call("product_find", "security", SHARE, "kind", "Bonus-Zertifikat", "direction", "seitwärts"), "kaum bewegt", "\n1. Capped Bonus ");
    }

    @Test void whatCannotBeIsExplained() throws Exception {
        says(call("product_find", "security", SHARE, "kind", "Discount-Zertifikat", "direction", "fällt"), "Discount-Zertifikate verdienen nicht an fallenden Kursen. Es passen: Optionsscheine, ");
        says(refused("product_find", "security", SHARE, "kind", "Lottoschein"), "Die Art „Lottoschein“ kenne ich nicht. Es gibt Call, Put, Optionsschein, ");
        says(refused("product_find", "security", SHARE, "until", "irgendwann"), "Bis wann?");
        says(refused("product_find", "security", SHARE, "stake", "-5"), "über null");
        says(call("product_find", "security", SHARE, "direction", "steigt", "target", "-5 %"), "passt nicht zur Richtung, deshalb gilt ein übliches.");
    }

    // ── Comparing ───────────────────────────────────────────────

    @Test void severalAreComparedForTheSameExpectation() throws Exception {
        List<FittingProduct> calls = known(SHARE, ProductFamily.WARRANT);
        String one = calls.get(0).product().wkn(), other = calls.get(calls.size() - 1).product().wkn();
        String text = call("product_compare", "securities", one + ", " + other, "target", "+10 %", "until", "2 Monate", "show", true);
        says(text, "WKN " + one, "WKN " + other, "(+10 %)", "\n1. Call ", "\n2. Call ", "\nDie Aktie selbst: ", "Sie stehen jetzt nebeneinander auf dem Bildschirm des Nutzers.");
        assertEquals(List.of(2), compared);
    }

    @Test void onlyProductsOnTheSameShareAreCompared() throws Exception {
        String one = known(SHARE, ProductFamily.WARRANT).getFirst().product().wkn(), other = known("DEMOA1", ProductFamily.WARRANT).getFirst().product().wkn();
        says(call("product_compare", "securities", one + "," + other), "Die Papiere beziehen sich auf verschiedene Werte, ");
        says(call("product_compare", "securities", one + "," + SHARE), " ist kein Schein und kein Zertifikat.", "Zum Vergleichen braucht es zwei");
        says(refused("product_compare", "securities", one), "mindestens zwei");
    }
}
