package com.aresstack.aitrader.domain.finder;

import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.CertificateTerms;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ProductNamesTest {
    private static final LocalDate END = LocalDate.parse("2026-09-18");
    private static final CertificateTerms MORE = CertificateTerms.NONE.withBonusLevel(n("130")).withFactor(n("5")).withParticipation(n("1.2"));

    @Test
    void aNameSaysWhatTellsTheProductFromTheNextOne() {
        assertEquals("Call 120 USD bis 18.09.26", name(ProductType.CLASSIC_CALL, "120", null, null, END, CertificateTerms.NONE));
        assertEquals("Put 1.250,50 USD bis 18.09.26", name(ProductType.CLASSIC_PUT, "1250.5", null, null, END, CertificateTerms.NONE));
        assertEquals("Discount-Call 100–110 USD bis 18.09.26", name(ProductType.DISCOUNT_CALL, "100", "110", null, END, CertificateTerms.NONE));
        assertEquals("Turbo Long, K.-o. 88,50 USD, endlos", name(ProductType.TURBO_LONG, "87.1", null, "88.5", null, CertificateTerms.NONE));
        assertEquals("Faktor 5 Long", name(ProductType.FACTOR_LONG, null, null, null, null, MORE));
        assertEquals("Discount, Obergrenze 95 USD, bis 18.09.26", name(ProductType.DISCOUNT_CERTIFICATE, null, "95", null, END, CertificateTerms.NONE));
        assertEquals("Bonus 130, Barriere 80 USD, bis 18.09.26", name(ProductType.BONUS_CERTIFICATE, null, null, "80", END, MORE));
        assertEquals("Capped Bonus 130, Barriere 80 USD, bis 18.09.26", name(ProductType.BONUS_CERTIFICATE, null, "130", "80", END, MORE));
        assertEquals("Outperformance 120 %, ab 100 USD, bis 18.09.26", name(ProductType.OUTPERFORMANCE_CERTIFICATE, "100", null, null, END, MORE));
        assertEquals("Sprint 90–100 USD bis 18.09.26", name(ProductType.RANGE_CERTIFICATE, "90", "100", null, END, CertificateTerms.NONE));
    }

    @Test
    void aLevelOfAnIndexHasNoCurrency() {
        assertEquals("Call 10.250 bis 18.09.26", ProductNames.of(terms(ProductType.CLASSIC_CALL, "10250", null, null, END, CertificateTerms.NONE), ""));
        assertEquals("Discount-Call 9.250–10.000 bis 18.09.26", ProductNames.of(terms(ProductType.DISCOUNT_CALL, "9250", "10000", null, END, CertificateTerms.NONE), ""));
    }

    @Test
    void inAListTheKindIsSaidOnceAndTheCurrencyNotAtAll() {
        assertEquals("Call 120 bis 18.09.26", brief(ProductType.CLASSIC_CALL, "120", null, null, END, CertificateTerms.NONE).whole());
        assertEquals(new ProductNames.Brief("Discount-Call", "100–110 bis 18.09.26"), brief(ProductType.DISCOUNT_CALL, "100", "110", null, END, CertificateTerms.NONE));
        assertEquals("Turbo Long K.-o. 88,50", brief(ProductType.TURBO_LONG, "87.1", null, "88.5", null, CertificateTerms.NONE).whole());
        assertEquals("Turbo Short K.-o. 140, bis 18.09.26", brief(ProductType.TURBO_SHORT, "140", null, "140", END, CertificateTerms.NONE).whole());
        assertEquals("Faktor 5 Long", brief(ProductType.FACTOR_LONG, null, null, null, null, MORE).whole());
        assertEquals("Discount 95 bis 18.09.26", brief(ProductType.DISCOUNT_CERTIFICATE, null, "95", null, END, CertificateTerms.NONE).whole());
        assertEquals("Capped Bonus 130, Barriere 80, bis 18.09.26", brief(ProductType.BONUS_CERTIFICATE, null, "130", "80", END, MORE).whole());
    }

    @Test void whereThereIsLittleRoomOnlyTheLastDayIsWrittenShorter() {
        assertEquals("Discount 95 09/26", ProductNames.shorter("Discount 95 bis 18.09.26"));
        assertEquals("Capped Bonus 130, Barriere 80, 09/26", ProductNames.shorter("Capped Bonus 130, Barriere 80, bis 18.09.26"));
        assertEquals("Faktor 4 Long", ProductNames.shorter("Faktor 4 Long"));
    }

    @ParameterizedTest
    @EnumSource(ProductType.class)
    void missingTermsLeaveNoGapInTheName(ProductType type) {
        for (String name : new String[] {name(type, null, null, null, null, CertificateTerms.NONE), brief(type, null, null, null, null, CertificateTerms.NONE).whole()}) {
            assertFalse(name.isBlank() || name.contains("null") || name.contains("  ") || name.endsWith(",") || name.contains(", ,"), type + ": " + name);
        }
    }

    private static ProductNames.Brief brief(ProductType type, String strike, String cap, String barrier, LocalDate end, CertificateTerms more) {
        return ProductNames.brief(terms(type, strike, cap, barrier, end, more));
    }

    private static String name(ProductType type, String strike, String cap, String barrier, LocalDate end, CertificateTerms more) {
        return ProductNames.of(terms(type, strike, cap, barrier, end, more));
    }

    private static DerivativeTerms terms(ProductType type, String strike, String cap, String barrier, LocalDate end, CertificateTerms more) {
        return new DerivativeTerms(InstrumentRef.ofWkn("DEMO01", "Demo-Papier"), type, Optional.empty(), "USD", "EUR", n(strike), n(cap), n(barrier), n("0.1"), end, end, null,
                false, false, "Demo Emittent", Set.of(), "Test", null, more);
    }

    private static BigDecimal n(String value) {
        return value == null ? null : new BigDecimal(value);
    }
}
