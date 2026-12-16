package com.aresstack.aitrader.adapter.comdirect;

import com.aresstack.aitrader.application.port.LoginCredentialSource;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import java.net.URI;
import java.util.Arrays;

final class ComdirectLoginForm {
    private final LoginCredentialSource credentials;

    ComdirectLoginForm(LoginCredentialSource credentials) {
        this.credentials = credentials;
    }

    void tryAutomaticLogin(Page page) {
        if (!isLoginOrigin(page.url())) return;
        var username = page.locator("form#login input#param1Input");
        var pin = page.locator("form#login input#param3Input");
        var submit = page.locator("form#login #loginAction");
        if (!username.isVisible() || !pin.isVisible() || !submit.isVisible()) return;
        String action = page.locator("form#login").getAttribute("action");
        if (!isLoginAction(page.url(), action)) return;
        var material = credentials.load();
        if (material.isEmpty()) return;
        try (var login = material.get()) {
            if (!isLoginOrigin(page.url())) return;
            char[] password = login.copyPassword();
            try {
                username.fill(login.username());
                if (!isLoginOrigin(page.url())) return;
                pin.fill(new String(password));
                if (isLoginOrigin(page.url())) submit.click();
            } catch (PlaywrightException failure) {
                // Leave the visible browser available for manual completion; never resubmit.
            } finally { Arrays.fill(password, '\0'); }
        }
    }

    static boolean isLoginAction(String pageUrl, String action) {
        try {
            return action != null && isLoginOrigin(pageUrl)
                    && isLoginOrigin(URI.create(pageUrl).resolve(action).toString());
        } catch (IllegalArgumentException failure) {
            return false;
        }
    }

    static boolean isLoginOrigin(String location) {
        try {
            URI uri = URI.create(location);
            return "https".equalsIgnoreCase(uri.getScheme())
                    && "kunde.comdirect.de".equalsIgnoreCase(uri.getHost())
                    && uri.getUserInfo() == null && (uri.getPort() == -1 || uri.getPort() == 443);
        } catch (IllegalArgumentException | NullPointerException failure) {
            return false;
        }
    }
}
