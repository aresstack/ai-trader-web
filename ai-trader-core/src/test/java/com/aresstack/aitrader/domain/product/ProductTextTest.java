package com.aresstack.aitrader.domain.product;

import com.aresstack.aitrader.domain.product.ProductSituation.Prices;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import static com.aresstack.aitrader.domain.product.SimpleProducts.*;
import static org.junit.jupiter.api.Assertions.*;

class ProductTextTest {
    private static String told(ProductType type, String strike, String cap, String barrier, Integer days, Holding holding) {
        return ProductText.sentence(situation(terms(type, strike, cap, barrier, days), days, holding));
    }

    @Test void aWarrantNeedsTimeAndMovement() {
        assertEquals("Kaufst du jetzt, muss die Aktie bis 10. Juni 5,1 % steigen, damit du im Plus bist. Jeder Tag ohne Bewegung kostet etwa 1 % vom Wert.",
                told(ProductType.CLASSIC_CALL, "100", null, null, 100, null));
        assertEquals("Die Aktie muss bis 10. Juni noch 4 % steigen, damit du im Plus bist. Jeder Tag ohne Bewegung kostet dich etwa 5,00 €.",
                told(ProductType.CLASSIC_CALL, "100", null, null, 100, pieces(1000, "0.40")));
        assertEquals("Die Aktie muss bis 10. Juni noch 4 % fallen, damit du im Plus bist. Jeder Tag ohne Bewegung kostet dich etwa 5,00 €.",
                told(ProductType.CLASSIC_PUT, "100", null, null, 100, pieces(1000, "0.40")));
    }

    @Test void whoIsAheadIsToldHowFarItMayGoWrong() {
        assertEquals("Die Aktie darf bis 10. Juni noch 2 % fallen, ohne dass du Verlust machst. Jeder Tag ohne Bewegung kostet dich etwa 5,00 €.",
                told(ProductType.DISCOUNT_CALL, "90", "105", null, 100, pieces(1000, "0.80")));
        assertEquals("Die Aktie darf bis 10. Juni nicht fallen, sonst machst du Verlust. Jeder Tag ohne Bewegung kostet dich etwa 5,00 €.",
                told(ProductType.CLASSIC_CALL, "90", null, null, 100, pieces(1000, "1.00")));
    }

    @Test void aKnockOutTellsWhereItEnds() {
        assertEquals("Steigt die Aktie um 1 %, steigt der Schein um etwa 10 %. Fällt die Aktie um 10 % auf 90,00 €, ist der Schein wertlos.",
                told(ProductType.TURBO_LONG, "90", null, "90", null, null));
        assertEquals("Steigt die Aktie um 1 %, fällt der Schein um etwa 10 %. Steigt die Aktie um 10 % auf 110,00 €, ist der Schein wertlos.",
                told(ProductType.TURBO_SHORT, "110", null, "110", null, null));
        assertEquals("Die Aktie darf noch 2 % fallen, ohne dass du Verlust machst. Fällt die Aktie um 9 % auf 91,00 €, endet der Schein und zahlt nur noch einen Rest.",
                told(ProductType.TURBO_LONG, "90", null, "91", null, pieces(100, "0.79")), "strike and barrier of a mini future differ");
        assertEquals("Die Aktie hat die Barriere bei 101,00 € erreicht, der Schein ist verfallen.", told(ProductType.TURBO_LONG, "90", null, "101", null, null));
    }

    @Test void whoPaidMoreThanItCanEverPayIsTold() {
        assertEquals("Der Schein zahlt am 10. Juni höchstens 1,50 €, du hast 1,70 € bezahlt. Jeder Tag ohne Bewegung kostet dich etwa 0,50 €.",
                told(ProductType.DISCOUNT_CALL, "90", "105", null, 100, pieces(100, "1.70")));
    }

    @Test void aBonusIsLostAtItsBarrier() {
        assertTrue(told(ProductType.BONUS_CERTIFICATE, "80", null, "65", 100, null).endsWith("Fällt die Aktie vorher um 35 % auf 65,00 €, entfällt der Bonus."));
    }

    @Test void theLastDaysAreNamedToo() {
        assertEquals("Der Schein ist am 1. März ausgelaufen.", told(ProductType.CLASSIC_CALL, "100", null, null, -1, null));
        DerivativeTerms terms = terms(ProductType.CLASSIC_CALL, "110", null, null, 30);
        ProductLink link = ProductLink.searching(PRODUCT).withTerms(terms, Optional.empty(), Instant.EPOCH).to(SHARE, Optional.empty());
        assertEquals("Der Schein läuft noch 30 Tage. Die Aktie steht 9,1 % unter dem Basispreis.",
                ProductText.sentence(new ProductSituation(link, null, new Prices(null, null, new BigDecimal("100"), null), null, "Kein Kurs.", TODAY)));
    }

    @Test void whoseItIs() {
        assertEquals("des Scheins", ProductText.possessive("der Schein"));
        assertEquals("des Zertifikats", ProductText.possessive("das Zertifikat"));
        assertEquals("der Aktie", ProductText.possessive("die Aktie"));
        assertEquals("des Index", ProductText.possessive("der Index"));
        assertEquals("des Fonds", ProductText.possessive("der Fonds"));
        assertEquals("des Basiswerts", ProductText.possessive("der Basiswert"));
    }

    @Test void whatIfIsOneSentenceToo() {
        ProductSituation call = situation(terms(ProductType.CLASSIC_CALL, "100", null, null, 100), 100, null);
        assertEquals("Aktie bei 110,00 € am 21. April: Der Schein ist dann etwa 1,24 € wert.", ProductText.whatIf(call, new BigDecimal("110"), TODAY.plusDays(50)).orElseThrow());
        assertEquals("Aktie bei 90,00 € heute: Der Schein ist dann etwa 0,49 € wert.", ProductText.whatIf(call, new BigDecimal("90"), TODAY).orElseThrow());
    }

    @Test void thePriceOfAnOrderIsSaidInPricesOfTheShare() {
        ProductSituation call = situation(terms(ProductType.CLASSIC_CALL, "100", null, null, 100), 100, null);
        assertEquals("Der Schein kostet etwa 1,51 €, wenn die Aktie heute bei 110,00 € steht.", ProductText.order(call, true, new BigDecimal("1.51"), null));
        assertEquals("Der Schein bringt etwa 1,49 €, wenn die Aktie heute bei 110,00 € steht. Am 21. April müsste sie dafür bei 112,50 € stehen.",
                ProductText.order(call, false, new BigDecimal("1.49"), TODAY.plusDays(50)));
        // Whoever wants to buy has to do it before the last day, a sale is paid out on it.
        assertEquals("Der Schein kostet etwa 1,51 €, wenn die Aktie heute bei 110,00 € steht. Am 9. Juni müsste sie dafür bei 114,95 € stehen.",
                ProductText.order(call, true, new BigDecimal("1.51"), TODAY.plusDays(300)));
        assertEquals("Der Schein bringt etwa 1,49 €, wenn die Aktie heute bei 110,00 € steht. Am 10. Juni müsste sie dafür bei 114,90 € stehen.",
                ProductText.order(call, false, new BigDecimal("1.49"), TODAY.plusDays(300)));
        assertEquals("Der Schein kostet heute bei jedem Kurs der Aktie mehr.", ProductText.order(call, true, new BigDecimal("0.20"), null));
        ProductSituation capped = situation(terms(ProductType.DISCOUNT_CALL, "100", "110", null, 100), 100, null);
        assertEquals("Der Schein bringt heute bei keinem Kurs der Aktie so viel.", ProductText.order(capped, false, new BigDecimal("3.00"), null));
        // Time costs a knock-out nothing here, so there is no second price to name.
        ProductSituation turbo = situation(terms(ProductType.TURBO_LONG, "90", null, "90", null), null, null);
        assertEquals("Der Schein kostet etwa 0,51 €, wenn die Aktie heute bei 95,00 € steht.", ProductText.order(turbo, true, new BigDecimal("0.51"), TODAY.plusDays(30)));
    }
}
