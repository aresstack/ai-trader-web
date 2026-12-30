package com.aresstack.aitrader.adapter.python;

import com.aresstack.aitrader.adapter.browser.WebBrowser;
import com.aresstack.aitrader.application.python.PythonData;
import com.aresstack.aitrader.application.python.PythonReport;
import com.aresstack.aitrader.application.python.PythonScript;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.Request;
import com.microsoft.playwright.Route;
import com.microsoft.playwright.options.Proxy;
import com.microsoft.playwright.options.ServiceWorkerPolicy;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * One browser with Pyodide in it: CPython as WebAssembly, with pandas and the other packages, all of it shipped with
 * the program. The browser never reaches a network. Its only page lives at an address that does not exist, and every
 * request ends here: the shipped files and the program's data are answered, anything else is refused.
 *
 * <p>For one thread only, the one that calls {@link #begin} first.
 */
final class Interpreter implements AutoCloseable {
    private static final System.Logger LOG = System.getLogger(Interpreter.class.getName());
    static final String PLACE = "https://rechenraum.invalid";
    /** What the page itself may do: run its own files and WebAssembly, ask this address, nothing else. */
    private static final Map<String, String> RULES = Map.of(
            "Content-Security-Policy", "default-src 'none'; script-src 'self' 'wasm-unsafe-eval'; connect-src 'self'; "
                    + "worker-src 'self'; base-uri 'none'; form-action 'none'",
            // Both together give the page the shared memory through which a script is interrupted.
            "Cross-Origin-Opener-Policy", "same-origin",
            "Cross-Origin-Embedder-Policy", "require-corp",
            "Cross-Origin-Resource-Policy", "same-origin",
            "X-Content-Type-Options", "nosniff",
            "Referrer-Policy", "no-referrer");

    private final Supplier<WebBrowser> choice;
    private final PythonLimits limits;
    private final DataDoor door;
    private final List<Question> questions = new ArrayList<>();
    private WebBrowser started;
    private Playwright playwright;
    private Browser browser;
    private Page page;
    private int scripts;

    /** A question of the script that is being looked up. */
    private record Question(Route route, DataDoor.Answer answer) {
    }

    Interpreter(Supplier<WebBrowser> choice, PythonData data, PythonLimits limits) {
        this.choice = choice;
        this.limits = limits;
        this.door = new DataDoor(data, limits.data());
    }

    /** Gets everything ready; with a running interpreter there is nothing to do. */
    void begin() {
        WebBrowser wanted = choice.get();
        if (page != null && (!alive() || !wanted.id().equals(started.id()))) close();
        if (page != null) return;
        long from = System.nanoTime();
        started = wanted;
        playwright = Playwright.create(new Playwright.CreateOptions().setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
        browser = wanted.start(playwright, new BrowserType.LaunchOptions().setHeadless(true).setChromiumSandbox(!root())
                // Whatever should slip past the page's rules finds no name and no way out.
                .setProxy(new Proxy("http://127.0.0.1:9"))
                .setArgs(List.of("--host-resolver-rules=MAP * ~NOTFOUND",
                        "--force-webrtc-ip-handling-policy=disable_non_proxied_udp")));
        BrowserContext context = browser.newContext(new Browser.NewContextOptions().setAcceptDownloads(false)
                .setServiceWorkers(ServiceWorkerPolicy.BLOCK).setLocale("de-DE"));
        context.route("**/*", this::answer);
        Page fresh = context.newPage();
        fresh.onPageError(error -> LOG.log(System.Logger.Level.WARNING, "Python, Seite: " + error));
        fresh.onConsoleMessage(message -> LOG.log(System.Logger.Level.DEBUG, () -> "Python, Seite: " + message.text()));
        fresh.navigate(PLACE + "/room/room.html");
        fresh.waitForFunction("() => globalThis.room !== undefined");
        fresh.evaluate("limits => room.open(limits)", Map.of("millis", (double) limits.calculating().toMillis(), "bytes", (double) limits.memory()));
        page = fresh;
        ready();
        LOG.log(System.Logger.Level.INFO, "Python bereit nach " + (System.nanoTime() - from) / 1_000_000 + " ms ("
                + wanted.label() + " " + browser.version() + ").");
    }

    private void ready() {
        long until = System.nanoTime() + limits.starting().toNanos();
        while (true) {
            String state = String.valueOf(page.evaluate("room.state()"));
            if (state.equals("ready")) return;
            if (state.equals("broken")) throw new IllegalStateException(String.valueOf(page.evaluate("room.trouble()")));
            if (System.nanoTime() > until) throw new IllegalStateException("Der Rechenraum wurde nicht rechtzeitig fertig.");
            page.waitForTimeout(50);
        }
    }

    private boolean alive() {
        try {
            return browser.isConnected() && !page.isClosed() && !"broken".equals(page.evaluate("room.state()"));
        } catch (PlaywrightException gone) {
            return false;
        }
    }

    PythonReport run(PythonScript script, BrowserPythonRoom.StopWish wish) {
        int id = ++scripts;
        door.begin();
        page.evaluate("([id, code, settings]) => room.run(id, code, settings)", List.of(id, script.code(), settings(script)));
        boolean asked = false;
        long from = System.nanoTime();
        while (!Boolean.TRUE.equals(page.evaluate("id => room.done(id)", id))) {
            // Short scripts end within a blink, long ones need no hasty eye.
            page.waitForTimeout(System.nanoTime() - from < 2_000_000_000L ? 20 : 100);
            if (wish.stop() && !asked) {
                asked = true;
                page.evaluate("room.stop()");
            }
            hand(asked);
        }
        hand(true);
        String result = String.valueOf(page.evaluate("id => room.take(id)", id));
        return ReportReader.read(result, door.origins(), asked);
    }

    private static Map<String, Object> settings(PythonScript script) {
        return Map.of("now", script.now().toString(), "look", Map.of("surface", script.look().surface(), "ink", script.look().ink(),
                "muted", script.look().muted(), "grid", script.look().grid(), "series", script.look().series(), "width", script.look().width()));
    }

    /** Every request of the page and of its worker. */
    private void answer(Route route) {
        Request request = route.request();
        String url = request.url();
        if (!url.startsWith(PLACE + "/")) {
            route.abort();
            return;
        }
        String path = URI.create(url).getPath();
        if (path.startsWith("/data/")) {
            if (request.method().equals("POST")) {
                byte[] body = request.postDataBuffer();
                questions.add(new Question(route, door.ask(path.substring("/data/".length()), body == null ? new byte[0] : body)));
            } else {
                refuse(route);
            }
            return;
        }
        byte[] file = request.method().equals("GET") ? RoomFiles.read(path) : null;
        if (file == null) refuse(route);
        else fulfill(route, 200, RoomFiles.type(path), file);
    }

    /** Hands the script what has been found; when it is to end, nothing keeps it waiting. */
    private void hand(boolean ending) {
        for (Iterator<Question> open = questions.iterator(); open.hasNext(); ) {
            Question question = open.next();
            DataDoor.Reply reply = question.answer().reply(ending);
            if (reply == null) continue;
            open.remove();
            fulfill(question.route(), reply.found() ? 200 : 404, "text/plain; charset=utf-8", reply.text().getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void refuse(Route route) {
        fulfill(route, 404, "text/plain; charset=utf-8", new byte[0]);
    }

    private static void fulfill(Route route, int status, String type, byte[] body) {
        Map<String, String> headers = new java.util.HashMap<>(RULES);
        headers.put("Content-Type", type);
        try {
            route.fulfill(new Route.FulfillOptions().setStatus(status).setHeaders(headers).setBodyBytes(body));
        } catch (PlaywrightException gone) {
            // Who asked is no longer there: the worker was ended in the meantime.
        }
    }

    /** Chromium's own sandbox does not work for the root user of a Linux machine, as in a container. */
    private static boolean root() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux") && "root".equals(System.getProperty("user.name"));
    }

    @Override public void close() {
        questions.clear();
        door.close();
        Playwright ending = playwright;
        Browser window = browser;
        page = null;
        browser = null;
        playwright = null;
        started = null;
        try {
            if (window != null) window.close();
        } catch (PlaywrightException gone) {
            // It had ended by itself.
        }
        try {
            if (ending != null) ending.close();
        } catch (PlaywrightException gone) {
            // The driver had ended by itself.
        }
    }
}
