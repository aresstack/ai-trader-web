package demo.ui.fx.research.etf;

import com.aresstack.aitrader.adapter.demo.app.DemoEtfs;
import com.aresstack.aitrader.adapter.demo.app.DemoIndexes;
import com.aresstack.aitrader.analysis.research.etf.FundCourse.Span;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.etf.EtfCatalog;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.research.etf.EtfArea;
import com.aresstack.aitrader.domain.research.etf.EtfFund;
import com.aresstack.aitrader.domain.trading.DataQuality;
import demo.ui.fx.research.etf.EtfDesk.Compared;
import demo.ui.fx.research.etf.EtfDesk.Comparison;
import demo.ui.fx.research.etf.EtfDesk.Fund;
import demo.ui.fx.research.screener.DemoMarkets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the ETF window and the advisors know about funds, on the invented ones of the demo mode. */
class EtfDeskTest {
    private static final Duration PATIENCE = Duration.ofSeconds(20);
    private final DemoMarkets demo = DemoMarkets.open(DemoMarkets.EVENING);

    @AfterEach void close() {
        demo.close();
    }

    private static String isin(String name) {
        return DemoEtfs.catalog().all().stream().filter(fund -> fund.name().equals(name)).findFirst().orElseThrow().isin();
    }

    private static final String WORLD = isin("Demo MSCI World UCITS ETF thesaurierend"), PAYING = isin("Demo MSCI World UCITS ETF ausschüttend"),
            YOUNG = isin("Muster MSCI World UCITS ETF thesaurierend"), ALL_WORLD = isin("Muster All-World UCITS ETF thesaurierend"), GOLD = isin("Demo Physical Gold ETC");

    @Test void anAreaIsListedAtOnceAndGetsItsPrices(@TempDir Path folder) {
        EtfDesk desk = EtfFixtures.desk(demo, folder);
        List<Fund> before = desk.funds(EtfArea.WORLD);
        assertEquals(7, before.size());
        assertEquals("Demo MSCI World", before.getFirst().about().shortName(), "the largest first");
        assertFalse(before.getFirst().priced(), "charges and size need no prices");
        assertNull(desk.year(EtfArea.WORLD));

        desk.show("test", EtfArea.WORLD);
        desk.prices(before, PATIENCE);
        List<Fund> after = desk.funds(EtfArea.WORLD);
        assertTrue(after.stream().allMatch(Fund::priced));
        assertEquals(after.getFirst().change(Span.YEAR), desk.year(EtfArea.WORLD).change(), 1e-9);
        assertEquals("DEMF01", after.getFirst().facts().wkn());
        assertEquals(List.of(WORLD), desk.search("demf01").stream().map(Fund::isin).toList(), "a WKN is known as soon as prices are");
    }

    @Test void comparingReadsTenYearsAndMeasuresTheDistanceToTheIndex(@TempDir Path folder) {
        EtfDesk desk = EtfFixtures.desk(demo, folder);
        Comparison comparison = desk.await(List.of(WORLD, PAYING, YOUNG, ALL_WORLD), PATIENCE);
        assertEquals(List.of(WORLD, PAYING, YOUNG, ALL_WORLD), comparison.funds().stream().map(one -> one.fund().isin()).toList());

        Compared world = comparison.find(WORLD).orElseThrow();
        assertTrue(world.complete());
        assertFalse(Double.isNaN(world.course().change(Span.FIVE_YEARS)));
        assertNotNull(world.gap());
        assertTrue(world.gap().estimated(), "nobody publishes the course of that index");
        assertEquals(3, world.gap().funds());

        Compared paying = comparison.find(PAYING).orElseThrow();
        assertNull(paying.gap());
        assertTrue(paying.noGap().contains("Dividenden"), paying.noGap());

        Compared young = comparison.find(YOUNG).orElseThrow();
        assertTrue(young.complete(), "there is nothing older to read");
        assertTrue(Double.isNaN(young.course().change(Span.THREE_YEARS)));
        assertFalse(Double.isNaN(young.course().change(Span.YEAR)));

        assertEquals(4, comparison.positions().known());
        assertTrue(comparison.positions().shared() >= 5, "world indexes hold the same large companies");
    }

    @Test void theTableAndTheComparisonSayTheSame(@TempDir Path folder) {
        EtfDesk desk = EtfFixtures.desk(demo, folder);
        List<String> all = DemoEtfs.catalog().all().stream().map(EtfFund::isin).toList();
        List<Compared> compared = desk.await(all, PATIENCE).funds().stream().filter(one -> one.fund().priced()).toList();
        assertEquals(all.size(), compared.size());
        for (Compared one : compared) {
            for (Span span : List.of(Span.MONTH, Span.YEAR)) assertEquals(one.fund().change(span), one.course().change(span), one.fund().about().name() + ", " + span);
        }
    }

    @Test void aFundOnAnIndexWithItsOwnCourseIsMeasuredByIt(@TempDir Path folder) {
        EtfCatalog catalog = new EtfCatalog(DemoEtfs.catalog().all(), Map.of(DemoIndexes.US_NAME, demo.instrument(DemoIndexes.US_NAME).isin()));
        EtfDesk desk = EtfFixtures.desk(demo, folder, catalog, CurrencyRates.none());
        Compared fund = desk.await(List.of(isin("Demo US-Index UCITS ETF thesaurierend")), PATIENCE).funds().getFirst();
        assertNotNull(fund.gap(), fund.noGap());
        assertFalse(fund.gap().estimated(), "the index itself is known");
    }

    @Test void theBrokersSearchFindsWhatIsNotOnTheList(@TempDir Path folder) {
        List<EtfFund> fewer = DemoEtfs.catalog().all().stream().filter(fund -> !fund.isin().equals(ALL_WORLD) && !fund.isin().equals(GOLD)).toList();
        EtfDesk desk = EtfFixtures.desk(demo, folder, new EtfCatalog(fewer, Map.of()), CurrencyRates.none());
        assertEquals(1, desk.search("Muster All-World").size(), "only the one that pays out");
        assertTrue(desk.find(ALL_WORLD).isEmpty());

        assertTrue(desk.ask("Muster All-World", false).contains(ALL_WORLD));
        Fund found = desk.find(ALL_WORLD).orElseThrow();
        assertEquals("Muster All-World", found.about().shortName());
        assertTrue(desk.search("Muster All-World").stream().anyMatch(fund -> fund.isin().equals(ALL_WORLD)), "known from then on");
        desk.prices(List.of(found), PATIENCE);
        assertTrue(desk.find(ALL_WORLD).orElseThrow().priced(), "and its prices are kept like those of the others");

        assertTrue(desk.adopt(demo.instrument(GOLD)), "somebody has picked it in another window");
        assertTrue(desk.find(GOLD).isPresent());
        assertFalse(desk.adopt(demo.instrument("Demo Industrie AG")), "a share is no fund");
    }

    @Test void aSizeInAnotherCurrencyIsShownInEuros(@TempDir Path folder) {
        CurrencyRates rates = new CurrencyRates() {
            @Override public Optional<ExchangeRate> rate(String from, String to) {
                return from.equals("USD") && to.equals("EUR") ? Optional.of(new ExchangeRate(from, to, new BigDecimal("0.80"), ExchangeRate.Kind.REFERENCE, LocalDate.of(2026, 12, 29), null,
                        "Test", DataQuality.DELAYED)) : Optional.empty();
            }

            @Override public Optional<ExchangeRate> rateOn(String from, String to, LocalDate day) {
                return rate(from, to);
            }

            @Override public String missing(String from, String to) {
                return "";
            }

            @Override public Subscription onChange(Runnable listener) {
                return () -> { };
            }
        };
        EtfDesk desk = EtfFixtures.desk(demo, folder, DemoEtfs.catalog(), rates);
        assertEquals(48_200_000_000d * 0.8, desk.find(WORLD).orElseThrow().size(), 1);
        EtfDesk without = EtfFixtures.desk(demo, folder);
        assertEquals("USD", without.find(WORLD).orElseThrow().about().size().currency());
        assertTrue(Double.isNaN(without.find(WORLD).orElseThrow().size()), "not compared with euros as long as no rate is known");
    }

    @Test void theProductBehindAFundCarriesTheBrokersInstrument(@TempDir Path folder) {
        EtfDesk desk = EtfFixtures.desk(demo, folder);
        assertEquals(Optional.of(WORLD), desk.product(desk.find(WORLD).orElseThrow()).flatMap(product -> product.instrument()).map(instrument -> instrument.isin()));
    }
}
