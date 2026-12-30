package com.aresstack.aitrader.adapter.comdirect;

import com.microsoft.playwright.PlaywrightException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** After a login that did not come about the user reads why, never the browser library's own lines. */
class LoginTroubleTest {
    @Test void aClosedWindowAMissingBrowserAndADeadLineAreToldApart() {
        assertEquals("Das Browserfenster wurde geschlossen, bevor die Anmeldung fertig war.",
                said("Error { message='Target page, context or browser has been closed'"));
        assertEquals("Google Chrome wurde nicht gefunden. Einen anderen Browser wählst du in den Einstellungen unter „Anmeldung“.",
                said("Chromium distribution 'chrome' is not found at /opt/google/chrome/chrome"));
        assertEquals("comdirect ist nicht erreichbar (Adresse nicht gefunden, vielleicht besteht keine Internetverbindung).",
                said("net::ERR_NAME_NOT_RESOLVED at https://www.example.org/login"));
        assertEquals("comdirect ist nicht erreichbar (keine Antwort in der erlaubten Zeit).", said("Timeout 30000ms exceeded."));
        assertEquals("Die Anmeldung wurde nicht zu Ende geführt.", said("Timeout " + LoginTrouble.PATIENCE + "ms exceeded."));
    }

    @Test void whatIsNotKnownStillSaysWhatHelpsAndHidesTheRest() {
        String said = said("something new at https://www.example.org/login?ID=4711");
        assertTrue(said.startsWith("Die Anmeldung hat in Google Chrome nicht geklappt."), said);
        assertFalse(said.contains("4711"), said);
        assertTrue(LoginTrouble.withoutWindow().getMessage().contains("„Anmeldung“"));
    }

    private static String said(String text) {
        return LoginTrouble.of("Google Chrome", new PlaywrightException(text)).getMessage();
    }
}
