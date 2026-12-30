package com.aresstack.aitrader.domain.product;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

import static org.junit.jupiter.api.Assertions.*;

class ProductLinkTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 2);
    private static final Instrument WARRANT = instrument("DEMO-W", "Optionsschein");

    private static Instrument instrument(String id, String type) {
        return new Instrument(id, "Demo " + id, "", "EUR", "", "", null, List.of(), "", type);
    }

    private static DerivativeTerms terms(ProductType type, LocalDate valuation, LocalDate maturity) {
        return new DerivativeTerms(InstrumentRef.of(WARRANT), type, Optional.empty(), "EUR", "EUR", null, null, null, null,
                valuation, maturity, null, false, false, "", null, "Test", Instant.EPOCH);
    }

    @ParameterizedTest @ValueSource(strings = {"Aktie", "Index", "Fonds", "Anleihe", "ETF", "aktie "})
    void theseStandForThemselves(String type) {
        assertTrue(ProductKinds.itself(instrument("A", type)));
        assertFalse(ProductKinds.derived(instrument("A", type)));
    }

    @ParameterizedTest @ValueSource(strings = {"Optionsschein", "Mini-Future", "Strukturiertes Produkt", "Discount-Zertifikat", "Turbo-Optionsschein", "Aktienanleihe"})
    void theseFollowAnotherSecurity(String type) {
        assertTrue(ProductKinds.derived(instrument("A", type)));
        assertFalse(ProductKinds.itself(instrument("A", type)));
    }

    @Test void aSecurityWithoutACategoryIsNeither() {
        assertFalse(ProductKinds.itself(instrument("A", "")));
        assertFalse(ProductKinds.derived(instrument("A", "")));
    }

    @Test void theLastTradingDayCountsBeforeTheDayOfThePayout() {
        ProductLink link = ProductLink.searching(WARRANT).withTerms(terms(ProductType.CLASSIC_CALL, TODAY.plusDays(30), TODAY.plusDays(37)), Optional.empty(), Instant.EPOCH);
        assertEquals(OptionalLong.of(30), link.daysLeft(TODAY));
        assertFalse(link.endless());
        ProductLink traded = link.withTerms(link.terms().orElseThrow(), Optional.of(TODAY.plusDays(29)), Instant.EPOCH);
        assertEquals(OptionalLong.of(29), traded.daysLeft(TODAY));
        assertFalse(traded.ended(TODAY.plusDays(29)), "it is still traded on its last day");
        assertTrue(traded.ended(TODAY.plusDays(30)));
    }

    @Test void onlyKnownTermsMakeAProductEndless() {
        assertFalse(ProductLink.searching(WARRANT).endless());
        ProductLink turbo = ProductLink.searching(WARRANT).withTerms(terms(ProductType.TURBO_LONG, null, null), Optional.empty(), Instant.EPOCH);
        assertTrue(turbo.endless());
        assertEquals(OptionalLong.empty(), turbo.daysLeft(TODAY));
        assertFalse(turbo.ended(TODAY));
    }

    @Test void aProductIsOneBeforeItsUnderlyingIsFound() {
        assertTrue(ProductLink.searching(WARRANT).product());
        assertEquals(WARRANT, ProductLink.searching(WARRANT).subject());
        assertFalse(ProductLink.searching(instrument("A", "")).product());
        assertFalse(ProductLink.itself(instrument("A", "Aktie")).product());
        Instrument share = instrument("DEMO-A", "Aktie");
        assertEquals(share, ProductLink.searching(WARRANT).to(share, Optional.empty()).subject());
    }
}
