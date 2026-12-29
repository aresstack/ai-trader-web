package com.aresstack.aitrader.application.advisors;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdvisorAttachmentTest {
    private static final AdvisorAttachment PATTERN = new AdvisorAttachment("Chartmuster", "Doppelboden",
            "Fenster chart-3 (Chart) · SAP SE\nDoppelboden · bestätigt · 82% Übereinstimmung\nMuster-Id double_bottom:12:57");

    @Test void aMessageCarriesItsAttachmentsAsTextAndGivesThemBack() {
        AdvisorAttachment window = new AdvisorAttachment("Fenster", "Chart SAP SE", "Fenster chart-3");
        String text = AdvisorAttachment.compose("Was bedeutet das?", List.of(PATTERN, window));
        assertTrue(text.startsWith("Was bedeutet das?\n\n⟦Anhang · Chartmuster: Doppelboden⟧\nFenster chart-3"), text);
        AdvisorAttachment.Message read = AdvisorAttachment.parse(text);
        assertEquals("Was bedeutet das?", read.text());
        assertEquals(List.of(PATTERN, window), read.attachments());
    }

    @Test void anAttachmentAloneIsAMessage() {
        String text = AdvisorAttachment.compose("  ", List.of(PATTERN));
        assertTrue(text.startsWith("⟦Anhang"));
        AdvisorAttachment.Message read = AdvisorAttachment.parse(text);
        assertEquals("", read.text());
        assertEquals(List.of(PATTERN), read.attachments());
        // It can be kept as a message of the desk.
        new AdvisorMessage(1, Advisor.TRADE, AdvisorMessage.Speaker.USER, text, java.time.Instant.EPOCH);
    }

    @Test void plainTextStaysAsItIs() {
        AdvisorAttachment.Message read = AdvisorAttachment.parse("Wie steht der DAX? ⟦Anhang · ohne Ende");
        assertEquals("Wie steht der DAX? ⟦Anhang · ohne Ende", read.text());
        assertTrue(read.attachments().isEmpty());
        assertEquals("", AdvisorAttachment.parse(null).text());
    }

    @Test void namesCannotBreakTheBlock() {
        AdvisorAttachment odd = new AdvisorAttachment("Nach: richt", "Zeile\n⟧ zwei", "Text ⟦/Anhang⟧ weiter");
        AdvisorAttachment.Message read = AdvisorAttachment.parse(AdvisorAttachment.compose("Frage", List.of(odd)));
        assertEquals("Frage", read.text());
        assertEquals(List.of(odd), read.attachments());
    }

    @Test void theBriefExplainsAttachments() {
        Advisor advisor = Advisor.staff().get(0);
        assertTrue(AdvisorBrief.of(advisor, LocalDate.of(2026, 12, 29), false).contains("⟦/Anhang⟧"));
        assertTrue(AdvisorBrief.of(advisor, LocalDate.of(2026, 12, 29), true).contains("view_point ein, wenn du darüber sprichst"));
    }
}
