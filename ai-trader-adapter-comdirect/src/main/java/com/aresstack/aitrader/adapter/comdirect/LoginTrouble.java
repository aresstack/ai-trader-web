package com.aresstack.aitrader.adapter.comdirect;

import com.aresstack.aitrader.adapter.comdirect.informer.BrowserTrouble;
import com.microsoft.playwright.PlaywrightException;

import java.util.Locale;

/** Why the login did not come about, with what helps, in the user's words. */
final class LoginTrouble {
    private static final System.Logger LOG = System.getLogger(LoginTrouble.class.getName());

    /** How long the user may take for the login, in milliseconds. */
    static final int PATIENCE = 600_000;

    private LoginTrouble() {
    }

    /** @param browser the name the user knows it by */
    static IllegalStateException of(String browser, PlaywrightException failure) {
        LOG.log(System.Logger.Level.INFO, "Login failed in the browser: {0}", BrowserTrouble.shortly(failure));
        return new IllegalStateException(explain(browser, failure), failure);
    }

    /** The bank wanted something that can only be given in a window. */
    static IllegalStateException withoutWindow() {
        return new IllegalStateException("Ohne Browserfenster hat die Anmeldung nicht geklappt. Schalte das in den Einstellungen unter „Anmeldung“ aus, "
                + "dann meldest du dich im sichtbaren Fenster an.");
    }

    private static String explain(String browser, PlaywrightException failure) {
        String text = failure.getMessage() == null ? "" : failure.getMessage().toLowerCase(Locale.ROOT);
        if (BrowserTrouble.missing(failure)) {
            return browser + " wurde nicht gefunden. Einen anderen Browser wählst du in den Einstellungen unter „Anmeldung“.";
        }
        if (text.contains("has been closed") || text.contains("target closed") || text.contains("browser closed")) {
            return "Das Browserfenster wurde geschlossen, bevor die Anmeldung fertig war.";
        }
        if (text.contains("timeout " + PATIENCE)) return "Die Anmeldung wurde nicht zu Ende geführt.";
        return BrowserTrouble.unreached(failure).orElse("Die Anmeldung hat in " + browser + " nicht geklappt. Versuch es noch einmal oder wähle "
                + "in den Einstellungen unter „Anmeldung“ einen anderen Browser.");
    }
}
