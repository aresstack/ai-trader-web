package com.aresstack.aitrader.application.briefing;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Numbers the way they are said. */
class BriefingTextTest {
    @Test void aNumberAndItsUnitStayInOneLine() {
        assertEquals("In 90_Tagen haben 3 Insider für zusammen 4,8_Mio._$ gekauft, einer hat für 484.740_€ verkauft, 14,3_% weniger als 2025.",
                BriefingText.unbroken("In 90 Tagen haben 3 Insider für zusammen 4,8 Mio. $ gekauft, einer hat für 484.740 € verkauft, 14,3 % weniger als 2025.").replace('\u00a0', '_'));
        assertEquals("1,2_Mrd._CHF, 45,10_USD und 3 Aktien", BriefingText.unbroken("1,2 Mrd. CHF, 45,10 USD und 3 Aktien").replace('\u00a0', '_'));
        assertEquals("", BriefingText.unbroken(""));
    }
}
