package com.aresstack.aitrader.application.trading.marketdata;

import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.marketdata.LinearProduct;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LinearProductTest {
    private static DerivativeTerms terms(ProductType type, String strike, String cap, String barrier, String ratio, boolean adjusted) {
        return new DerivativeTerms(new InstrumentRef("TEST-P", "TESTP1", "", "Test Produkt"), type, Optional.of(new UnderlyingId("TEST-UL")),
                "EUR", "EUR", n(strike), n(cap), n(barrier), n(ratio), null, null, Money.eur("0.001"), false, adjusted, "Test Emittent",
                Set.of(), "Test", FakeData.NOW);
    }

    private static BigDecimal n(String value) {
        return value == null ? null : new BigDecimal(value);
    }

    @Test void plainCertificateQualifiesButStaysUnverified() {
        for (ProductType type : new ProductType[]{ProductType.OTHER_CERTIFICATE, ProductType.INDEX_CERTIFICATE}) {
            LinearProduct.Qualification result = LinearProduct.fromTerms(terms(type, null, null, null, "0.01", false));
            assertTrue(result.product().isPresent());
            assertFalse(result.product().get().verified());
            assertFalse(result.product().get().approximate());
        }
    }

    @Test void warrantsDiscountAndCappedProductsNeverQualify() {
        assertTrue(LinearProduct.fromTerms(terms(ProductType.CLASSIC_CALL, "100", null, null, "0.1", false)).product().isEmpty());
        assertTrue(LinearProduct.fromTerms(terms(ProductType.DISCOUNT_CALL, "90", "110", null, "0.1", false)).product().isEmpty());
        assertTrue(LinearProduct.fromTerms(terms(ProductType.OTHER_CERTIFICATE, null, "110", null, "0.1", false)).product().isEmpty());
        assertTrue(LinearProduct.fromTerms(terms(ProductType.OTHER_CERTIFICATE, null, null, "80", "0.1", false)).product().isEmpty());
        assertTrue(LinearProduct.fromTerms(terms(ProductType.UNKNOWN, null, null, null, "0.1", false)).product().isEmpty());
    }

    @Test void adjustedOrRatiolessTermsAreRefusedWithAReason() {
        assertEquals("Bezugsverhältnis unbekannt.", LinearProduct.fromTerms(terms(ProductType.OTHER_CERTIFICATE, null, null, null, null, false)).reason());
        assertTrue(LinearProduct.fromTerms(terms(ProductType.OTHER_CERTIFICATE, null, null, null, "0.1", true)).product().isEmpty());
    }

    @Test void turboLongIsAnApproximationWithItsStrikeAsOffset() {
        LinearProduct turbo = LinearProduct.fromTerms(terms(ProductType.TURBO_LONG, "90", null, "90", "0.1", false)).product().orElseThrow();
        assertTrue(turbo.approximate());
        assertEquals(0, turbo.offset().compareTo(new BigDecimal("90")));
    }
}
