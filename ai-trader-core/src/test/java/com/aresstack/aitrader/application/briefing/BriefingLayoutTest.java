package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.domain.Instrument;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static com.aresstack.aitrader.application.briefing.BriefingCard.*;
import static com.aresstack.aitrader.application.briefing.Samples.TODAY;
import static com.aresstack.aitrader.application.briefing.Samples.number;
import static org.junit.jupiter.api.Assertions.*;

class BriefingLayoutTest {
    @Test void everyKindOfSecurityHasItsOwnQuestions() {
        BriefingLayout layout = BriefingLayout.STANDARD;
        assertEquals(REASON, layout.visible(subject("Aktie")).getFirst());
        assertTrue(layout.visible(subject("Aktie")).containsAll(List.of(VALUATION, BUSINESS, AHEAD, OPINIONS, NEWS, POSITION, NOTES, PEERS, STRENGTHS)));
        assertFalse(layout.visible(subject("Aktie")).contains(MEMBERS));
        assertTrue(layout.visible(subject("Index")).containsAll(List.of(MEMBERS, MOVERS)));
        assertFalse(layout.visible(subject("Index")).contains(OPINIONS), "an index has no analysts");
        assertEquals(FUND, layout.visible(subject("ETF")).getFirst());
        assertEquals(PRODUCT, layout.visible(subject("Optionsschein")).getFirst());
        assertEquals("Warum bewegt er sich?", REASON.title(SecurityForm.INDEX));
    }

    @Test void aWarrantAsksAboutTheBusinessBehindIt() {
        BriefingLayout layout = BriefingLayout.STANDARD;
        Subject onShare = subject("Optionsschein").withCompany(instrument("Aktie"), Market.MAP), onIndex = subject("Optionsschein").withCompany(instrument("Index"), Market.MAP);
        assertTrue(layout.visible(onShare).containsAll(List.of(PRODUCT, REASON, VALUATION, BUSINESS, OPINIONS)));
        assertTrue(layout.visible(onIndex).containsAll(List.of(PRODUCT, REASON, AHEAD, NEWS, POSITION, NOTES)));
        for (BriefingCard card : List.of(VALUATION, BUSINESS, OPINIONS, STRENGTHS, PEERS)) assertFalse(layout.visible(onIndex).contains(card), card + ": ein Index macht kein Geschäft");
    }

    @Test void aProductNobodyKnowsTheUnderlyingOfShowsOnlyItself() {
        assertEquals(List.of(PRODUCT, POSITION, NOTES), BriefingLayout.STANDARD.visible(subject("Optionsschein")));
    }

    @Test void hidingAndMovingSurvivesStoring() {
        BriefingLayout changed = BriefingLayout.STANDARD.withShown(PEERS, false).withMoved(NOTES, REASON);
        BriefingLayout again = BriefingLayout.of(changed.orderNames(), changed.hiddenNames());
        assertEquals(changed, again);
        assertEquals(NOTES, again.visible(subject("Aktie")).getFirst());
        assertFalse(again.visible(subject("Aktie")).contains(PEERS));
        assertFalse(again.standard());
        assertTrue(again.withShown(PEERS, true).withMoved(NOTES, null).standard());
    }

    @Test void aStepJumpsOverCardsThatAreNotThere() {
        // Between news and strengths lies nothing a share does not show; between reason and valuation lie the cards of an index.
        BriefingLayout stepped = BriefingLayout.STANDARD.withStepped(REASON, 1, subject("Aktie"));
        assertEquals(List.of(VALUATION, REASON, BUSINESS), stepped.visible(subject("Aktie")).subList(0, 3));
        assertEquals(BriefingLayout.STANDARD.visible(subject("Aktie")), stepped.withStepped(REASON, -1, subject("Aktie")).visible(subject("Aktie")));
        assertSame(BriefingLayout.STANDARD, BriefingLayout.STANDARD.withStepped(REASON, -1, subject("Aktie")), "the first card cannot go up");
        assertSame(BriefingLayout.STANDARD, BriefingLayout.STANDARD.withStepped(NOTES, 1, subject("Aktie")), "the last one cannot go down");
    }

    @Test void aCardOfANewerVersionAppearsAtItsPlace() {
        BriefingLayout old = BriefingLayout.of(List.of("REASON", "NEWS", "NOTES", "GONE"), List.of("GONE"));
        assertEquals(BriefingCard.values().length, old.order().size());
        assertTrue(old.order().indexOf(VALUATION) > old.order().indexOf(REASON));
        assertTrue(old.order().indexOf(VALUATION) < old.order().indexOf(NEWS));
    }

    @Test void theKindIsReadFromTheProvidersCategory() {
        assertEquals(SecurityForm.STOCK, SecurityForm.of(instrument("Aktie")));
        assertEquals(SecurityForm.STOCK, SecurityForm.of(instrument("")));
        assertEquals(SecurityForm.INDEX, SecurityForm.of(instrument("Index")));
        assertEquals(SecurityForm.FUND, SecurityForm.of(instrument("ETF")));
        assertEquals(SecurityForm.DERIVATIVE, SecurityForm.of(instrument("Optionsschein")));
        assertEquals(SecurityForm.DERIVATIVE, SecurityForm.of(instrument("Indexzertifikat")));
        assertEquals(SecurityForm.DERIVATIVE, SecurityForm.of(instrument("Aktienanleihe")));
        assertEquals(SecurityForm.STOCK, SecurityForm.of(instrument("Genussschein")), "a piece of the company, not a product on it");
        assertEquals(SecurityForm.OTHER, SecurityForm.of(instrument("Anleihe")));
        assertEquals(SecurityForm.OTHER, SecurityForm.of(null));
    }

    private static Subject subject(String type) {
        return Subject.of(instrument(type), null, Market.MAP);
    }

    private static Instrument instrument(String type) {
        return new Instrument("DEMO-X", "Demo", "Demo", "EUR", "", "", BigDecimal.ONE, List.of("GAT"), "", type);
    }

    @Test void numbersAndDaysReadTheGermanWay() {
        assertEquals("−4,2 %", BriefingText.signed(-4.21));
        assertEquals("+23 %", BriefingText.signed(23.4));
        assertEquals("0 %", BriefingText.signed(0.01));
        assertEquals("1.234,50 €", BriefingText.price(number("1234.5"), "EUR"));
        assertEquals("0,042 $", BriefingText.price(number("0.0421"), "USD"));
        assertEquals("12,4 Mrd. $", BriefingText.money(number("12440000000"), "USD"));
        assertEquals("−350 Mio. CHF", BriefingText.money(number("-350000000"), "CHF"));
        assertEquals("1,2 Bio. $", BriefingText.money(number("1240000000000"), "USD"));
        assertEquals("28. Januar", BriefingText.day(LocalDate.of(2026, 1, 28), TODAY));
        assertEquals("28. Januar 2024", BriefingText.day(LocalDate.of(2024, 1, 28), TODAY));
        assertEquals("morgen", BriefingText.until(TODAY.plusDays(1), TODAY));
        assertEquals("in 12 Tagen", BriefingText.until(TODAY.plusDays(12), TODAY));
        assertEquals("in 3 Monaten", BriefingText.until(TODAY.plusDays(90), TODAY));
        assertEquals("heute", BriefingText.session(TODAY, TODAY));
        assertEquals("am Freitag", BriefingText.session(LocalDate.of(2026, 2, 27), TODAY));
    }
}
