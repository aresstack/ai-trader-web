package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.currency.CurrencyNotes;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.FifoLots;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.cost.BreakEven;
import com.aresstack.aitrader.domain.trading.cost.EntrySizing;
import com.aresstack.aitrader.domain.trading.cost.Exposure;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeSchedule;
import com.aresstack.aitrader.domain.trading.cost.FeeStatus;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.cost.PlannedOrder;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;
import com.aresstack.aitrader.domain.trading.cost.RiskLimits;
import com.aresstack.aitrader.domain.trading.cost.SaleLeg;
import com.aresstack.aitrader.domain.trading.cost.SalePlan;
import com.aresstack.aitrader.domain.trading.cost.SalePlanRequest;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Costs, size and limits of an order whose venue quotes in another currency than the tariff, the budget and
 * the account. On 2 March one euro is 1.25 dollars or 80 pence, before that 1.20 dollars; every expected
 * figure is worked out by hand from these rates.
 */
class ForeignCurrencyCostsTest {
    private static final Instant NOW = Instant.parse("2026-03-02T15:30:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 2);
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final AccountId ACCOUNT = new AccountId("DEMO-DEPOT");
    private static final Listing DOLLARS = new Listing(new ListingId("DEMO-S1.DEMO-NY"), "DEMO-S1", "DEMO-NY", "New York", "USD", BigDecimal.ONE);
    private static final Listing PENCE = new Listing(new ListingId("DEMO-S2.DEMO-LON"), "DEMO-S2", "DEMO-LON", "London", "GBp", BigDecimal.ONE);
    private static final Listing EUROS = new Listing(new ListingId("DEMO-S1.DEMO-FRA"), "DEMO-S1", "DEMO-FRA", "Frankfurt", "EUR", BigDecimal.ONE);
    private static final UnderlyingId UNDERLYING = new UnderlyingId("DEMO-UL");

    /** Units of a currency for one euro. */
    private record Rates(Map<String, String> now, Map<String, String> before) implements CurrencyRates {
        @Override public Optional<ExchangeRate> rate(String from, String to) {
            return rateOn(from, to, TODAY);
        }

        @Override public Optional<ExchangeRate> rateOn(String from, String to, LocalDate day) {
            Map<String, String> perEuro = day.isBefore(TODAY) ? before : now;
            CurrencyUnit source = CurrencyUnit.of(from).orElseThrow();
            CurrencyUnit target = CurrencyUnit.of(to).orElseThrow();
            if (day.isAfter(TODAY) || !perEuro.containsKey(source.currency()) || !perEuro.containsKey(target.currency())) return Optional.empty();
            BigDecimal value = n(perEuro.get(target.currency())).multiply(BigDecimal.valueOf(target.perUnit()))
                    .divide(n(perEuro.get(source.currency())).multiply(BigDecimal.valueOf(source.perUnit())), ExchangeRate.PRECISION);
            return Optional.of(new ExchangeRate(source.code(), target.code(), value, ExchangeRate.Kind.REFERENCE, day,
                    day.atTime(14, 15).atZone(ZONE).toInstant(), "Testkurs", DataQuality.FIXTURE));
        }

        @Override public String missing(String from, String to) {
            return rate(from, to).isPresent() ? "" : "Für " + from + " und " + to + " gibt es keinen Wechselkurs.";
        }

        @Override public Subscription onChange(Runnable listener) {
            return () -> { };
        }
    }

    private static final CurrencyRates RATES = new Rates(Map.of("EUR", "1", "USD", "1.25", "GBP", "0.8"), Map.of("EUR", "1", "USD", "1.20"));

    private static BigDecimal n(String value) {
        return new BigDecimal(value);
    }

    private static void same(String expected, Money actual) {
        assertTrue(Money.of(expected.substring(0, expected.indexOf(' ')), expected.substring(expected.indexOf(' ') + 1)).sameValue(actual),
                () -> "expected " + expected + " but was " + actual);
    }

    private static FeeRule rule(String id, String venue, OrderDraft.Side side, String currency, String minVolume, FeeSchedule schedule, String thirdParty) {
        return new FeeRule(id, "", "", venue, "", "", side, null, LocalDate.of(2026, 1, 1), null, currency,
                minVolume == null ? null : n(minVolume), minVolume == null ? null : VolumeOperator.GTE, FeeRule.Basis.ORDER_VOLUME, schedule,
                n(thirdParty), FeeRule.PartialFillPolicy.ONCE_PER_ORDER, "Test", NOW);
    }

    private static CostPlanning costs(CurrencyRates rates, FeeRule... rules) {
        FeeTariff tariff = new FeeTariff("test-1", ZONE, List.of(rules), "Test", true);
        return new TariffCostPlanning(() -> tariff, rates);
    }

    /** Sales are free from 1,000 EUR, else 3.90 EUR; purchases cost 0.25 %, 4.90 to 59.90 EUR, plus 2 EUR for the venue. */
    private static CostPlanning costs(CurrencyRates rates) {
        return costs(rates, rule("sell-free", "", OrderDraft.Side.SELL, "EUR", "1000", FeeSchedule.free(), "0"),
                rule("sell-small", "", OrderDraft.Side.SELL, "EUR", null, FeeSchedule.fixed("3.90"), "0"),
                rule("buy", "", OrderDraft.Side.BUY, "EUR", null, new FeeSchedule(null, n("0.25"), n("4.90"), n("59.90")), "2"));
    }

    private static FeeRequest order(OrderDraft.Side side, Listing listing, String volume, Instant at) {
        return new FeeRequest("", "", listing.exchangeId(), "", "", side, OrderDraft.Type.LIMIT, BigDecimal.ONE, new Money(n(volume), Exchange.unit(listing)), at, 1);
    }

    private static SalePlanRequest exit(Listing listing, String quantity, String cost, String limit, Money target) {
        return new SalePlanRequest(listing, "", "", List.of(new FifoLots.Lot("L1", NOW, n(quantity), n(cost))), List.of(),
                List.of(new SalePlanRequest.Leg(n(quantity), n(limit), OrderIntent.PROFIT_TARGET)), null, null, null, null, null, target, null,
                PriceGrid.uniform("0.01"), NOW);
    }

    // ── Fees ────────────────────────────────────────────────────

    @Test void aFeeInEurosIsStatedInTheCurrencyOfTheOrder() {
        // 0.25 % of 1,000 USD is 2.50 USD, below the minimum of 4.90 EUR = 6.125 USD; the venue takes 2 EUR = 2.50 USD.
        FeeQuote small = costs(RATES).fee(order(OrderDraft.Side.BUY, DOLLARS, "1000", NOW));
        same("6.13 USD", small.brokerFee().orElseThrow());
        same("2.50 USD", small.thirdParty().orElseThrow());
        same("8.63 USD", small.total().orElseThrow());
        assertEquals("buy", small.ruleId());
        // Within the bounds the percentage counts: 0.25 % of 10,000 USD.
        same("25.00 USD", costs(RATES).fee(order(OrderDraft.Side.BUY, DOLLARS, "10000", NOW)).brokerFee().orElseThrow());
        // And never more than 59.90 EUR = 74.875 USD.
        same("74.88 USD", costs(RATES).fee(order(OrderDraft.Side.BUY, DOLLARS, "100000", NOW)).brokerFee().orElseThrow());
        // 4.90 EUR are 3.92 GBP, 392 pence.
        same("392.00 GBX", costs(RATES).fee(order(OrderDraft.Side.BUY, PENCE, "50000", NOW)).brokerFee().orElseThrow());
    }

    @Test void theQuoteNamesTheRateItUsed() {
        FeeQuote quote = costs(RATES).fee(order(OrderDraft.Side.BUY, DOLLARS, "1000", NOW));
        Finding note = quote.notes().stream().filter(finding -> finding.code().equals(CurrencyNotes.CONVERTED)).findFirst().orElseThrow();
        assertEquals("Die Preisliste rechnet in EUR: umgerechnet mit 1 EUR = 1,2500 USD, Testkurs vom 02.03.2026. "
                + "Ein Aufschlag der Bank auf den Wechselkurs ist nicht enthalten.", note.message());
        // An order in euros has nothing to convert.
        assertFalse(Finding.contains(costs(RATES).fee(order(OrderDraft.Side.BUY, EUROS, "1000", NOW)).notes(), CurrencyNotes.CONVERTED));
    }

    @Test void aThresholdInEurosDecidesAnOrderInDollars() {
        // 1,000 EUR are 1,250 USD.
        same("0 USD", costs(RATES).fee(order(OrderDraft.Side.SELL, DOLLARS, "1250", NOW)).brokerFee().orElseThrow());
        same("4.88 USD", costs(RATES).fee(order(OrderDraft.Side.SELL, DOLLARS, "1249.99", NOW)).brokerFee().orElseThrow());
    }

    @Test void theFeeOfAPastDayUsesTheRateOfThatDay() {
        // One euro was 1.20 USD: 4.90 EUR = 5.88 USD.
        same("5.88 USD", costs(RATES).fee(order(OrderDraft.Side.BUY, DOLLARS, "1000", Instant.parse("2026-02-10T15:30:00Z"))).brokerFee().orElseThrow());
        // A day to come has no rate of its own yet, so the present one counts.
        same("6.13 USD", costs(RATES).fee(order(OrderDraft.Side.BUY, DOLLARS, "1000", Instant.parse("2026-04-10T15:30:00Z"))).brokerFee().orElseThrow());
    }

    @Test void withoutARateTheFeeStaysUnknownAndSaysWhy() {
        FeeQuote quote = costs(CurrencyRates.none()).fee(order(OrderDraft.Side.BUY, DOLLARS, "1000", NOW));
        assertEquals(FeeStatus.UNKNOWN, quote.status());
        assertTrue(quote.total().isEmpty());
        assertTrue(Finding.contains(quote.notes(), Finding.Codes.FEE_UNKNOWN));
        assertTrue(Finding.contains(quote.notes(), Finding.Codes.FX_MISSING));
        // A day before the first rate is named, for the present there is one.
        CurrencyRates today = new Rates(Map.of("EUR", "1", "USD", "1.25"), Map.of());
        FeeQuote old = costs(today).fee(order(OrderDraft.Side.BUY, DOLLARS, "1000", Instant.parse("2026-02-10T15:30:00Z")));
        assertTrue(old.notes().stream().anyMatch(finding -> finding.message().equals("Für den 10.02.2026 gibt es keinen Wechselkurs von EUR nach USD.")),
                () -> String.valueOf(old.notes()));
    }

    @Test void aRuleInTheCurrencyOfTheOrderIsMeantForIt() {
        CostPlanning both = costs(RATES, rule("euro", "", OrderDraft.Side.BUY, "EUR", null, FeeSchedule.fixed("4.90"), "0"),
                rule("dollar", "", OrderDraft.Side.BUY, "USD", null, FeeSchedule.fixed("14.95"), "0"));
        FeeQuote dollars = both.fee(order(OrderDraft.Side.BUY, DOLLARS, "1000", NOW));
        assertEquals("dollar", dollars.ruleId());
        same("14.95 USD", dollars.total().orElseThrow());
        assertEquals("euro", both.fee(order(OrderDraft.Side.BUY, EUROS, "1000", NOW)).ruleId());
    }

    // ── Sales ───────────────────────────────────────────────────

    @Test void thePreviewOfASaleStaysInTheCurrencyOfThePrices() {
        // 10 pieces for 1,000 USD, sold at 120: 1,200 USD are 960 EUR, below the free volume, so 3.90 EUR = 4.88 USD are due.
        SalePlan plan = costs(RATES).planExit(exit(DOLLARS, "10", "1000", "120", null));
        SaleLeg leg = plan.legs().get(0);
        same("1200 USD", leg.grossVolume());
        same("200 USD", leg.grossResult());
        same("195.12 USD", leg.netResult().orElseThrow());
        assertEquals(Optional.of(false), leg.meetsTariff());
        same("-50 USD", leg.distanceToThreshold().orElseThrow());
    }

    @Test void aTargetInEurosIsComparedWithAResultInDollars() {
        // Net 195.12 USD; 150 EUR are 187.50 USD and reached, 160 EUR are 200 USD and missed by 4.88 USD.
        assertTrue(costs(RATES).planExit(exit(DOLLARS, "10", "1000", "120", Money.eur("150"))).targetGap().isEmpty());
        SalePlan missed = costs(RATES).planExit(exit(DOLLARS, "10", "1000", "120", Money.eur("160")));
        same("4.88 USD", missed.targetGap().orElseThrow());
        assertTrue(Finding.contains(missed.findings(), CurrencyNotes.CONVERTED));

        SalePlan unchecked = costs(CurrencyRates.none()).planExit(exit(DOLLARS, "10", "1000", "120", Money.eur("160")));
        assertTrue(unchecked.targetGap().isEmpty());
        assertTrue(unchecked.findings().stream().anyMatch(finding -> finding.code().equals(Finding.Codes.FX_MISSING)
                && finding.message().startsWith("Das Ziel von 160,00 EUR ist nicht geprüft.")), () -> String.valueOf(unchecked.findings()));
    }

    @Test void theBreakEvenCountsTheConvertedFee() {
        // 1,000 USD for 10 pieces; below 1,250 USD the sale costs 4.875 USD, so 1,004.875 USD are needed: 100.49 a piece.
        BreakEven result = costs(RATES).breakEven(exit(DOLLARS, "10", "1000", "120", null), n("10"), Money.of("1000", "USD"));
        assertEquals(0, n("100.49").compareTo(result.price().orElseThrow()));
        // With 1,300 USD paid the sale is above the free volume and costs nothing.
        BreakEven free = costs(RATES).breakEven(exit(DOLLARS, "10", "1300", "150", null), n("10"), Money.of("1300", "USD"));
        assertEquals(0, n("130").compareTo(free.price().orElseThrow()));
    }

    // ── Size of a purchase ──────────────────────────────────────

    @Test void aBudgetInEurosBuysPiecesQuotedInDollars() {
        // 100 USD are 80 EUR a piece. 12 pieces cost 960 EUR plus 4.90 and 2 EUR; the 13th does not fit into 1,000 EUR.
        EntrySizing sizing = costs(RATES).sizeEntry(DOLLARS, order(OrderDraft.Side.BUY, DOLLARS, "0", NOW), n("100"), Money.eur("1000"),
                BigDecimal.ONE, BigDecimal.ONE, null);
        assertEquals(0, n("12").compareTo(sizing.maxQuantity()));
        same("960.00 EUR", sizing.purchaseVolume());
        same("6.90 EUR", sizing.purchaseFee().total().orElseThrow());
        assertTrue(Finding.contains(sizing.findings(), CurrencyNotes.CONVERTED));
        // 2,000 pence are 25 EUR: 39 pieces cost 975 EUR, 40 would leave nothing for the fee.
        assertEquals(0, n("39").compareTo(costs(RATES).sizeEntry(PENCE, order(OrderDraft.Side.BUY, PENCE, "0", NOW), n("2000"), Money.eur("1000"),
                BigDecimal.ONE, BigDecimal.ONE, null).maxQuantity()));
    }

    @Test void thePlannedExitStartsFromWhatThePurchaseCostInDollars() {
        SalePlanRequest exits = new SalePlanRequest(DOLLARS, "", "", List.of(), List.of(),
                List.of(new SalePlanRequest.Leg(n("12"), n("110"), OrderIntent.PROFIT_TARGET)), null, null, null, null, null, null, null, null, NOW);
        EntrySizing sizing = costs(RATES).sizeEntry(DOLLARS, order(OrderDraft.Side.BUY, DOLLARS, "0", NOW), n("100"), Money.eur("1000"),
                null, null, exits);
        // 966.90 EUR are 1,208.63 USD (from 1,208.625); 12 x 110 = 1,320 USD are more than 1,000 EUR and free of charge.
        SalePlan plan = sizing.exitPreview().orElseThrow();
        same("1208.63 USD", plan.legs().get(0).costBasis());
        same("111.37 USD", plan.totalNet().orElseThrow());
    }

    @Test void withoutARateNoSizeIsInvented() {
        EntrySizing sizing = costs(CurrencyRates.none()).sizeEntry(DOLLARS, order(OrderDraft.Side.BUY, DOLLARS, "0", NOW), n("100"), Money.eur("1000"),
                BigDecimal.ONE, BigDecimal.ONE, null);
        assertEquals(0, sizing.maxQuantity().signum());
        assertTrue(Finding.contains(sizing.findings(), Finding.Codes.FX_MISSING));
        assertFalse(Finding.contains(sizing.findings(), CostCodes.BUDGET_TOO_SMALL));
    }

    // ── Limits of the account ───────────────────────────────────

    private static Exposure check(CurrencyRates rates, Listing listing, String limitPrice, RiskLimits limits) {
        AccountState account = new AccountState(ACCOUNT, true, List.of(new AccountPosition("DEMO-S1", n("10"), n("200"), null)),
                TradeActivity.OrderState.CURRENT, List.of(), NOW, 1);
        PlannedOrder draft = new PlannedOrder("D", null, ACCOUNT, new OrderDraft(listing, OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, n("10"),
                n(limitPrice), null, null), OrderIntent.ENTRY, TradingMode.DEMO, "test", NOW);
        UnderlyingLink link = UnderlyingLink.unique(new InstrumentRef("DEMO-S1", "", "", ""), UNDERLYING, new InstrumentRef("DEMO-UL-I", "", "", ""), "Test");
        return costs(rates).check(draft, account, List.of(link), limits);
    }

    @Test void aDraftInDollarsIsHeldAgainstALimitInEuros() {
        RiskLimits limits = new RiskLimits(Money.eur("3000"), Money.eur("900"), null);
        // 2,000 EUR are held; 10 x 125 USD are 1,000 EUR, so the limit is exactly used up.
        Exposure fits = check(RATES, DOLLARS, "125", limits);
        same("2000 EUR", fits.held());
        same("1000.00 EUR", fits.draft());
        assertTrue(fits.buyAllowed());
        Finding guide = fits.findings().stream().filter(finding -> finding.code().equals(CostCodes.PLAN_STAKE)).findFirst().orElseThrow();
        assertEquals("Der Entwurf liegt mit 1.000,00 EUR um 100,00 EUR über dem Richtwert je Plan von 900,00 EUR.", guide.message());

        Exposure beyond = check(RATES, DOLLARS, "126", limits);
        assertFalse(beyond.buyAllowed());
        assertTrue(beyond.findings().stream().anyMatch(finding -> finding.code().equals(Finding.Codes.CONCENTRATION_LIMIT)
                && finding.message().contains("um 8,00 EUR")), () -> String.valueOf(beyond.findings()));
    }

    @Test void aLimitThatCannotBeComparedRefusesTheBuy() {
        Exposure unknown = check(CurrencyRates.none(), DOLLARS, "125", new RiskLimits(Money.eur("9000"), null, null));
        assertFalse(unknown.buyAllowed());
        assertTrue(Finding.contains(unknown.findings(), Finding.Codes.FX_MISSING));
        // Without a hard limit it is only said.
        assertTrue(check(CurrencyRates.none(), DOLLARS, "125", RiskLimits.none()).buyAllowed());
    }

    @Test void aLimitInDollarsConvertsWhatIsHeldInEuros() {
        Exposure exposure = check(RATES, DOLLARS, "125", new RiskLimits(Money.of("4000", "USD"), null, null));
        same("2500.00 USD", exposure.held());
        same("1250 USD", exposure.draft());
        assertTrue(exposure.buyAllowed());
    }

    @Test void theStakeWithoutALimitIsInTheCurrencyOfTheAccount() {
        Exposure exposure = check(RATES, DOLLARS, "125", RiskLimits.none());
        same("3000.00 EUR", exposure.total());
    }
}
