package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.trading.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EventPhrasesTest {
    @Test void theUsualJumpIsToldInMoney() {
        assertEquals("Deine 25 Aktien: üblich sind danach etwa ±251 €.", EventPhrases.swing(new BigDecimal("25"), Money.eur("3640"), 6.9));
        assertEquals("Deine Aktie: üblich sind danach etwa ±8,74 €.", EventPhrases.swing(new BigDecimal("1.000"), Money.eur("145.60"), 6));
        assertEquals("Deine 0,5 Aktien: üblich sind danach etwa ±4,37 $.", EventPhrases.swing(new BigDecimal("0.5"), Money.of("72.80", "USD"), 6));
    }

    @Test void aDayIsNamedTheWayPeopleTalk() {
        LocalDate today = LocalDate.of(2027, 1, 12);
        assertEquals("heute", EventPhrases.on(today, today));
        assertEquals("morgen", EventPhrases.on(today.plusDays(1), today));
        assertEquals("gestern", EventPhrases.on(today.minusDays(1), today));
        assertEquals("am Donnerstag, 14. Januar", EventPhrases.on(today.plusDays(2), today));
        assertEquals("in diesen Tagen", EventPhrases.around(today.plusDays(3), today));
        assertEquals("um den 16. Januar", EventPhrases.around(today.plusDays(4), today));
    }
}
