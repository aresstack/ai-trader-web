package com.aresstack.aitrader.application.search;

import com.aresstack.aitrader.domain.Instrument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HitKindTest {
    /** The names on the left are the ones the broker's codes are shown as, or longer ones of other sources. */
    @ParameterizedTest
    @CsvSource(textBlock = """
            Aktie, SHARE
            Index, INDEX
            Fonds, FUND
            ETF, FUND
            Anleihe, BOND
            Optionsschein, PRODUCT
            Mini-Future, PRODUCT
            Strukturiertes Produkt, PRODUCT
            Discount-Zertifikat, PRODUCT
            Indexzertifikat, PRODUCT
            Aktienanleihe, PRODUCT
            Future, OTHER
            Option, OTHER
            Bezugs-/Optionsrecht, OTHER
            Spot, OTHER
            Referenzinstrument, OTHER
            '', OTHER
            """)
    void everyKindOfTheBrokerHasItsTab(String type, HitKind expected) {
        assertEquals(expected, HitKind.of(instrument(type, List.of("XTR"))));
    }

    @Test
    void anIndexWithoutAKindIsKnownByItsVenue() {
        assertEquals(HitKind.INDEX, HitKind.of(instrument("", List.of("IX"))));
    }

    private static Instrument instrument(String type, List<String> venues) {
        return new Instrument("DEMO1", "Beispiel", "", "", "", "DEMO01", BigDecimal.ONE, venues, "", type);
    }
}
