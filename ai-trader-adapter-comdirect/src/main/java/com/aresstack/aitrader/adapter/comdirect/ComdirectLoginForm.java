package com.aresstack.aitrader.adapter.comdirect;

import com.aresstack.aitrader.application.port.LoginCredentialSource;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import java.net.URI;
import java.util.Arrays;

final class ComdirectLoginForm {
    private static final String USERNAME = "form#login input#param1Input";
    private static final String PIN = "form#login input#param3Input";
    private final LoginCredentialSource credentials;

    ComdirectLoginForm(LoginCredentialSource credentials) {
        this.credentials = credentials;
    }

    void tryAutomaticLogin(Page page) {
        if (!isLoginOrigin(page.url())) return;
        var material = credentials.load();
        if (material.isEmpty()) return;
        try (var login = material.get()) {
            char[] password = login.copyPassword();
            try {
                if (!validFormat(login.username(), password)) return;
                // Wait without scrolling or clicking through a consent overlay.
                page.waitForCondition(() -> !isLoginOrigin(page.url()) || readyForInput(page),
                        new Page.WaitForConditionOptions().setTimeout(90_000));
                if (!isLoginOrigin(page.url()) || !readyForInput(page)) return;
                var username = page.locator(USERNAME);
                var pin = page.locator(PIN);
                if (!isLoginAction(page.url(), page.locator("form#login").getAttribute("action"))) return;
                if (!username.inputValue().isEmpty() || !pin.inputValue().isEmpty()) return;
                // Enter values through ordinary keyboard events. Do not submit the bank form.
                username.pressSequentially(login.username());
                if (!isLoginOrigin(page.url()) || !login.username().equals(username.inputValue())) return;
                pin.pressSequentially(new String(password));
                if (!Arrays.equals(password, pin.inputValue().toCharArray())) {
                    pin.clear(new com.microsoft.playwright.Locator.ClearOptions().setTimeout(1000));
                }
            } catch (PlaywrightException failure) {
                // Leave the visible browser available for manual completion without retrying.
            } finally {
                Arrays.fill(password, '\0');
            }
        }
    }

    private boolean readyForInput(Page page) {
        try {
            return Boolean.TRUE.equals(page.evaluate("""
                    () => ['form#login input#param1Input','form#login input#param3Input'].every(selector => {
                        const field = document.querySelector(selector);
                        if (!field || field.disabled || field.readOnly || field.closest('[inert]')) return false;
                        const rect = field.getBoundingClientRect();
                        if (!rect.width || !rect.height) return false;
                        const x = rect.left + rect.width / 2, y = rect.top + rect.height / 2;
                        if (x < 0 || y < 0 || x >= innerWidth || y >= innerHeight) return false;
                        return document.elementFromPoint(x, y) === field;
                    })
                    """));
        } catch (PlaywrightException failure) {
            return false;
        }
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
