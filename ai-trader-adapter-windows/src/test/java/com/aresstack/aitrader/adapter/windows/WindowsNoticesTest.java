package com.aresstack.aitrader.adapter.windows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WindowsNoticesTest {
    @Test void aLongTextIsCutBetweenTwoWords() {
        assertEquals("Demo Industrie AG", WindowsNotices.cut("  Demo Industrie AG ", 63));
        assertEquals("Demo Industrie AG ist…", WindowsNotices.cut("Demo Industrie AG ist unter 98,50 gefallen", 26));
        assertTrue(WindowsNotices.cut("x".repeat(400), 250).length() <= 250);
    }

    @Test @DisabledOnOs(OS.WINDOWS) void elsewhereThereAreNoneAndTheReasonIsSaid() {
        SystemNotices notices = WindowsNotices.detect("AiTrader", new IconPictures(Map.of()));
        assertFalse(notices.available());
        assertEquals("Nur unter Windows möglich.", notices.unavailableReason());
        assertDoesNotThrow(() -> {
            notices.show("Demo", "über 50", () -> { });
            notices.close();
        });
    }
}
