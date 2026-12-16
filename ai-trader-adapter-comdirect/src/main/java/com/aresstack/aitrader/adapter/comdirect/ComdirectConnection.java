package com.aresstack.aitrader.adapter.comdirect;

import com.aresstack.aitrader.adapter.tbmx.TbmxNewsPort;
import com.aresstack.aitrader.adapter.tbmx.TbmxSnapshotClient;
import com.aresstack.aitrader.application.port.NewsPort;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.microsoft.playwright.*;
import java.net.URI;
import java.util.Map;
import java.util.stream.Collectors;

public final class ComdirectConnection implements BrokerSessionPort {
    private static final String LOGIN = "https://kunde.comdirect.de/itx/protrader/starten";
    private static final String ORIGIN = "https://protrader.comdirect.de";
    private static final String HTTPS_ENDPOINT = ORIGIN + "/ptwss/api/websockets";
    private final TbmxSnapshotClient client = new TbmxSnapshotClient(
            URI.create("wss://protrader.comdirect.de/ptwss/api/websockets"));

    private final com.aresstack.aitrader.application.port.LoginCredentialSource credentials;
    private final LoginLocatorSettings locatorSettings;

    public ComdirectConnection() {
        this(com.aresstack.aitrader.application.port.LoginCredentialSource.manual());
    }

    public ComdirectConnection(com.aresstack.aitrader.application.port.LoginCredentialSource credentials) {
        this(credentials, new LoginLocatorSettings());
    }

    public ComdirectConnection(com.aresstack.aitrader.application.port.LoginCredentialSource credentials,
                               LoginLocatorSettings locatorSettings) {
        this.credentials = credentials;
        this.locatorSettings = locatorSettings;
    }

    public NewsPort newsPort() {
        return new TbmxNewsPort(client);
    }

    public com.aresstack.aitrader.application.port.NewsArticlePort newsArticlePort() {
        return new com.aresstack.aitrader.adapter.tbmx.TbmxNewsArticlePort(client);
    }

    @Override public void connect() {
        if (isConnected()) return;
        try (Playwright playwright = Playwright.create(new Playwright.CreateOptions().setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")))) {
            try (Browser browser = playwright.chromium().launch(new BrowserType.LaunchOptions()
                    .setChannel("msedge").setHeadless(false).setArgs(java.util.List.of("--start-maximized")))) {
                BrowserContext context = browser.newContext();
                Page page = context.newPage();
                page.navigate(LOGIN, new Page.NavigateOptions()
                        .setWaitUntil(com.microsoft.playwright.options.WaitUntilState.DOMCONTENTLOADED));
                page.bringToFront();
                new ComdirectLoginForm(credentials, locatorSettings.load()).tryAutomaticLogin(page);
                context.waitForCondition(() -> context.pages().stream()
                        .anyMatch(p -> p.url().startsWith(ORIGIN + "/ptr/")),
                        new BrowserContext.WaitForConditionOptions().setTimeout(600_000));
                // Keep the authorized session scoped to this endpoint and process.
                String header = context.cookies(HTTPS_ENDPOINT).stream()
                        .map(cookie -> cookie.name + "=" + cookie.value)
                        .collect(Collectors.joining("; "));
                client.connect(Map.of("Cookie", header, "Origin", ORIGIN));
            }
        } catch (PlaywrightException failure) {
            client.close();
            throw new IllegalStateException("Anmeldung nicht abgeschlossen oder Browser nicht erreichbar.");
        } catch (RuntimeException failure) {
            client.close();
            throw failure;
        }
    }

    @Override public boolean isConnected() { return client.isConnected(); }

    @Override public void close() { client.close(); }
}
