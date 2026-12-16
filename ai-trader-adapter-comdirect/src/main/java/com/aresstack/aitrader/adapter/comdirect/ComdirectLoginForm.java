package com.aresstack.aitrader.adapter.comdirect;

import com.aresstack.aitrader.application.port.LoginCredentialSource;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import java.net.URI;
import java.util.Arrays;

final class ComdirectLoginForm {
    private final LoginCredentialSource credentials;
    private final LoginLocators locators;

    ComdirectLoginForm(LoginCredentialSource credentials) {
        this(credentials, LoginLocators.defaults());
    }

    ComdirectLoginForm(LoginCredentialSource credentials, LoginLocators locators) {
        this.credentials = credentials;
        this.locators = locators;
    }

    void tryAutomaticLogin(Page page) {
        if (!isLoginOrigin(page.url())) return;
        CookieConsent consent = new CookieConsent(locators.cookieReject());
        var material = credentials.load();
        if (material.isEmpty()) {
            waitForForm(page, consent, 5000);
            return;
        }
        try (var login = material.get()) {
            char[] password = login.copyPassword();
            try {
                if (!validFormat(login.username(), password)) return;
                if (!waitForForm(page, consent, 90_000)) return;
                var username = page.locator(locators.username());
                var pin = page.locator(locators.pin());
                if (!isLoginAction(page.url(), page.locator(locators.form()).getAttribute("action"))) return;
                if (!username.inputValue().isEmpty() || !pin.inputValue().isEmpty()) return;
                // Enter values through ordinary keyboard events.
                username.pressSequentially(login.username());
                if (!isLoginOrigin(page.url()) || !login.username().equals(username.inputValue())) return;
                pin.pressSequentially(new String(password));
                char[] entered = pin.inputValue().toCharArray();
                try {
                    if (!Arrays.equals(password, entered)) {
                        pin.clear(new Locator.ClearOptions().setTimeout(1000));
                        return;
                    }
                    submitVerifiedForm(page, username, pin, login.username(), password);
                } finally { Arrays.fill(entered, '\0'); }
            } catch (PlaywrightException failure) {
                // Leave the visible browser available for manual completion without retrying.
            } finally { Arrays.fill(password, '\0'); }
        }
    }

    private void submitVerifiedForm(Page page, Locator username, Locator pin, String expectedUsername, char[] expectedPin) {
        if (!isLoginOrigin(page.url()) || !readyForInput(page)) return;
        Locator form = page.locator(locators.form());
        if (form.count() != 1 || !isLoginAction(page.url(), form.getAttribute("action"))) return;
        if (!expectedUsername.equals(username.inputValue())) return;
        char[] actualPin = pin.inputValue().toCharArray();
        try {
            if (!Arrays.equals(expectedPin, actualPin)) return;
            Locator submit = page.locator(locators.submit());
            if (submit.count() == 1 && submit.isVisible() && submit.isEnabled()) {
                submit.click(new Locator.ClickOptions().setTimeout(3000));
            }
        } finally {
            Arrays.fill(actualPin, '\0');
        }
    }

    private boolean waitForForm(Page page, CookieConsent consent, long timeout) {
        try {
            page.waitForCondition(() -> {
                if (!isLoginOrigin(page.url())) return true;
                consent.rejectIfPresent(page);
                return readyForInput(page);
            }, new Page.WaitForConditionOptions().setTimeout(timeout));
            return isLoginOrigin(page.url()) && readyForInput(page);
        } catch (PlaywrightException failure) {
            return false;
        }
    }

    private boolean readyForInput(Page page) {
        try {
            return accessible(page.locator(locators.username()))
                    && accessible(page.locator(locators.pin()))
                    && page.locator(locators.submit()).count() == 1
                    && page.locator(locators.submit()).isVisible();
        } catch (PlaywrightException failure) {
            return false;
        }
    }

    private boolean accessible(Locator locator) {
        if (locator.count() != 1) return false;
        return Boolean.TRUE.equals(locator.evaluate("""
                field => {
                    if (!(field instanceof HTMLInputElement) || field.disabled || field.readOnly || field.closest('[inert]')) return false;
                    const rect = field.getBoundingClientRect();
                    if (!rect.width || !rect.height) return false;
                    const x = rect.left + rect.width / 2, y = rect.top + rect.height / 2;
                    if (x < 0 || y < 0 || x >= innerWidth || y >= innerHeight) return false;
                    return document.elementFromPoint(x, y) === field;
                }
                """, null, new Locator.EvaluateOptions().setTimeout(500)));
    }

    static boolean validFormat(String username, char[] pin) {
        return username != null && username.matches("[0-9]{8}") && pin != null
                && pin.length == 6 && java.util.stream.IntStream.range(0, pin.length)
                .allMatch(i -> pin[i] >= '0' && pin[i] <= '9');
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
