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
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.*;

/** The invented products of every kind, looked up, quoted and valued the way the program does it with real ones. */
class ProductSituationsTest {
    private final TradingEnvironment environment = TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock());
    private final DemoBroker broker = DemoBroker.create(environment);
    private ProductSituations situations;

    @BeforeEach void open() {
        broker.connect();
        DerivativeAnalysis analysis = DerivativeModule.create(environment, new FixtureCosts(TradingFixtures.tariff()));
        ProductDirectory links = new ProductDirectory(new ProductLookup(broker.tradingData(), analysis, ListingPreference.first(), UnaryOperator.identity())::look, new ProductDirectory.Store() {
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

    /** The sentence without its days and figures: they follow the course of the demo market. With fixed prices see ProductTextTest. */
    private static String words(ProductSituation situation) {
        return ProductText.sentence(situation).replaceAll("\\d+\\. \\p{L}+( \\d{4})?", "TAG").replaceAll("\\d+([.,]\\d+)*", "#");
    }

    private String words(ProductType type) {
        return words(situations.now(example(type), null));
    }

    /** 500 pieces, bought at this many times what one costs now. */
    private String bought(ProductType type, String times) {
        BigDecimal ask = situations.now(example(type), null).prices().ask();
        return words(situations.now(example(type), new Holding(new BigDecimal("500"), Optional.of(ask.multiply(new BigDecimal(times))))));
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
        assertEquals("Kaufst du jetzt, muss die Aktie bis TAG # % steigen, damit du im Plus bist. Jeder Tag ohne Bewegung kostet etwa # % vom Wert.",
                words(ProductType.CLASSIC_CALL));
        assertEquals("Die Aktie muss bis TAG noch # % steigen, damit du im Plus bist. Jeder Tag ohne Bewegung kostet dich etwa # €.",
                bought(ProductType.CLASSIC_CALL, "1.2"));
        assertEquals("Die Aktie muss bis TAG noch # % fallen, damit du im Plus bist. Jeder Tag ohne Bewegung kostet dich etwa # €.",
                bought(ProductType.CLASSIC_PUT, "1.2"));
    }

    @Test void aKnockOutTellsWhereItEnds() {
        ProductSituation turbo = situations.now(named("DEMO04"), null);
        assertEquals("Steigt die Aktie um # %, steigt der Schein um etwa # %. Fällt die Aktie um # % auf # €, ist der Schein wertlos.", words(turbo));
        assertEquals(new BigDecimal("90"), turbo.barrier().orElseThrow().price().stripTrailingZeros().setScale(0));
        String falling = bought(ProductType.TURBO_SHORT, "0.7");
        assertTrue(falling.startsWith("Die Aktie darf ") && falling.contains(" noch # % steigen, ohne dass du Verlust machst."), falling);
        assertTrue(falling.contains("Steigt die Aktie "), falling);
        Instrument mini = broker.derivatives().example("DMARVX", ProductType.TURBO_LONG).orElseThrow();
        assertTrue(words(situations.now(mini, null)).endsWith("auf # $, endet der Schein und zahlt nur noch einen Rest."), "strike and barrier of a mini future differ");
    }

    @Test void whoPaidMoreThanItCanEverPayIsTold() {
        ProductSituation capped = situations.now(example(ProductType.DISCOUNT_CALL), null);
        Holding dear = new Holding(new BigDecimal("500"), Optional.of(capped.most().orElseThrow().multiply(new BigDecimal("1.2"))));
        String told = words(situations.now(example(ProductType.DISCOUNT_CALL), dear));
        assertTrue(told.startsWith("Der Schein zahlt am TAG höchstens # €, du hast # € bezahlt."), told);
        assertEquals("Das Zertifikat zahlt am TAG höchstens # €, du hast # € bezahlt. Jeder Tag ohne Bewegung bringt dir etwa # €.",
                bought(ProductType.REVERSE_CONVERTIBLE, "1.4"));
    }

    @Test void aBonusIsLostAtItsBarrier() {
        assertEquals("Kaufst du jetzt, muss die Aktie bis TAG # % steigen, damit du im Plus bist. Fällt die Aktie vorher um # % auf # €, entfällt der Bonus.",
                words(ProductType.BONUS_CERTIFICATE));
    }

    @Test void aFactorCertificateMultipliesTheDay() {
        assertEquals("Bewegt sich die Aktie an einem Tag um 1 %, bewegt sich das Zertifikat um etwa 2 % in die andere Richtung.",
                ProductText.sentence(situations.now(example(ProductType.FACTOR_SHORT), null)));
    }

    @Test void shareAndProductAreConvertedBothWays() {
        ProductSituation call = situations.now(example(ProductType.CLASSIC_CALL), null);
        LocalDate day = LocalDate.of(2026, 3, 16);
        BigDecimal then = call.priceAt(new BigDecimal("110"), day).orElseThrow();
        assertTrue(then.compareTo(call.price().orElseThrow()) > 0 && call.priceAt(new BigDecimal("90"), day).orElseThrow().compareTo(call.price().orElseThrow()) < 0);
        assertEquals(110, call.underlyingAt(then, day).orElseThrow().doubleValue(), 0.1);
        assertTrue(ProductText.whatIf(call, new BigDecimal("110"), day).orElseThrow().startsWith("Aktie bei 110,00 € am 16. März: Der Schein ist dann etwa "));
    }

    @Test void theDescriptionNamesTheTerms() {
        assertEquals("Discount-Call auf Demo Industrie AG, Basispreis 78,00 €, Höchstbetrag ab 110,00 €, läuft bis 19.06.2026", ProductText.describe(situations.now(named("DEMO01")).link()));
        assertEquals("Turbo Long auf Demo Industrie AG, Knock-out bei 90,00 €, läuft ohne Ende", ProductText.describe(situations.now(named("DEMO04")).link()));
        assertEquals("Discount-Call 78,00 €, bis 19.06.2026 (DEMO01)", ProductText.brief(situations.now(named("DEMO01")).link()));
        assertEquals("Turbo Long 90,00 € (DEMO04)", ProductText.brief(situations.now(named("DEMO04")).link()));
        assertEquals("Discount-Call auf Demo Industrie 78,00 €, bis 19.06.2026", ProductText.name(situations.now(named("DEMO01")).link(), "Demo Industrie"));
        assertEquals("Turbo Long auf Demo Industrie 90,00 €", ProductText.name(situations.now(named("DEMO04")).link(), "Demo Industrie"));
        assertEquals("Demo Industrie AG", ProductText.name(situations.now(named("DEMOA1")).link(), "Demo Industrie"));
        assertEquals("Demo Industrie AG", ProductText.describe(situations.now(named("DEMOA1")).link()));
    }

    @Test void withoutAnUnderlyingTheDaysAreStillKnown() {
        ProductSituation twin = situations.now(named("DEMO05"));
        assertEquals("Mehrere Basiswerte kommen in Frage.", twin.gap());
        assertEquals("Der Schein läuft noch 109 Tage.", ProductText.sentence(twin));
        assertEquals("", ProductText.sentence(situations.now(named("DEMOA1"))));
    }
}
