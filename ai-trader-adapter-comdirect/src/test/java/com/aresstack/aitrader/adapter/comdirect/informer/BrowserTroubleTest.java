package com.aresstack.aitrader.adapter.comdirect.informer;

import com.microsoft.playwright.PlaywrightException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The user reads why the browser gave nothing, never the library's own lines with an address in them. */
class BrowserTroubleTest {
    @Test void theBrowserTheUserChoseIsNamed() {
        String said = BrowserTrouble.start("Microsoft Edge", new PlaywrightException("""
                Error {
                  message='Chromium distribution 'msedge' is not found at /opt/microsoft/msedge/msedge
                Run "mvn exec:java -e -D exec.mainClass=com.microsoft.playwright.CLI"
                """)).getMessage();
        assertTrue(said.startsWith("Microsoft Edge wurde nicht gefunden, "), said);
        assertFalse(said.contains("Error"), said);
        assertTrue(BrowserTrouble.start("Google Chrome", new PlaywrightException("Target closed")).getMessage().startsWith("Google Chrome ließ sich nicht starten, "));
    }

    @Test void anUnreachablePageNamesTheCauseButNotTheAddress() {
        assertEquals("comdirect ist nicht erreichbar (Adresse nicht gefunden, vielleicht besteht keine Internetverbindung).",
                open("Error { message='net::ERR_NAME_NOT_RESOLVED at https://www.example.org/inf?ID=4711"));
        assertEquals("comdirect ist nicht erreichbar (keine Antwort in der erlaubten Zeit).", open("Timeout 45000ms exceeded."));
        assertEquals("comdirect ist nicht erreichbar (die Verbindung brach ab).", open("net::ERR_CONNECTION_RESET at https://www.example.org/"));
        assertEquals("comdirect ist nicht erreichbar.", open("something new at https://www.example.org/inf?ID=4711"));
    }

    private static String open(String text) {
        return BrowserTrouble.open(new PlaywrightException(text)).getMessage();
    }
}
