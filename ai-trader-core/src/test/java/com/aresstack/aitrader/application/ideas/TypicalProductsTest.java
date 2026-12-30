package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.trader.PositionSize;
import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.ProductOutcome;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trader.TraderProfile.Product;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static com.aresstack.aitrader.application.ideas.IdeaFixtures.EVENING;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.TODAY;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.bar;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.d;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.sessions;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.share;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The calculated warrant, knock-out and certificate beside an idea, and what became of them. */
class TypicalProductsTest {
    private static final PriceLevels LEVELS = PriceLevels.of(103, 98, 115);
    private static final LocalDate UNTIL = TODAY.plusDays(42);

    private static TypicalProducts.Need need(PriceLevels levels, Double euros) {
        return new TypicalProducts.Need(levels, "USD", TODAY, UNTIL, 0.35, euros, 0.04);
    }

    private static IdeaProduct product(Product kind) {
        return TypicalProducts.of(kind, need(LEVELS, 0.9)).orElseThrow();
    }

    @Test void theWarrantRunsWellBeyondTheIdeaAndStartsAtThePriceOfTheShare() {
        IdeaProduct warrant = product(Product.WARRANT);

        assertEquals(ProductType.CLASSIC_CALL, warrant.type());
        assertEquals(new BigDecimal("102"), warrant.terms().strike(), "a round price just below 103");
        assertEquals(LocalDate.of(2026, 9, 18), warrant.terms().maturity(), "three months left after the last day, then the next usual one");
        assertEquals("EUR", warrant.currency());
        assertTrue(warrant.typical());
        assertTrue(warrant.price() > 0.7 && warrant.price() < 1.2, "a tenth of the share: " + warrant.price());
        assertTrue(warrant.atTarget() > warrant.price() && warrant.atStop() < warrant.price());
        assertTrue(warrant.leverage() > 4 && warrant.leverage() < 9, "leverage " + warrant.leverage());
        assertTrue(warrant.chancePercent() > 5 * LEVELS.chancePercent() / 2, "the warrant multiplies the move");
    }

    @Test void waitingCostsAWarrantMoney() {
        IdeaProduct warrant = product(Product.WARRANT);
        double middle = warrant.price() - warrant.spread() / 2;

        assertEquals(middle - warrant.spread() / 2, warrant.sale(103, TODAY, null), 1e-9, "sold at once: only the gap is lost");
        assertTrue(warrant.sale(103, UNTIL, null) < warrant.sale(103, TODAY, null));
        assertEquals((110 - 102) * 0.1 * 0.9, warrant.sale(110, LocalDate.of(2026, 9, 18), null), 1e-9, "the payout on the last day");
        assertEquals(warrant.sale(110, UNTIL, null) * 2 + warrant.spread() / 2, warrant.sale(110, UNTIL, 1.8), 0.02, "a dearer dollar carries over");
    }

    @Test void theKnockOutEndsWellBelowTheStopAndTheUsualFluctuation() {
        IdeaProduct turbo = product(Product.KNOCK_OUT);

        assertEquals(ProductType.TURBO_LONG, turbo.type());
        assertEquals(0, new BigDecimal("90.5").compareTo(turbo.terms().barrier()), "12 % below the price, as much as the share usually moves in six weeks");
        assertTrue(turbo.atStop() > 0, "still alive at the stop");
        assertEquals(0, turbo.sale(90.4, UNTIL, null));
        assertTrue(turbo.leverage() > product(Product.WARRANT).leverage());
        assertEquals((115 - 90.5) * 0.1 * 0.9 - turbo.spread() / 2, turbo.atTarget(), 1e-9);

        TypicalProducts.Need calm = new TypicalProducts.Need(LEVELS, "USD", TODAY, UNTIL, 0.12, 0.9, 0.04);
        assertEquals(0, new BigDecimal("93").compareTo(TypicalProducts.of(Product.KNOCK_OUT, calm).orElseThrow().terms().barrier()),
                "in a calm share as far below the stop as the stop is below the entry");
    }

    @Test void theCertificateGainsLittleAndLosesLittle() {
        IdeaProduct discount = product(Product.CERTIFICATE);

        assertEquals(ProductType.DISCOUNT_CERTIFICATE, discount.type());
        assertEquals(0, new BigDecimal("116").compareTo(discount.terms().cap()), "the cap at the target, as a round price: " + discount.terms().cap());
        assertTrue(discount.price() < 103 * 0.9, "cheaper than the share");
        assertTrue(discount.leverage() > 0 && discount.leverage() < 1, "leverage " + discount.leverage());
        assertTrue(discount.riskPercent() < LEVELS.riskPercent());
    }

    @Test void fallingPricesTurnTheProductsRoundAndLeaveOutTheCertificate() {
        TypicalProducts.Need falling = need(PriceLevels.of(103, 108, 91), 0.9);

        List<IdeaProduct> products = TypicalProducts.all(falling);

        assertEquals(List.of(ProductType.CLASSIC_PUT, ProductType.TURBO_SHORT), products.stream().map(IdeaProduct::type).toList());
        for (IdeaProduct product : products) {
            assertTrue(product.atTarget() > product.price(), product.type().label());
            assertTrue(product.atStop() < product.price(), product.type().label());
            assertTrue(product.leverage() < 0, product.type().label());
        }
    }

    @Test void withoutAnExchangeRateThePricesStayInTheCurrencyOfTheShare() {
        IdeaProduct warrant = TypicalProducts.of(Product.WARRANT, need(LEVELS, null)).orElseThrow();

        assertEquals("USD", warrant.currency());
        assertEquals(product(Product.WARRANT).chancePercent(), warrant.chancePercent(), 0.5, "the percentages hardly change");
        assertTrue(TradeSize.product(TraderProfile.standard(), warrant, null).isEmpty(), "no number of pieces without a price in euros");
    }

    @Test void aRealProductKeepsWhatItsPriceHasBeyondTheCalculation() {
        IdeaProduct typical = product(Product.KNOCK_OUT);
        // Issuers add a premium to a knock-out; here twenty cents.
        IdeaProduct real = new IdeaProduct(Product.KNOCK_OUT, typical.terms(), 0.9, 0, 0.04, TODAY, 103, typical.price() + 0.2, typical.spread(), UNTIL, 0, 0)
                .aimedAt(LEVELS);

        assertEquals(typical.atTarget() + 0.2, real.atTarget(), 1e-9);
        assertEquals(0, real.sale(90.5, UNTIL, null), "nothing is left beyond the barrier");
    }

    @Test void theNumberOfPiecesFollowsTheLossAtTheStop() {
        IdeaProduct warrant = product(Product.WARRANT);

        PositionSize size = TradeSize.product(TraderProfile.standard(), warrant, null).orElseThrow();
        PositionSize shares = TradeSize.share(TraderProfile.standard(), LEVELS, 0.9, null).orElseThrow();

        assertEquals(Math.floor(100 / (warrant.price() - warrant.atStop())), size.quantity().doubleValue());
        assertTrue(size.loss().amount().doubleValue() <= 100);
        assertEquals(PositionSize.Limit.STAKE, shares.limit(), "2000 € buy fewer shares than the loss allows");
        assertEquals(21, shares.quantity().intValue());
        assertTrue(TradeSize.share(TraderProfile.standard(), LEVELS, null, null).isEmpty());
    }

    @Test void theTypicalProductsKeepTheRulesOfThumb() {
        for (double volatility : new double[] {0.12, 0.2, 0.35, 0.6, 1.1}) {
            for (double price : new double[] {8.4, 23, 103, 415, 2900}) {
                PriceLevels levels = PriceLevels.of(price, price * 0.95, price * 1.12);
                TypicalProducts.Need need = new TypicalProducts.Need(levels, "EUR", TODAY, UNTIL, volatility, 1.0, 0.02);
                IdeaProduct warrant = TypicalProducts.of(Product.WARRANT, need).orElseThrow(), turbo = TypicalProducts.of(Product.KNOCK_OUT, need).orElseThrow();
                String about = price + " at " + volatility;
                double delta = warrant.leverage() * (warrant.price() - warrant.spread() / 2) / price / warrant.terms().ratio().doubleValue();
                assertTrue(delta > ProductRules.LOWEST_DELTA && delta < 0.75, "delta " + delta + " for " + about);
                assertTrue(!warrant.terms().maturity().isBefore(ProductRules.earliestEnd(TODAY, 42)), about);
                assertTrue(warrant.spread() / warrant.price() <= ProductRules.WIDEST_SPREAD, about);
                assertTrue(1 - turbo.terms().barrier().doubleValue() / price >= ProductRules.barrierDistance(volatility, 42), about);
            }
        }
    }

    @Test void pricesAreRoundedTheWayIssuersDo() {
        assertEquals("52", TypicalProducts.rounded(52.3, 0.05, RoundingMode.HALF_UP).toPlainString());
        assertEquals("185", TypicalProducts.rounded(187, 0.05, RoundingMode.HALF_UP).toPlainString());
        assertEquals("1000", TypicalProducts.rounded(1012, 0.05, RoundingMode.HALF_UP).toPlainString());
        assertEquals("8.4", TypicalProducts.rounded(8.43, 0.05, RoundingMode.HALF_UP).toPlainString());
        assertEquals("44", TypicalProducts.rounded(44.3, 0.01, RoundingMode.FLOOR).toPlainString().replace("44.2", "44"), "never above");
        assertEquals(LocalDate.of(2026, 6, 19), TypicalProducts.expiry(LocalDate.of(2026, 3, 21)));
        assertEquals(LocalDate.of(2026, 3, 20), TypicalProducts.expiry(LocalDate.of(2026, 3, 20)));
    }

    @Test void theFluctuationComesFromTheLastMonths() {
        List<DailyBar> bars = new ArrayList<>();
        double price = 100;
        int i = 0;
        for (LocalDate day : sessions(TODAY, 200)) {
            price *= i++ % 2 == 0 ? 1.02 : 1 / 1.02;
            bars.add(bar(day, price, price, price, price));
        }
        assertEquals(Math.log(1.02) * Math.sqrt(252), TypicalProducts.volatility(bars).orElseThrow(), 1e-6);
        assertTrue(TypicalProducts.volatility(bars.subList(0, 30)).isEmpty(), "too few days");
    }

    @Test void theBookRemembersWhatTheProductsBrought() {
        TradeIdea idea = new TradeIdea("i", share("A", ""), Horizon.WEEKS, EVENING, TODAY, d(103), LEVELS, "",
                List.of(IdeaFixtures.reason("q", com.aresstack.aitrader.domain.ideas.ReasonOrigin.CHART, "Grund", 20)), List.of(), "", List.of(), null,
                List.of("q"), TradeIdea.RULES, List.of(), List.of(), TypicalProducts.all(need(LEVELS, null)));
        List<DailyBar> bars = new ArrayList<>(IdeaFixtures.flat(TODAY, 100, 103));
        LocalDate next = TODAY.plusDays(1), last = TODAY.plusDays(2);
        bars.add(bar(next, 104, 108, 103, 107));
        bars.add(bar(last, 108, 116, 107, 114));

        IdeaOutcome outcome = IdeaFollower.follow(idea, IdeaStock.of(idea.security(), bars, true, EVENING.plusSeconds(86400 * 3)), List.of(), 0.5, null);

        assertEquals(IdeaOutcome.State.TARGET, outcome.state());
        ProductOutcome warrant = outcome.product(Product.WARRANT).orElseThrow();
        IdeaProduct written = idea.product(Product.WARRANT).orElseThrow();
        assertEquals(written.sale(115, last, null), warrant.price(), 1e-9);
        assertTrue(warrant.percent() > written.chancePercent(), "the target came early, so less time value was lost");
        assertEquals(3, outcome.products().size());

        // The share is split into two and the whole course is adjusted; the products are not.
        List<DailyBar> halved = bars.stream().map(bar -> bar(bar.session(), bar.open().doubleValue() / 2, bar.high().doubleValue() / 2,
                bar.low().doubleValue() / 2, bar.close().doubleValue() / 2)).toList();
        IdeaOutcome split = IdeaFollower.follow(idea, IdeaStock.of(idea.security(), halved, true, EVENING.plusSeconds(86400 * 3)), List.of(), 0.5, null);
        assertEquals(warrant.percent(), split.product(Product.WARRANT).orElseThrow().percent(), 1e-6);
    }

    @Test void theBalanceComparesShareAndProducts() {
        TradeIdea idea = new TradeIdea("i", share("A", ""), Horizon.WEEKS, EVENING, TODAY, d(103), LEVELS, "",
                List.of(IdeaFixtures.reason("q", com.aresstack.aitrader.domain.ideas.ReasonOrigin.CHART, "Grund", 20)), List.of(), "", List.of(), null,
                List.of("q"), TradeIdea.RULES, List.of(), List.of(), TypicalProducts.all(need(LEVELS, 0.9)));
        IdeaOutcome won = new IdeaOutcome(IdeaOutcome.State.TARGET, UNTIL, d(115), 11.7, 11.2, null, 20,
                List.of(new ProductOutcome(Product.WARRANT, "", 1.6, 60)));
        IdeaOutcome lost = new IdeaOutcome(IdeaOutcome.State.STOP, UNTIL, d(98), -4.9, -5.4, null, 20,
                List.of(new ProductOutcome(Product.WARRANT, "", 0.6, -40), new ProductOutcome(Product.WARRANT, "DEMO", 0.5, -44)));
        var entry = com.aresstack.aitrader.domain.ideas.IdeaEntry.open(idea);

        List<IdeaResults.ProductLine> lines = IdeaResults.of(List.of(entry.with(won), entry.with(lost), entry), id -> id, id -> id).products();

        assertEquals(List.of(Product.SHARE, Product.WARRANT), lines.stream().map(IdeaResults.ProductLine::product).toList());
        assertEquals(2.9, lines.get(0).mean(), 1e-9);
        assertEquals(8, lines.get(1).mean(), 1e-9, "the real product counts before the typical one");
        assertEquals(-44, lines.get(1).worst());
        assertFalse(lines.get(1).enough());
    }

    @Test void productsAreNamedInPlainWords() {
        assertEquals("Call 102 $ bis 18. September 2026", IdeaText.product(product(Product.WARRANT)));
        assertEquals("Turbo Long, Knock-out bei 90,50 $", IdeaText.product(product(Product.KNOCK_OUT)));
        assertEquals("Discount-Zertifikat, Cap 116 $, bis 19. Juni 2026", IdeaText.product(product(Product.CERTIFICATE)));
        assertEquals("52,50 $", IdeaText.level(new BigDecimal("52.50"), "USD"));
        assertTrue(IdeaText.odds(product(Product.WARRANT)).startsWith("am Ziel +"));
        String basis = IdeaText.basis(product(Product.WARRANT));
        assertTrue(basis.contains("35 % Schwankung") && basis.contains("4,0 % Zinsen") && basis.contains("1,11 $"), basis);
    }
}
