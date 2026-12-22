package com.aresstack.aitrader.adapter.local.cost;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.trading.cost.CostModule;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeStatus;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonFeeTariffSourceTest {
    @TempDir Path directory;

    private static FeeRequest sale(String volume, Instant at) {
        return new FeeRequest(TradingFixtures.BROKER, "", TradingFixtures.VENUE, TradingFixtures.ISSUER, TradingFixtures.PRODUCT_GROUP,
                OrderDraft.Side.SELL, OrderDraft.Type.LIMIT, BigDecimal.ONE, Money.eur(volume), at, 1);
    }

    @Test void demoDeskUsesTheBundledSyntheticTariffAndNeverTheUsersFile() {
        JsonFeeTariffSource source = new JsonFeeTariffSource(directory);
        FeeTariff demo = source.load(TradingMode.DEMO);
        FeeTariff fixture = TradingFixtures.tariff();
        assertTrue(demo.verified());
        assertEquals(fixture.version(), demo.version());
        assertEquals(fixture.rules().size(), demo.rules().size());
        for (int i = 0; i < fixture.rules().size(); i++) {
            FeeRule expected = fixture.rules().get(i);
            FeeRule actual = demo.rules().get(i);
            assertEquals(expected.id(), actual.id());
            assertEquals(expected.side(), actual.side());
            assertEquals(expected.broker(), actual.broker());
            assertEquals(expected.venue(), actual.venue());
            assertEquals(expected.productGroup(), actual.productGroup());
            assertEquals(expected.operator(), actual.operator());
            assertEquals(expected.partialFills(), actual.partialFills());
            assertEquals(0, expected.feeSchedule().fixed().compareTo(actual.feeSchedule().fixed()));
            assertEquals(expected.minVolume() == null, actual.minVolume() == null);
            // Open-ended, so the demo desk prices on any day.
            assertNull(actual.validTo());
        }
        assertFalse(Files.exists(source.file()), "the demo desk creates no user file");

        CostPlanning costs = CostModule.create(TradingEnvironment.forTest(TradingMode.DEMO, Clock.fixed(Instant.parse("2027-08-01T10:00:00Z"), ZoneOffset.UTC)), source);
        Instant later = Instant.parse("2027-08-01T10:00:00Z");
        assertEquals(0, new BigDecimal("3.90").compareTo(costs.fee(sale("960", later)).total().orElseThrow().amount()));
        assertEquals(0, BigDecimal.ZERO.compareTo(costs.fee(sale("1000", later)).total().orElseThrow().amount()));
        // Shares and funds carry invented flat fees at any venue, whatever broker a request names (the ETF screener asks as "comdirect").
        for (OrderDraft.Side side : OrderDraft.Side.values()) {
            assertEquals(0, new BigDecimal("4.90").compareTo(costs.fee(new FeeRequest("", "", "XETRA", "", "SHARE", side,
                    OrderDraft.Type.LIMIT, BigDecimal.TEN, Money.eur("2500"), later, 1)).total().orElseThrow().amount()));
            assertEquals(0, new BigDecimal("1.90").compareTo(costs.fee(new FeeRequest("comdirect", "", "DEMO-FRA", "", "ETF", side,
                    OrderDraft.Type.LIMIT, BigDecimal.TEN, Money.eur("2500"), later, 1)).total().orElseThrow().amount()));
        }
    }

    @Test void liveDeskGetsAnUnverifiedTemplateSoEveryFeeIsUnknown() {
        JsonFeeTariffSource source = new JsonFeeTariffSource(directory);
        CostPlanning costs = CostModule.create(TradingEnvironment.forTest(TradingMode.LIVE, TradingFixtures.clock()), source);
        FeeQuote quote = costs.fee(sale("2000", TradingFixtures.NOW));
        assertEquals(FeeStatus.UNKNOWN, quote.status());
        assertTrue(quote.total().isEmpty());
        assertTrue(Files.isRegularFile(source.file()), "the template is placed for the user to fill in");
        assertFalse(costs.tariff().verified());
        assertFalse(costs.tariff().isEmpty());
    }

    @Test void savedTariffRoundTripsExactlyAndAppliesFromTheNextCall() throws Exception {
        JsonFeeTariffSource source = new JsonFeeTariffSource(directory);
        CostPlanning costs = CostModule.create(TradingEnvironment.forTest(TradingMode.LIVE, TradingFixtures.clock()), source);
        assertEquals(FeeStatus.UNKNOWN, costs.fee(sale("960", TradingFixtures.NOW)).status());

        source.save(TradingFixtures.tariff());
        FeeTariff read = source.load(TradingMode.LIVE);
        assertEquals(TradingFixtures.tariff(), read);
        assertEquals("3.90", read.rules().get(1).feeSchedule().fixed().toPlainString());
        assertEquals(0, new BigDecimal("3.90").compareTo(costs.fee(sale("960", TradingFixtures.NOW)).total().orElseThrow().amount()));
        assertEquals(TradingFixtures.TARIFF_VERSION, costs.fee(sale("960", TradingFixtures.NOW)).tariffVersion());

        // An edit by hand is picked up without a restart.
        String edited = Files.readString(source.file()).replace("\"verified\" : true", "\"verified\" : false");
        Files.writeString(source.file(), edited);
        Files.setLastModifiedTime(source.file(), FileTime.from(Instant.now().plusSeconds(5)));
        assertEquals(FeeStatus.UNKNOWN, costs.fee(sale("960", TradingFixtures.NOW)).status());
    }

    @Test void damagedOrInvalidFileYieldsNoTariffAndNamesTheProblem() throws Exception {
        JsonFeeTariffSource source = new JsonFeeTariffSource(directory);
        Files.createDirectories(source.file().getParent());
        Files.writeString(source.file(), "{\"schema\":1,\"data\":{\"version\":\"x\",\"verified\":true,\"rules\":[{\"id\":\"r1\",\"currency\":\"EUR\","
                + "\"minVolume\":1000,\"operator\":\"MORE\",\"feeSchedule\":{\"fixed\":0}}]}}");
        assertTrue(source.load(TradingMode.LIVE).isEmpty());
        assertTrue(source.problem().contains("r1"), source.problem());
        assertTrue(source.problem().contains("operator"), source.problem());

        Files.writeString(source.file(), "not json");
        Files.setLastModifiedTime(source.file(), FileTime.from(Instant.now().plusSeconds(5)));
        assertTrue(source.load(TradingMode.LIVE).isEmpty());
        assertEquals(FeeStatus.UNKNOWN, CostModule.create(TradingEnvironment.forTest(TradingMode.LIVE, TradingFixtures.clock()), source)
                .fee(sale("2000", TradingFixtures.NOW)).status());
    }

    @Test void aRuleWithoutFeeScheduleOrWithDuplicateIdFailsTheWholeDocument() throws Exception {
        JsonFeeTariffSource source = new JsonFeeTariffSource(directory);
        Files.createDirectories(source.file().getParent());
        String rule = "{\"id\":\"r1\",\"currency\":\"EUR\",\"feeSchedule\":{\"fixed\":1}}";
        Files.writeString(source.file(), "{\"schema\":1,\"data\":{\"version\":\"x\",\"verified\":true,\"rules\":[" + rule + "," + rule + "]}}");
        assertTrue(source.load(TradingMode.LIVE).isEmpty());
        assertTrue(source.problem().contains("doppelt"), source.problem());
    }

    @Test void aFeeScheduleWithoutAnyFigureIsNotReadAsFree() throws Exception {
        JsonFeeTariffSource source = new JsonFeeTariffSource(directory);
        Files.createDirectories(source.file().getParent());
        Files.writeString(source.file(), "{\"schema\":1,\"data\":{\"version\":\"x\",\"verified\":true,\"rules\":["
                + "{\"id\":\"r1\",\"currency\":\"EUR\",\"thirdPartyCosts\":0,\"feeSchedule\":{}}]}}");
        assertTrue(source.load(TradingMode.LIVE).isEmpty());
        assertTrue(source.problem().contains("feeSchedule"), source.problem());
    }

    @Test void templateCarriesPlaceholderRulesForEtfsThatParse() {
        FeeTariff template = JsonFeeTariffSource.bundled("fees/tariff-template.json");
        assertFalse(template.verified());
        assertEquals(3, template.rules().stream().filter(rule -> rule.productGroup().equals("ETF")).count());
    }
}
