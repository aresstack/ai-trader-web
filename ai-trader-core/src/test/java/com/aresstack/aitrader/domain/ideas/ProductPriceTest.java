package com.aresstack.aitrader.domain.ideas;

import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.ideas.TypicalProducts;
import com.aresstack.aitrader.domain.statistics.VolatilityComparison.Level;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;
import com.aresstack.aitrader.domain.trader.TraderProfile.Product;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static com.aresstack.aitrader.application.ideas.IdeaFixtures.TODAY;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.issued;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.usually;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Dear and cheap products: the fluctuation in their price against the one of the share, and what is left when it calms down. */
class ProductPriceTest {
    private static final PriceLevels LEVELS = PriceLevels.of(103, 98, 115);
    private static final LocalDate UNTIL = TODAY.plusDays(42);

    /** A product whose price contains so much fluctuation. */
    private static IdeaProduct product(Product kind, double fluctuation) {
        return issued(kind, new TypicalProducts.Need(LEVELS, "USD", TODAY, UNTIL, fluctuation, 0.9, 0.04), "DEMO01");
    }

    private static ProductPrice price(IdeaProduct product) {
        return ProductPrice.of(product, LEVELS, usually(0.30)).orElseThrow();
    }

    @Test void aWarrantBoughtInExcitementLosesWhenTheShareCalmsDown() {
        IdeaProduct warrant = product(Product.WARRANT, 0.50);
        ProductPrice price = price(warrant);

        assertEquals(Level.DEAR, price.level());
        assertEquals(warrant.chancePercent(), price.hoped(), 1e-9);
        // The same warrant, sold at the target on the last day of the idea at a price that contains 33 %, the usual 30 % and a little.
        IdeaProduct calm = new IdeaProduct(Product.WARRANT, warrant.terms(), 0.9, 0.33, 0.04, UNTIL, 115, 1, 0, UNTIL, 0, 0);
        IdeaProduct excited = new IdeaProduct(Product.WARRANT, warrant.terms(), 0.9, 0.50, 0.04, UNTIL, 115, 1, 0, UNTIL, 0, 0);
        assertEquals(excited.shift(115, UNTIL, 0.33), -calm.shift(115, UNTIL, 0.50), 1e-9);
        assertEquals(price.hoped() + excited.shift(115, UNTIL, 0.33) / warrant.price() * 100, price.calm(), 1e-9);
        assertTrue(price.calm() < price.hoped() - 10, price.toString());
        assertTrue(price.fades());
        assertEquals("teuer bewertet", IdeaText.level(price));
        assertEquals("Wird die Aktie ruhiger, sind es am Ziel statt " + IdeaText.whole(price.hoped()) + " nur noch " + IdeaText.whole(price.calm()) + ".", IdeaText.calm(price));
        assertTrue(IdeaText.basis(price).startsWith("Im Preis stecken 50 % Schwankung im Jahr. In den letzten zwölf Monaten waren es meist 30 %"), IdeaText.basis(price));
        assertTrue(IdeaText.basis(price).contains("mit 33 % statt 50 % erwarteter Schwankung"), IdeaText.basis(price));
    }

    /** What is quiet already cannot calm down: there only the market expects more than there is. */
    @Test void aQuietShareIsNotSaidToCalmDown() {
        VolatilityProfile past = usually(0.30);
        VolatilityProfile quiet = new VolatilityProfile(past.isin(), past.asOf(), past.spans().stream().map(span -> new VolatilityProfile.Span(span.sessions(), 0.18, span.calm(),
                span.usual(), span.wild(), 0.05, span.compared())).toList());
        ProductPrice price = ProductPrice.of(product(Product.WARRANT, 0.50), LEVELS, quiet).orElseThrow();

        assertTrue(price.fades());
        assertTrue(IdeaText.calm(price).startsWith("Erwartet der Markt wieder die übliche Schwankung, sind es am Ziel statt +"), IdeaText.calm(price));
        assertFalse(IdeaText.basis(price).contains("Nach einem Rückgang"));
    }

    @Test void aCheapOrUsualWarrantNeedsNoWarning() {
        ProductPrice cheap = price(product(Product.WARRANT, 0.25)), usual = price(product(Product.WARRANT, 0.34));

        assertEquals(Level.CHEAP, cheap.level());
        assertTrue(cheap.calm() > cheap.hoped(), "it gains once the usual is expected again");
        assertEquals(Level.USUAL, usual.level());
        for (ProductPrice price : new ProductPrice[] {cheap, usual}) {
            assertFalse(price.fades());
            assertEquals("", IdeaText.calm(price));
            assertFalse(IdeaText.basis(price).contains("Gerechnet ist"));
        }
    }

    /** Whoever buys a discount certificate sells fluctuation: much of it in the price makes the certificate cheap. */
    @Test void withADiscountCertificateItIsTheOtherWayRound() {
        assertEquals(Level.CHEAP, price(product(Product.CERTIFICATE, 0.50)).level());
        assertEquals(Level.DEAR, price(product(Product.CERTIFICATE, 0.22)).level());
    }

    @Test void aPriceThatHangsOnNoFluctuationIsNotJudged() {
        assertTrue(ProductPrice.of(product(Product.KNOCK_OUT, 0.50), LEVELS, usually(0.30)).isEmpty());
        TypicalProducts.Need need = new TypicalProducts.Need(LEVELS, "USD", TODAY, UNTIL, 0.50, 0.9, 0.04);
        assertTrue(ProductPrice.of(TypicalProducts.of(Product.WARRANT, need).orElseThrow(), LEVELS, usually(0.30)).isEmpty(), "nobody asks a price for the typical one");
        assertEquals(0, product(Product.KNOCK_OUT, 0.50).shift(115, UNTIL, 0.33));
        assertEquals(0, product(Product.WARRANT, 0.50).shift(115, product(Product.WARRANT, 0.50).terms().maturity(), 0.33), "on the last day only the payout counts");
    }
}
