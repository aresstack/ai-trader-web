package com.aresstack.aitrader.adapter.local.cost;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.trading.cost.CostModule;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.cost.TariffFees;
import com.aresstack.aitrader.application.trading.cost.UsualOrder;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.TradingVenue;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeStatus;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.OwnConditions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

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

    @Test void thePriceListOfTheBankCountsWithoutAnySetup() {
        JsonFeeTariffSource source = new JsonFeeTariffSource(directory);
        CostPlanning costs = CostModule.create(TradingEnvironment.forTest(TradingMode.LIVE, TradingFixtures.clock()), source);
        assertTrue(costs.tariff().verified());
        assertEquals(source.published(), costs.tariff());
        assertEquals("", source.problem());
        assertFalse(Files.exists(source.file()), "nothing is placed for the user to fill in");
    }

    @Test void theInventedRulesOfEarlierVersionsSayNothing() throws Exception {
        JsonFeeTariffSource source = new JsonFeeTariffSource(directory);
        Files.createDirectories(source.file().getParent());
        Files.writeString(source.file(), "{\"schema\":1,\"data\":{\"version\":\"vorlage-ungeprueft\",\"verified\":false,\"rules\":["
                + "{\"id\":\"beispiel\",\"currency\":\"EUR\",\"feeSchedule\":{\"fixed\":1}}]}}");
        assertEquals(source.published(), source.load(TradingMode.LIVE));
        assertTrue(source.own().isEmpty());
        assertEquals("", source.problem());
    }

    @Test void confirmedRulesOfTheUserReplaceTheListAndCanBeGivenUp() throws Exception {
        JsonFeeTariffSource source = new JsonFeeTariffSource(directory);
        CostPlanning costs = CostModule.create(TradingEnvironment.forTest(TradingMode.LIVE, TradingFixtures.clock()), source);
        assertEquals(source.published().version(), costs.tariff().version());

        source.save(TradingFixtures.tariff());
        FeeTariff read = source.load(TradingMode.LIVE);
        assertEquals(TradingFixtures.tariff(), read);
        assertEquals("3.90", read.rules().get(1).feeSchedule().fixed().toPlainString());
        assertEquals(0, new BigDecimal("3.90").compareTo(costs.fee(sale("960", TradingFixtures.NOW)).total().orElseThrow().amount()));
        assertEquals(TradingFixtures.TARIFF_VERSION, costs.fee(sale("960", TradingFixtures.NOW)).tariffVersion());

        // An edit by hand is picked up without a restart. What is not confirmed waits; the bank's list counts meanwhile.
        String edited = Files.readString(source.file()).replace("\"verified\" : true", "\"verified\" : false");
        Files.writeString(source.file(), edited);
        Files.setLastModifiedTime(source.file(), FileTime.from(Instant.now().plusSeconds(5)));
        assertEquals(source.published(), source.load(TradingMode.LIVE));
        assertTrue(source.own().isEmpty());

        source.save(TradingFixtures.tariff());
        assertTrue(source.own().isPresent());
        source.discardOwn();
        assertTrue(source.own().isEmpty());
        assertEquals(source.published(), source.load(TradingMode.LIVE));
        assertTrue(Files.isRegularFile(source.file().resolveSibling("tariff.json.bak")), "the rules stay beside it");
    }

    @Test void whatTheUserPaysDifferentlyIsKeptAndAppliedToTheList() throws Exception {
        JsonFeeTariffSource source = new JsonFeeTariffSource(directory);
        assertTrue(source.conditions().none());
        OwnConditions conditions = new OwnConditions(new BigDecimal("15"), new BigDecimal("3.90"), LocalDate.of(2027, 6, 30));
        source.save(conditions);
        assertEquals(conditions, source.conditions());
        assertEquals(conditions, new JsonFeeTariffSource(directory).conditions());
        assertEquals(new BigDecimal("3.90"), euros(source, "LT|LiveTrading", "", "SHARE", "2000", "2026-12-30"));
        assertEquals(new BigDecimal("6.40"), euros(source, "TDG|Tradegate", "", "SHARE", "2000", "2026-12-30"), "what the exchange takes stays");
        assertEquals(new BigDecimal("0.00"), euros(source, "LT|LiveTrading", "BNP Paribas", "WARRANT", "1000", "2026-12-30"));

        Files.writeString(directory.resolve("fees/conditions.json"), "{\"schema\":1,\"data\":{\"discount\":\"150\"}}");
        Files.deleteIfExists(directory.resolve("fees/conditions.json.bak"));
        Files.setLastModifiedTime(directory.resolve("fees/conditions.json"), FileTime.from(Instant.now().plusSeconds(5)));
        assertTrue(source.conditions().none(), "a discount of 150 percent is a slip, so the list counts as it is");
        assertEquals(new BigDecimal("9.90"), euros(source, "LT|LiveTrading", "", "SHARE", "2000", "2026-12-30"));
        source.save(OwnConditions.NONE);
        assertEquals(source.published(), source.load(TradingMode.LIVE));
    }

    @Test void aFileThatCannotBeReadCountsForNothingAndNamesTheProblem() throws Exception {
        JsonFeeTariffSource source = new JsonFeeTariffSource(directory);
        Files.createDirectories(source.file().getParent());
        Files.writeString(source.file(), "{\"schema\":1,\"data\":{\"version\":\"x\",\"verified\":true,\"rules\":[{\"id\":\"r1\",\"currency\":\"EUR\","
                + "\"minVolume\":1000,\"operator\":\"MORE\",\"feeSchedule\":{\"fixed\":0}}]}}");
        assertEquals(source.published(), source.load(TradingMode.LIVE));
        assertTrue(source.problem().contains("r1"), source.problem());
        assertTrue(source.problem().contains("operator"), source.problem());

        Files.writeString(source.file(), "not json");
        Files.setLastModifiedTime(source.file(), FileTime.from(Instant.now().plusSeconds(5)));
        assertEquals(source.published(), source.load(TradingMode.LIVE));
        assertTrue(source.problem().contains("nicht lesbar"), source.problem());

        Files.delete(source.file());
        assertEquals(source.published(), source.load(TradingMode.LIVE));
        assertEquals("", source.problem());
    }

    @Test void aRuleWithoutFeeScheduleOrWithDuplicateIdFailsTheWholeDocument() throws Exception {
        JsonFeeTariffSource source = new JsonFeeTariffSource(directory);
        Files.createDirectories(source.file().getParent());
        String rule = "{\"id\":\"r1\",\"currency\":\"EUR\",\"feeSchedule\":{\"fixed\":1}}";
        Files.writeString(source.file(), "{\"schema\":1,\"data\":{\"version\":\"x\",\"verified\":true,\"rules\":[" + rule + "," + rule + "]}}");
        assertEquals(source.published(), source.load(TradingMode.LIVE));
        assertTrue(source.problem().contains("doppelt"), source.problem());
    }

    @Test void aFeeScheduleWithoutAnyFigureIsNotReadAsFree() throws Exception {
        JsonFeeTariffSource source = new JsonFeeTariffSource(directory);
        Files.createDirectories(source.file().getParent());
        Files.writeString(source.file(), "{\"schema\":1,\"data\":{\"version\":\"x\",\"verified\":true,\"rules\":["
                + "{\"id\":\"r1\",\"currency\":\"EUR\",\"thirdPartyCosts\":0,\"feeSchedule\":{}}]}}");
        assertEquals(source.published(), source.load(TradingMode.LIVE));
        assertTrue(source.problem().contains("feeSchedule"), source.problem());
    }

    // ── The price list itself ───────────────────────────────────

    /** Every case is one of the examples in docs/domain/gebuehren.md, worked out by hand from the bank's list. */
    @ParameterizedTest
    @CsvSource(textBlock = """
            LT|BNP Paribas|LiveTrading, BNP Paribas Emissions- und Handelsgesellschaft mbH, WARRANT,     1000,   0.00
            LT|BNP Paribas|LiveTrading, BNP Paribas Emissions- und Handelsgesellschaft mbH, WARRANT,     999.99, 9.90
            LT|LiveTrading,             Société Générale Effekten GmbH,                     CERTIFICATE, 5000,   0.00
            LT|LiveTrading,             SOCIETE GENERALE EFFEKTEN GMBH,                     WARRANT,     5000,   0.00
            STU|Stuttgart,              Morgan Stanley & Co. International plc,             WARRANT,     1000,   0.00
            FRA|Frankfurt,              Société Générale Effekten GmbH,                     WARRANT,     1000,   0.00
            STU|Stuttgart,              Société Générale Effekten GmbH,                     WARRANT,     1000,   12.40
            FRA|Frankfurt,              BNP Paribas Emissions- und Handelsgesellschaft mbH, WARRANT,     1000,   12.40
            LT|LiveTrading,             UBS AG,                                             WARRANT,     1000,   9.90
            LT|BNP Paribas|LiveTrading, BNP Paribas Emissions- und Handelsgesellschaft mbH, KNOCK_OUT,   5000,   17.40
            LT|LiveTrading,             '',                                                 SHARE,       2000,   9.90
            XTR|Xetra,                  '',                                                 SHARE,       2000,   12.40
            XTR|Xetra,                  '',                                                 SHARE,       10000,  32.40
            TDG|Tradegate,              '',                                                 ETF,         100000, 62.40
            FRA|Frankfurt,              '',                                                 SHARE,       1000,   14.90
            DUS|Düsseldorf,             '',                                                 SHARE,       1000,   14.90""")
    void theListAnswersTheUsualOrders(String venue, String issuer, String group, String volume, String euros) {
        assertEquals(new BigDecimal(euros), euros(new JsonFeeTariffSource(directory), venue, issuer, group, volume, "2026-12-30"));
    }

    @Test void abroadTheListKnowsTheBanksPartOnly() {
        FeeQuote quote = quote(new JsonFeeTariffSource(directory), "NYSE|New York", "", "SHARE", "2000", "2026-12-30");
        assertEquals(new BigDecimal("12.90"), quote.brokerFee().orElseThrow().amount());
        assertTrue(quote.thirdParty().isEmpty(), "what the foreign exchange charges is not on the list");
    }

    /** What the page "Gebühren" in the settings shows. */
    @ParameterizedTest
    @CsvSource(textBlock = """
            PARTNERS_WARRANT,  2000, 0.00,  0.00,  0.00
            PARTNERS_WARRANT,  900,  9.90,  19.80, 2.20
            OTHER_WARRANT,     2000, 9.90,  19.80, 0.99
            KNOCK_OUT,         2000, 9.90,  19.80, 0.99
            SHARE,             2000, 9.90,  19.80, 0.99
            SHARE_AT_EXCHANGE, 2000, 12.40, 24.80, 1.24
            SHARE_ABROAD,      2000, 12.90, 25.80, 1.29""")
    void theUsualOrdersStandSideBySide(UsualOrder order, String amount, String one, String both, String rise) {
        FeeTariff list = new JsonFeeTariffSource(directory).load(TradingMode.LIVE);
        UsualOrder.Cost cost = UsualOrder.costs(list, Money.eur(amount), Instant.parse("2026-12-30T12:00:00Z")).get(order.ordinal());
        assertEquals(order, cost.order());
        assertEquals(new BigDecimal(one), cost.one().total().orElseThrow().amount());
        assertEquals(new BigDecimal(both), cost.both().orElseThrow().amount());
        assertEquals(new BigDecimal(rise), cost.rise().orElseThrow());
        assertEquals(order != UsualOrder.SHARE_ABROAD, cost.one().complete(), "abroad the exchange's part is not on the list");
    }

    @Test void whatTheUserPaysDifferentlyIsSeenBeforeItIsSaved() {
        JsonFeeTariffSource source = new JsonFeeTariffSource(directory);
        FeeTariff cheaper = source.publishedWith(new OwnConditions(new BigDecimal("10"), null, null));
        List<UsualOrder.Cost> costs = UsualOrder.costs(cheaper, Money.eur("2000"), Instant.parse("2026-12-30T12:00:00Z"));
        assertEquals("8.91", costs.get(UsualOrder.SHARE.ordinal()).one().total().orElseThrow().amount().toPlainString());
        assertEquals("9.90", costs.get(UsualOrder.KNOCK_OUT.ordinal()).one().total().orElseThrow().amount().toPlainString(), "never for knock-outs");
        assertEquals(source.published(), source.load(TradingMode.LIVE), "nothing is saved yet");
    }

    @Test void withoutAPriceListTheUsualOrdersAreUnknown() {
        for (UsualOrder.Cost cost : UsualOrder.costs(FeeTariff.none(), Money.eur("2000"), TradingFixtures.NOW)) {
            assertEquals(FeeStatus.UNKNOWN, cost.one().status());
            assertTrue(cost.both().isEmpty() && cost.rise().isEmpty(), "nothing is made up");
        }
    }

    @Test void beforeTheListBeganNoFeeIsStated() {
        assertEquals(FeeStatus.UNKNOWN, quote(new JsonFeeTariffSource(directory), "XTR|Xetra", "", "SHARE", "2000", "2026-07-14").status());
    }

    @Test void everyExchangeTheProgramKnowsIsOnTheList() {
        JsonFeeTariffSource source = new JsonFeeTariffSource(directory);
        for (TradingVenue venue : TradingVenue.values()) {
            assertTrue(quote(source, venue.code() + "|" + venue.label(), "", "SHARE", "2000", "2026-12-30").complete(), venue.label());
        }
    }

    private static BigDecimal euros(JsonFeeTariffSource source, String venue, String issuer, String group, String volume, String day) {
        return quote(source, venue, issuer, group, volume, day).total().orElseThrow(() -> new AssertionError(venue + " " + issuer + " " + group)).amount();
    }

    private static FeeQuote quote(JsonFeeTariffSource source, String venue, String issuer, String group, String volume, String day) {
        Instant noon = LocalDate.parse(day).atTime(12, 0).toInstant(ZoneOffset.UTC);
        FeeQuote buy = null;
        for (OrderDraft.Side side : OrderDraft.Side.values()) {
            FeeQuote quote = new TariffFees(source.load(TradingMode.LIVE)).quote(new FeeRequest("", "", venue, issuer, group, side, OrderDraft.Type.LIMIT,
                    BigDecimal.TEN, Money.eur(volume), noon, 1));
            if (buy != null) assertEquals(buy, quote, "buying and selling cost the same");
            buy = quote;
        }
        return buy;
    }
}
