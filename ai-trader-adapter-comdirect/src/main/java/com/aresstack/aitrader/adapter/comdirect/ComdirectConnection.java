package com.aresstack.aitrader.adapter.comdirect;

import com.aresstack.aitrader.adapter.browser.BrowserChoice;
import com.aresstack.aitrader.adapter.tbmx.TbmxHistoricalDataPort;
import com.aresstack.aitrader.adapter.tbmx.TbmxInstrumentSearchPort;
import com.aresstack.aitrader.adapter.tbmx.TbmxListingPort;
import com.aresstack.aitrader.adapter.tbmx.TbmxMarketDataPort;
import com.aresstack.aitrader.adapter.tbmx.TbmxNewsPort;
import com.aresstack.aitrader.adapter.tbmx.TbmxSnapshotClient;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.ListingPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.NewsPort;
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
    private final java.util.function.BooleanSupplier headlessRequested;
    /** Keep-alive interval; null or zero disables it. Read at every login so settings apply without restart. */
    private final java.util.function.Supplier<java.time.Duration> keepAliveInterval;
    private SessionKeepAlive keepAlive;

    public ComdirectConnection() {
        this(com.aresstack.aitrader.application.port.LoginCredentialSource.manual());
    }

    public ComdirectConnection(com.aresstack.aitrader.application.port.LoginCredentialSource credentials) {
        this(credentials, new LoginLocatorSettings());
    }

    public ComdirectConnection(com.aresstack.aitrader.application.port.LoginCredentialSource credentials,
                               LoginLocatorSettings locatorSettings) {
        this(credentials, locatorSettings, () -> false);
    }

    public ComdirectConnection(com.aresstack.aitrader.application.port.LoginCredentialSource credentials,
                               LoginLocatorSettings locatorSettings,
                               java.util.function.BooleanSupplier headlessRequested) {
        this(credentials, locatorSettings, headlessRequested, () -> java.time.Duration.ofMinutes(4));
    }

    public ComdirectConnection(com.aresstack.aitrader.application.port.LoginCredentialSource credentials,
                               LoginLocatorSettings locatorSettings,
                               java.util.function.BooleanSupplier headlessRequested,
                               java.util.function.Supplier<java.time.Duration> keepAliveInterval) {
        this.credentials = credentials;
        this.headlessRequested = headlessRequested;
        this.locatorSettings = locatorSettings;
        this.keepAliveInterval = keepAliveInterval;
    }

    public String inspectAccountStructure() {
        if (!client.isConnected()) throw new IllegalStateException("Keine aktive TBMX-Verbindung.");
        return new com.aresstack.aitrader.adapter.tbmx.AccountSchemaProbe(client).inspect();
    }

    public com.aresstack.aitrader.application.port.AccountDataPort accountDataPort() {
        return new com.aresstack.aitrader.adapter.tbmx.TbmxAccountDataPort(client);
    }

    public NewsPort newsPort() { return new TbmxNewsPort(client); }
    public com.aresstack.aitrader.application.port.NewsArticlePort newsArticlePort() {
        return new com.aresstack.aitrader.adapter.tbmx.TbmxNewsArticlePort(client);
    }
    public InstrumentSearchPort instrumentSearchPort() { return new TbmxInstrumentSearchPort(client); }
    public ListingPort listingPort() { return new TbmxListingPort(client); }
    public HistoricalDataPort historicalDataPort() { return new TbmxHistoricalDataPort(client); }
    public MarketDataPort marketDataPort() { return new TbmxMarketDataPort(client); }
    public com.aresstack.aitrader.application.port.TickHistoryPort tickHistoryPort() {
        return new com.aresstack.aitrader.adapter.tbmx.TbmxTickHistoryPort(client);
    }

    /**
     * Venue order capabilities stay unknown until the createCaps/tradeExchanges read contract is
     * confirmed; no guessed request is sent, so the ticket shows an honest notice instead.
     */
    public com.aresstack.aitrader.application.port.OrderCapabilitiesPort orderCapabilitiesPort() {
        return com.aresstack.aitrader.application.port.OrderCapabilitiesPort.unknown(
                "Ordermöglichkeiten des Handelsplatzes noch nicht verifiziert (createCaps/tradeExchanges).");
    }

    /** The broker's own cost information for an order draft: a read, no order is created. */
    public com.aresstack.aitrader.application.port.OrderCostPort orderCostPort() {
        return new com.aresstack.aitrader.adapter.tbmx.TbmxOrderCostPort(client);
    }

    /**
     * Place, change and cancel orders. The connection refuses these services before anything is
     * written, so every binding call ends as "refused, nothing sent" until they are released.
     */
    public com.aresstack.aitrader.application.port.OrderTradingPort orderTradingPort() {
        return new com.aresstack.aitrader.adapter.tbmx.TbmxOrderTradingPort(client);
    }

    /**
     * LiveTrading price requests; locked like the order services. Trading at an offered price has a second lock, as
     * orders have with the order desk: whoever releases the services in the connection has still not released this.
     */
    public com.aresstack.aitrader.application.livetrading.LiveTrading liveTrading(
            java.util.function.Supplier<com.aresstack.aitrader.domain.AccountId> account, java.util.concurrent.Executor worker) {
        var port = new com.aresstack.aitrader.adapter.tbmx.TbmxLiveTradingPort(client, account, worker);
        return new com.aresstack.aitrader.application.livetrading.LiveTrading(port,
                com.aresstack.aitrader.application.port.QuoteAcceptancePort.disabled(), java.time.Clock.systemUTC(),
                com.aresstack.aitrader.application.livetrading.LiveTrading.DEFAULT_RESPONSE_TIMEOUT);
    }

    @Override public void connect() {
        if (isConnected()) return;
        lastKeepAliveLoss = "";
        try (Playwright playwright = Playwright.create(new Playwright.CreateOptions()
                .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")))) {
            boolean requested = headlessRequested.getAsBoolean();
            var material = requested ? credentials.load()
                    : java.util.Optional.<com.aresstack.aitrader.application.port.LoginCredentials>empty();
            try (var login = material.orElse(null)) {
                boolean headless = login != null;
                var source = headless ? (com.aresstack.aitrader.application.port.LoginCredentialSource) () -> material
                        : requested ? com.aresstack.aitrader.application.port.LoginCredentialSource.manual() : credentials;
                connectUsingBrowser(playwright, source, headless);
            }
        } catch (PlaywrightException failure) {
            client.close();
            throw LoginTrouble.of(BrowserChoice.get().current().label(), failure);
        } catch (RuntimeException failure) {
            client.close();
            throw failure;
        }
    }

    private void connectUsingBrowser(Playwright playwright,
                                     com.aresstack.aitrader.application.port.LoginCredentialSource source,
                                     boolean headless) {
        var options = new BrowserType.LaunchOptions().setHeadless(headless);
        if (!headless) options.setArgs(java.util.List.of("--start-maximized"));
        try (Browser browser = BrowserChoice.get().current().start(playwright, options)) {
            BrowserContext context = browser.newContext();
            Page page = context.newPage();
            page.navigate(LOGIN, new Page.NavigateOptions()
                    .setWaitUntil(com.microsoft.playwright.options.WaitUntilState.DOMCONTENTLOADED));
            if (!headless) page.bringToFront();
            boolean submitted = new ComdirectLoginForm(source, locatorSettings.load()).tryAutomaticLogin(page);
            if (headless && !submitted) {
                throw LoginTrouble.withoutWindow();
            }
            context.waitForCondition(() -> context.pages().stream()
                    .anyMatch(p -> p.url().startsWith(ORIGIN + "/ptr/")),
                    new BrowserContext.WaitForConditionOptions().setTimeout(LoginTrouble.PATIENCE));
            String header = context.cookies(HTTPS_ENDPOINT).stream()
                    .map(cookie -> cookie.name + "=" + cookie.value)
                    .collect(Collectors.joining("; "));
            // Keep the whole web session in memory for the Informer's customer-only pages; nothing is written anywhere.
            webSession = new CustomerWebSession(context.cookies().stream()
                    .map(cookie -> new CustomerWebSession.Cookie(cookie.name, cookie.value, cookie.domain, cookie.path,
                            cookie.expires == null ? -1 : cookie.expires, Boolean.TRUE.equals(cookie.httpOnly),
                            Boolean.TRUE.equals(cookie.secure)))
                    .toList(), System.currentTimeMillis(), userAgent(context));
            String sessionPage = context.pages().stream().map(Page::url)
                    .filter(url -> url.startsWith(ORIGIN + "/ptr/")).findFirst().orElse(ORIGIN + "/ptr/");
            client.connect(Map.of("Cookie", header, "Origin", ORIGIN));
            startKeepAlive(sessionPage, header);
        }
    }

    /** The login browser's user agent, so the Informer's reads present the same browser; empty when unreadable. */
    private static String userAgent(BrowserContext context) {
        try {
            for (Page page : context.pages()) {
                Object agent = page.evaluate("navigator.userAgent");
                if (agent instanceof String text && !text.isBlank()) return text;
            }
        } catch (PlaywrightException ignored) {
            // The session works without it.
        }
        return "";
    }

    /** The browser is gone after login; refresh the web session ourselves so the stream is not idled out. */
    private synchronized void startKeepAlive(String sessionPage, String cookieHeader) {
        stopKeepAlive();
        java.time.Duration interval = keepAliveInterval == null ? null : keepAliveInterval.get();
        if (interval == null || interval.isZero() || interval.isNegative()) return;
        keepAlive = new SessionKeepAlive(URI.create(sessionPage), cookieHeader, interval, result -> {
            if (result.sessionLost()) sessionExpired("Websitzung abgelaufen (HTTP " + result.status() + ").");
        });
        keepAlive.start();
    }

    private synchronized void stopKeepAlive() {
        if (keepAlive != null) keepAlive.close();
        keepAlive = null;
    }

    /**
     * The web session is gone: the stored cookies are worthless, so they are dropped and the
     * keep-alive stops. Only a regular login with the user brings the session back.
     */
    private void sessionExpired(String detail) {
        lastKeepAliveLoss = detail;
        webSession = null;
        client.forgetLogin();
        stopKeepAlive();
        // End the stream too, so the desktop notices the loss and offers the new login now.
        client.close();
    }

    private volatile String lastKeepAliveLoss = "";
    private volatile CustomerWebSession webSession;

    @Override public boolean isConnected() { return client.isConnected(); }

    /** The web session of the current login for authorised Informer reads; empty when not connected. */
    public java.util.Optional<CustomerWebSession> webSession() {
        return isConnected() ? java.util.Optional.ofNullable(webSession) : java.util.Optional.empty();
    }

    @Override public com.aresstack.aitrader.application.port.DisconnectReason disconnectReason() {
        if (!lastKeepAliveLoss.isEmpty()) return com.aresstack.aitrader.application.port.DisconnectReason.AUTHENTICATION_EXPIRED;
        return client.disconnectReason();
    }

    @Override public String disconnectDetail() {
        String detail = client.disconnectDetail();
        return lastKeepAliveLoss.isEmpty() ? detail : detail + " " + lastKeepAliveLoss;
    }

    /**
     * Reopen the TBMX stream with the cookies of the current login after a transport failure.
     * The keep-alive keeps running meanwhile so the web session survives a short outage. No
     * browser, no credentials, no order is involved.
     */
    @Override public boolean resume() {
        if (isConnected()) return true;
        if (!lastKeepAliveLoss.isEmpty() || !client.hasLogin() || !client.disconnectReason().resumable()) return false;
        try {
            client.reconnect();
        } catch (RuntimeException failure) {
            if (client.disconnectReason() == com.aresstack.aitrader.application.port.DisconnectReason.AUTHENTICATION_EXPIRED) {
                sessionExpired("WebSocket-Anmeldung abgelehnt.");
            }
            return false;
        }
        return isConnected();
    }

    @Override public void close() {
        stopKeepAlive();
        webSession = null;
        client.forgetLogin();
        client.close();
    }
}
