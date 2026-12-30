package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.derivative.DerivativeFixtures;
import com.aresstack.aitrader.analysis.derivative.DerivativeModule;
import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.volatility.ExpectedVolatility;
import com.aresstack.aitrader.application.volatility.VolatilityPicture;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile.Span;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What is said about the price of warrants after a fall. The share stands at 100 and usually fluctuates by 30 % a year. */
class DearnessTest {
    private static final Instrument SHARE = Falls.fall("Halden Micro", -8).stock().instrument();
    private static final LocalDate TODAY = LocalDate.ofInstant(TradingFixtures.NOW, java.time.ZoneOffset.UTC);
    /** Twelve weeks later the share is to stand at 108. */
    private static final Expectation HOPE = new Expectation(Expectation.View.RISES, new BigDecimal("108"), 84, Money.eur("1000"), Money.eur("300"), new BigDecimal("95"));

    private final DerivativeAnalysis valuation = DerivativeModule.create(TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock()), null);

    private static VolatilityPicture picture(double expected) {
        return picture(expected, false, false);
    }

    private static VolatilityPicture picture(double expected, boolean loading, boolean searching) {
        VolatilityProfile past = new VolatilityProfile(SHARE.isin(), TODAY, List.of(new Span(20, 0.33, 0.24, 0.30, 0.35, 0.8, 200)));
        return new VolatilityPicture(SHARE, SHARE, Optional.of(past), List.of(), Optional.of(new ExpectedVolatility(ExpectedVolatility.Basis.WARRANTS, expected, 30, 12, 4, "", TradingFixtures.NOW)),
                List.of(), Optional.empty(), OptionalDouble.of(100), "EUR", loading, searching);
    }

    /** A search that found this one. */
    private FittingProducts.Result found(ProductFamily family, DerivativeTerms terms, String bid, String ask) {
        ProductAnswer answer = valuation.answer(terms, new BigDecimal(bid), new BigDecimal(ask), DerivativeFixtures.inputs(), HOPE, new ArrayList<>()).orElseThrow();
        return new FittingProducts.Result(FittingProducts.Request.of(SHARE, HOPE), FittingProducts.State.DONE, HOPE, Map.of(family, List.of(new FittingProduct(family, answer, List.of(), ""))),
                null, List.of(), DerivativeFixtures.inputs(), "EUR", 1, 1, "", TradingFixtures.NOW);
    }

    /** At the money, with 280 days to go and a price that counts on 45 % a year. */
    private FittingProducts.Result dearCall() {
        return found(ProductFamily.WARRANT, DerivativeFixtures.classicCall("DEAR", "100", TODAY.plusDays(280)), "1.55", "1.57");
    }

    @Test void afterAFallWarrantsAreOftenDearAndThatIsSaidWithItsFigures() {
        Dearness dear = Dearness.of(picture(0.45), null, valuation).orElseThrow();
        assertEquals("Optionsscheine sind gerade teuer.", dear.headline());
        assertTrue(dear.reason().contains("45 %") && dear.reason().contains("30 %"), dear.reason());
        assertTrue(dear.reason().contains("Knock-outs"), "what depends less on it");
        assertEquals("", dear.meaning(), "without a warrant there is nothing to work out");
    }

    @Test void whatIsUsualNeedsNoWords() {
        assertEquals(Optional.empty(), Dearness.of(picture(0.31), dearCall(), valuation));
        assertEquals(Optional.empty(), Dearness.of(null, dearCall(), valuation), "nothing is known yet");
        assertEquals(Optional.empty(), Dearness.of(picture(0.45, false, true), dearCall(), valuation), "the first few prices say little");
        assertEquals(Optional.empty(), Dearness.of(picture(0.45, true, false), dearCall(), valuation));
        Dearness cheap = Dearness.of(picture(0.25), dearCall(), valuation).orElseThrow();
        assertEquals("Optionsscheine sind gerade günstig.", cheap.headline());
        assertFalse(cheap.reason().contains("Knock-outs"));
        assertNull(cheap.quiet());
    }

    @Test void aReachedTargetMayStillBeALossOnceTheShareHasCalmedDown() {
        Dearness dear = Dearness.of(picture(0.45), dearCall(), valuation).orElseThrow();
        // By hand: with 196 days left the call is worth 1.80 at 45 % and 1.45 at 33 %. Bought at 1.57, sold a cent below its value.
        assertEquals(13.9, dear.quiet().hoped(), 0.3);
        assertEquals(-8.2, dear.quiet().left(), 0.3);
        assertTrue(dear.meaning().matches("Wird die Aktie ruhiger, sind es am Ziel statt \\+1[34],\\d % nur noch −8,\\d %\\."), dear.meaning());
        assertTrue(dear.basis().contains("mit 33 % statt mit 45 % erwarteter Schwankung"), dear.basis());
    }

    @Test void aWarrantWithACapHardlyLosesByIt() {
        FittingProducts.Result capped = found(ProductFamily.DISCOUNT_WARRANT, DerivativeFixtures.discountCall("CAP", "90", "110", TODAY.plusDays(109)), "0.94", "0.96");
        Dearness dear = Dearness.of(picture(0.45), capped, valuation).orElseThrow();
        assertEquals("Optionsscheine sind gerade teuer.", dear.headline());
        assertNull(dear.quiet());
        assertEquals("", dear.basis());
    }
}
