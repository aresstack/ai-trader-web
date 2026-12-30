package com.aresstack.aitrader.analysis.derivative;

import com.aresstack.aitrader.adapter.demo.app.DemoBroker;
import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.product.Holdings;
import com.aresstack.aitrader.application.product.ProductDirectory;
import com.aresstack.aitrader.application.product.ProductLookup;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.marketdata.MarketDataModule;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.Holding;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** The invented products of every kind, looked up, quoted and valued the way the program does it with real ones. */
class ProductSituationsTest {
    private final TradingEnvironment environment = TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock());
    private final DemoBroker broker = DemoBroker.create(environment);
    private ProductSituations situations;

    @BeforeEach void open() {
        broker.connect();
        DerivativeAnalysis analysis = DerivativeModule.create(environment, new FixtureCosts(TradingFixtures.tariff()));
        ProductDirectory links = new ProductDirectory(new ProductLookup(broker.tradingData(), analysis, ListingPreference.first())::look, new ProductDirectory.Store() {
            @Override public List<ProductLink> load() { return List.of(); }
            @Override public void save(List<ProductLink> all) { }
        }, Runnable::run, environment.clock(), () -> true);
        situations = new ProductSituations(links, Holdings.of(broker.tradingData()), broker.tradingData(), analysis, MarketDataModule.create(environment, broker.tradingData()), ListingPreference.first(), environment);
    }

    @AfterEach void close() {
        broker.shutdown();
    }

    private Instrument example(ProductType type) {
        return broker.derivatives().example("DEMOA1", type).orElseThrow();
    }

    private Instrument named(String wkn) {
        return broker.instrumentSearchPort().search(wkn).getFirst();
    }

    private String bought(ProductType type, int quantity, String cost) {
        return ProductText.sentence(situations.now(example(type), new Holding(BigDecimal.valueOf(quantity), Optional.of(new BigDecimal(cost)))));
    }

    private String sentence(ProductType type) {
        return ProductText.sentence(situations.now(example(type), null));
    }

    @ParameterizedTest @EnumSource(value = ProductType.class, mode = EnumSource.Mode.EXCLUDE, names = {"UNKNOWN", "UNDERLYING"})
    void everyKindIsValuedAndPutIntoWords(ProductType type) {
        for (String underlying : List.of("DEMOA1", "DMARVX", "DEMOD1")) {
            Optional<Instrument> product = broker.derivatives().example(underlying, type);
            if (product.isEmpty()) continue;
            ProductSituation plain = situations.now(product.get(), null);
            assertEquals("", plain.gap(), product.get().name());
            assertFalse(ProductText.sentence(plain).isBlank(), product.get().name());
            assertEquals(5, plain.outlook().size());
            assertEquals(plain.price().orElseThrow().doubleValue(), plain.outlook().get(2).values().getFirst().amount().doubleValue(),
                    type == ProductType.EXPRESS_CERTIFICATE ? 0.5 : 0.001, "nothing has moved: " + product.get().name());
            // Bought at half and at twice the price: once in the money, once under water, and always worth a sentence.
            for (String factor : List.of("0.5", "2")) {
                Holding holding = new Holding(new BigDecimal("500"), Optional.of(plain.prices().ask().multiply(new BigDecimal(factor))));
                ProductSituation held = situations.now(product.get(), holding);
                assertEquals(factor.equals("2") ? -1 : 1, held.profit().orElseThrow().signum());
                assertFalse(ProductText.sentence(held).isBlank(), product.get().name());
            }
        }
    }

    @Test void aWarrantNeedsTimeAndMovement() {
        assertEquals("Kaufst du jetzt, muss die Aktie bis 18. September 7,1 % steigen, damit du im Plus bist. Jeder Tag ohne Bewegung kostet etwa 0,2 % vom Wert.",
                sentence(ProductType.CLASSIC_CALL));
        assertEquals("Die Aktie muss bis 18. September noch 4,6 % steigen, damit du im Plus bist. Jeder Tag ohne Bewegung kostet dich etwa 0,96 €.",
                bought(ProductType.CLASSIC_CALL, 500, "0.58"));
        assertEquals("Die Aktie muss bis 18. September noch 9,5 % fallen, damit du im Plus bist. Jeder Tag ohne Bewegung kostet dich etwa 0,83 €.",
                bought(ProductType.CLASSIC_PUT, 500, "0.847"));
    }

    @Test void aKnockOutTellsWhereItEnds() {
        assertEquals("Steigt die Aktie um 1 %, steigt der Schein um etwa 9 %. Fällt die Aktie um 11 % auf 90,00 €, ist der Schein wertlos.",
                ProductText.sentence(situations.now(named("DEMO04"), null)));
        assertEquals("Die Aktie darf bis 18. September noch 1,6 % steigen, ohne dass du Verlust machst. Jeder Tag ohne Bewegung kostet dich etwa 0,34 €. "
                + "Steigt die Aktie vorher um 8,8 % auf 110,00 €, ist der Schein wertlos.", bought(ProductType.TURBO_SHORT, 500, "0.721"));
        Instrument mini = broker.derivatives().example("DMARVX", ProductType.TURBO_LONG).orElseThrow();
        assertTrue(ProductText.sentence(situations.now(mini, null)).endsWith("auf 422,00 $, endet der Schein und zahlt nur noch einen Rest."), "strike and barrier of a mini future differ");
    }

    @Test void whoPaidMoreThanItCanEverPayIsTold() {
        assertEquals("Der Schein zahlt am 18. September höchstens 0,75 €, du hast 0,90 € bezahlt.", bought(ProductType.DISCOUNT_CALL, 100, "0.90"));
        assertEquals("Das Zertifikat zahlt am 18. September höchstens 104,11 €, du hast 135,83 € bezahlt. Jeder Tag ohne Bewegung bringt dir etwa 9,68 €.",
                bought(ProductType.REVERSE_CONVERTIBLE, 500, "135.83"));
    }

    @Test void aBonusIsLostAtItsBarrier() {
        assertEquals("Kaufst du jetzt, muss die Aktie bis 18. September 5,6 % steigen, damit du im Plus bist. Fällt die Aktie vorher um 36 % auf 65,00 €, entfällt der Bonus.",
                sentence(ProductType.BONUS_CERTIFICATE));
    }

    @Test void aFactorCertificateMultipliesTheDay() {
        assertEquals("Bewegt sich die Aktie an einem Tag um 1 %, bewegt sich das Zertifikat um etwa 2 % in die andere Richtung.", sentence(ProductType.FACTOR_SHORT));
    }

    @Test void whatIfIsOneSentenceToo() {
        ProductSituation call = situations.now(example(ProductType.CLASSIC_CALL), null);
        assertEquals("Aktie bei 110,00 € am 16. März: Der Schein ist dann etwa 1,37 € wert.",
                ProductText.whatIf(call, new BigDecimal("110"), LocalDate.of(2026, 3, 16)).orElseThrow());
        assertEquals("Aktie bei 90,00 € heute: Der Schein ist dann etwa 0,327 € wert.", ProductText.whatIf(call, new BigDecimal("90"), call.today()).orElseThrow());
        BigDecimal needed = call.underlyingAt(new BigDecimal("1.37"), LocalDate.of(2026, 3, 16)).orElseThrow();
        assertEquals(110, needed.doubleValue(), 0.1);
    }

    @Test void theDescriptionNamesTheTerms() {
        assertEquals("Discount-Call auf Demo Industrie AG, Basispreis 78,00 €, Höchstbetrag ab 110,00 €, läuft bis 19.06.2026", ProductText.describe(situations.now(named("DEMO01")).link()));
        assertEquals("Turbo Long auf Demo Industrie AG, Knock-out bei 90,00 €, läuft ohne Ende", ProductText.describe(situations.now(named("DEMO04")).link()));
        assertEquals("Discount-Call 78,00 €, bis 19.06.2026 (DEMO01)", ProductText.brief(situations.now(named("DEMO01")).link()));
        assertEquals("Turbo Long 90,00 € (DEMO04)", ProductText.brief(situations.now(named("DEMO04")).link()));
        assertEquals("Demo Industrie AG", ProductText.describe(situations.now(named("DEMOA1")).link()));
    }

    @Test void withoutAnUnderlyingTheDaysAreStillKnown() {
        ProductSituation twin = situations.now(named("DEMO05"));
        assertEquals("Mehrere Basiswerte kommen in Frage.", twin.gap());
        assertEquals("Der Schein läuft noch 109 Tage.", ProductText.sentence(twin));
        assertEquals("", ProductText.sentence(situations.now(named("DEMOA1"))));
    }
}
