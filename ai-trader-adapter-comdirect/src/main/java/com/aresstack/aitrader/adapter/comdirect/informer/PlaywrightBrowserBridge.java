package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.adapter.browser.BrowserChoice;
import com.aresstack.aitrader.adapter.browser.WebBrowser;
import com.aresstack.aitrader.adapter.comdirect.CustomerWebSession;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.options.Cookie;
import com.microsoft.playwright.options.LoadState;
import com.microsoft.playwright.options.WaitUntilState;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Playwright-driven browser for the Comdirect Informer pages. Same infrastructure as the broker
 * login, but its own headless context. Without a customer session it carries no cookies at all
 * and only reaches public data; with one, the session cookies of the broker login are added so
 * customer-only pages open with the same authorisation and no second login.
 */
public final class PlaywrightBrowserBridge implements BrowserBridge {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int FRAMES = 6;
    private static final Pattern CHARSET = Pattern.compile("(?:charset|encoding)\\s*=\\s*[\"']?([\\w-]+)", Pattern.CASE_INSENSITIVE);

    private final boolean headless;
    private final CustomerWebSession session;
    private final Supplier<WebBrowser> chosen;
    private Playwright playwright;
    private Browser browser;
    private BrowserContext context;
    private Page page;
    private boolean consentHandled;

    public PlaywrightBrowserBridge() {
        this(true);
    }

    public PlaywrightBrowserBridge(boolean headless) {
        this(headless, null);
    }

    /** @param session the broker login's web session, or null for public access only */
    public PlaywrightBrowserBridge(boolean headless, CustomerWebSession session) {
        this(headless, session, () -> BrowserChoice.get().current());
    }

    /** @param chosen the browser to start; a test names another one than the user */
    PlaywrightBrowserBridge(boolean headless, CustomerWebSession session, Supplier<WebBrowser> chosen) {
        this.headless = headless;
        this.session = session;
        this.chosen = chosen;
    }

    public boolean authenticated() {
        return session != null && !session.isEmpty();
    }

    private synchronized Page page() {
        if (page != null) return page;
        WebBrowser wanted = chosen.get();
        try {
            playwright = Playwright.create(new Playwright.CreateOptions()
                    .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
            browser = wanted.start(playwright, new BrowserType.LaunchOptions().setHeadless(headless));
        } catch (PlaywrightException failure) {
            throw BrowserTrouble.start(wanted.label(), failure);
        }
        Browser.NewContextOptions contextOptions = new Browser.NewContextOptions().setLocale("de-DE");
        // Present the same browser as the login did; a headless user agent may not be accepted for the session.
        if (authenticated() && !session.userAgent().isEmpty()) contextOptions.setUserAgent(session.userAgent());
        context = browser.newContext(contextOptions);
        if (authenticated()) {
            List<Cookie> cookies = new ArrayList<>();
            for (CustomerWebSession.Cookie cookie : session.cookies()) {
                Cookie copy = new Cookie(cookie.name(), cookie.value()).setDomain(cookie.domain()).setPath(cookie.path())
                        .setHttpOnly(cookie.httpOnly()).setSecure(cookie.secure());
                if (cookie.expires() > 0) copy.setExpires(cookie.expires());
                cookies.add(copy);
            }
            context.addCookies(cookies);
        }
        page = context.newPage();
        page.setDefaultTimeout(45_000);
        return page;
    }

    @Override public synchronized void navigate(String url) {
        Page target = page();
        try {
            target.navigate(url, new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
        } catch (PlaywrightException failure) {
            throw BrowserTrouble.open(failure);
        }
        dismissConsent(target);
    }

    @Override public synchronized void settle(Duration most) {
        Page target = page();
        long end = System.nanoTime() + most.toNanos();
        try {
            target.waitForLoadState(LoadState.LOAD, new Page.WaitForLoadStateOptions().setTimeout(most.toMillis()));
            int size = -1;
            // Three equal looks in a row, three quarters of a second: nothing is being filled in any more.
            for (int equal = 0; equal < 3 && System.nanoTime() < end; ) {
                target.waitForTimeout(250);
                Object now = target.evaluate("() => document.body ? document.body.innerText.length : 0");
                int length = now instanceof Number number ? number.intValue() : 0;
                equal = length == size ? equal + 1 : 0;
                size = length;
            }
        } catch (PlaywrightException stillLoading) {
            // What is there after the time is read; a picture that never arrives must not cost the text.
        }
    }

    @Override public synchronized List<Frame> frames() {
        List<Frame> frames = new ArrayList<>();
        for (com.microsoft.playwright.Frame frame : page().frames()) {
            if (frame.parentFrame() == null || !frame.url().startsWith("http") || frames.size() == FRAMES) continue;
            try {
                frames.add(new Frame(frame.url(), frame.content()));
            } catch (PlaywrightException gone) {
                // A frame that is replaced while it is read is not part of the page any more.
            }
        }
        return frames;
    }

    @Override public synchronized String evaluate(String expression) {
        Object result = page().evaluate(expression);
        try {
            return JSON.writeValueAsString(result);
        } catch (com.fasterxml.jackson.core.JsonProcessingException failure) {
            throw new IllegalStateException("Browser result is not serialisable.", failure);
        }
    }

    @Override public synchronized String content() {
        return page().content();
    }

    @Override public synchronized String currentUrl() {
        return page().url();
    }

    @Override public synchronized String fetch(String url) {
        var response = page().request().get(url);
        try {
            return text(response.body(), response.headers().getOrDefault("content-type", ""));
        } finally {
            response.dispose();
        }
    }

    /** The text in the encoding the answer names, in its header or at the top of the page; a plain answer leaves this to its reader. */
    static String text(byte[] body, String contentType) {
        Matcher named = CHARSET.matcher(contentType);
        if (!named.find()) named = CHARSET.matcher(new String(body, 0, Math.min(body.length, 2048), StandardCharsets.ISO_8859_1));
        try {
            return new String(body, named.reset().find() ? Charset.forName(named.group(1)) : StandardCharsets.UTF_8);
        } catch (IllegalArgumentException unknown) {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    /** The public site shows a consent dialog once; decline it so tables render unobstructed. */
    private void dismissConsent(Page target) {
        if (consentHandled) return;
        for (String selector : List.of("#privacy-init-wall-button-accept", "button:has-text(\"Alle ablehnen\")",
                "button:has-text(\"Ablehnen\")", "button:has-text(\"Alle akzeptieren\")")) {
            try {
                var button = target.locator(selector).first();
                if (button.count() > 0 && button.isVisible()) {
                    button.click(new com.microsoft.playwright.Locator.ClickOptions().setTimeout(2_000));
                    consentHandled = true;
                    return;
                }
            } catch (PlaywrightException ignored) {
                // Try the next known control; a missing banner is fine.
            }
        }
    }

    @Override public synchronized void close() {
        try {
            if (context != null) context.close();
            if (browser != null) browser.close();
            if (playwright != null) playwright.close();
        } catch (PlaywrightException ignored) {
            // Shutdown is best effort.
        } finally {
            page = null;
            context = null;
            browser = null;
            playwright = null;
        }
    }
}
