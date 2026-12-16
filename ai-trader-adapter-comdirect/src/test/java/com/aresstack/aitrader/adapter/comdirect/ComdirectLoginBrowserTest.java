package com.aresstack.aitrader.adapter.comdirect;

import com.aresstack.aitrader.application.port.LoginCredentials;
import com.microsoft.playwright.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.Map;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "AITRADER_BROWSER_TEST", matches = "1")
class ComdirectLoginBrowserTest {
    @Test void waitsForOverlayAndNeverSubmits() {
        try (Playwright playwright = Playwright.create(new Playwright.CreateOptions()
                .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
             Browser browser = playwright.chromium().launch(new BrowserType.LaunchOptions()
                     .setChannel("msedge").setHeadless(true))) {
            var page = browser.newPage(new Browser.NewPageOptions().setViewportSize(1280, 900));
            // Fulfill every request locally. Never contact the real bank during this test.
            page.route("**/*", route -> route.fulfill(new Route.FulfillOptions()
                    .setContentType("text/html")
                    .setBody("""
                        <!doctype html><html><body>
                        <form id="login" action="/lp/wt/login">
                            <input id="param1Input" maxlength="8">
                            <input id="param3Input" type="password" maxlength="6">
                            <button id="loginAction" type="submit">Anmelden</button>
                        </form>
                        <div id="overlay" style="position:fixed;inset:0;background:white;z-index:10"></div>
                        <script>
                            window.submitted = 0;
                            window.earlyInput = false;
                            document.getElementById('login').addEventListener('submit', event => {
                                event.preventDefault();
                                window.submitted++;
                            });
                            document.addEventListener('input', () => {
                                if (document.getElementById('overlay')) window.earlyInput = true;
                            });
                        </script></body></html>
                        """)));
            page.navigate("https://kunde.comdirect.de/lp/wt/login");
            page.evaluate("() => setTimeout(() => document.getElementById('overlay').remove(), 500)");
            var form = new ComdirectLoginForm(() -> Optional.of(
                    new LoginCredentials("12345678", "123456".toCharArray())));
            form.tryAutomaticLogin(page);
            assertEquals("12345678", page.locator("#param1Input").inputValue());
            assertEquals("123456", page.locator("#param3Input").inputValue());
            assertEquals(false, page.evaluate("window.earlyInput"));
            assertEquals(0, ((Number) page.evaluate("window.submitted")).intValue());
        }
    }
}
