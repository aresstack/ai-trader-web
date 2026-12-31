package com.aresstack.aitrader.adapter.python;

import com.aresstack.aitrader.adapter.browser.BrowserChoice;
import com.aresstack.aitrader.application.python.PythonReport;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Route;
import com.microsoft.playwright.options.Proxy;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static com.aresstack.aitrader.adapter.python.TestRoom.run;
import static com.aresstack.aitrader.adapter.python.TestRoom.text;
import static org.junit.jupiter.api.Assertions.*;

/** What a script cannot do in the room, however it tries. */
@EnabledIf("com.aresstack.aitrader.adapter.python.TestRoom#browser")
class RoomWallsTest {
    private static BrowserPythonRoom room;

    @BeforeAll static void open() {
        room = TestRoom.open(TestRoom.limits(Duration.ofSeconds(3)));
    }

    @AfterAll static void close() {
        room.close();
    }

    @Test void reachesNoNetwork() {
        PythonReport report = run(room, """
                import urllib.request, socket
                from pyodide.http import open_url
                for way in (lambda: urllib.request.urlopen("https://example.com", timeout=2).read(),
                            lambda: open_url("https://example.com"),
                            lambda: open_url("http://127.0.0.1:8087/"),
                            lambda: socket.create_connection(("1.1.1.1", 443), timeout=2).send(b"x")):
                    try:
                        way()
                        print("OFFEN")
                    except BaseException as failure:
                        print("zu")
                """);
        assertEquals("zu\nzu\nzu\nzu\n", text(report), report.error());
    }

    @Test void findsNoWayIntoTheBrowser() {
        PythonReport report = run(room, """
                import js, _room
                print([name for name in ("fetch", "XMLHttpRequest", "WebSocket", "self", "globalThis", "indexedDB", "constructor")
                       if hasattr(js, name)])
                def run_js():
                    from pyodide.code import run_js
                    return run_js("typeof fetch")
                for way in (run_js, lambda: _room.ask.constructor("return typeof fetch")()):
                    try:
                        print("OFFEN", way())
                    except BaseException as failure:
                        print("zu")
                """);
        assertEquals("[]\nzu\nzu\n", text(report), report.error());
    }

    @Test void seesNoFileOfTheComputer() {
        PythonReport report = run(room, """
                import os, subprocess
                print(os.path.exists("/etc/passwd") and "root:x" in open("/etc/passwd").read(), os.path.exists("/home/user"), os.path.exists("C:/Users"))
                try:
                    subprocess.run(["ls"])
                    print("OFFEN")
                except BaseException as failure:
                    print("zu")
                """);
        assertEquals("False False False\nzu\n", text(report), report.error());
    }

    @Test void endsAScriptThatDoesNotEnd() {
        PythonReport report = run(room, "print('los')\nwhile True: pass");
        assertEquals(PythonReport.End.TIME, report.end());
        assertEquals("los\n", text(report));
        assertEquals("2\n", text(run(room, "1 + 1")), "the room goes on");
    }

    @Test void endsAScriptThatRefusesToEnd() {
        PythonReport report = run(room, """
                while True:
                    try:
                        while True: pass
                    except BaseException:
                        pass
                """);
        assertEquals(PythonReport.End.TIME, report.end());
        assertEquals("2\n", text(run(room, "1 + 1")), "a new room takes over");
    }

    @Test void stopsOnTheUsersWish() throws InterruptedException {
        try (BrowserPythonRoom patient = TestRoom.open(TestRoom.limits(Duration.ofSeconds(60)))) {
            run(patient, "import sys\nsys.same = True");
            // The room still fetches packages ahead: this script waits for its turn, and so does the wish to stop it.
            PythonReport waiting = stopped(patient, "while True: pass", () -> Thread.sleep(100));
            assertEquals(PythonReport.End.STOPPED, waiting.end());
            PythonReport running = stopped(patient, "import _room\nprint('los')\n_room.ask('here', '{}')\nwhile True: pass", TestRoom.HERE::acquire);
            assertEquals(PythonReport.End.STOPPED, running.end());
            assertEquals("los\n", text(running), "what it has shown stays");
            assertTrue(running.seconds() < 30, "sooner than the limit: " + running.seconds());
            assertEquals("True\n", text(run(patient, "import sys\nprint(hasattr(sys, 'same'))")),
                    "a late wish does not hit the next script, and nobody had to start Python anew");
        }
    }

    private interface Moment {
        void await() throws InterruptedException;
    }

    /** Runs a script that the user stops at a certain moment. */
    private static PythonReport stopped(BrowserPythonRoom room, String code, Moment moment) throws InterruptedException {
        Thread user = Thread.ofPlatform().daemon().start(() -> {
            try {
                moment.await();
                room.stop();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        PythonReport report = run(room, code);
        user.join(1_000);
        return report;
    }

    /** Pyodide clears the wish to end a script after every look at it, also when it saw none. */
    @Test void overlooksNoWishToEnd() {
        try (Playwright playwright = Playwright.create(new Playwright.CreateOptions().setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
             Browser browser = BrowserChoice.get().current().start(playwright, new BrowserType.LaunchOptions().setHeadless(true)
                     .setProxy(new Proxy("http://127.0.0.1:9")))) {
            Page page = browser.newPage();
            page.route("**/*", route -> {
                String path = URI.create(route.request().url()).getPath();
                route.fulfill(new Route.FulfillOptions().setContentType(RoomFiles.type(path)).setBodyBytes(RoomFiles.read(path)));
            });
            page.navigate(Interpreter.PLACE + "/room/room.html");
            assertEquals(List.of(0, 2, 0), page.evaluate("""
                    async () => {
                        const { wishes } = await import('/room/worker.mjs');
                        const interrupt = new Uint8Array(1), pyodide = wishes(interrupt), seen = [];
                        seen.push(pyodide[0]);
                        interrupt[0] = 2; // it comes between looking and clearing
                        pyodide[0] = 0;
                        for (let look = 0; look < 2; look++) {
                            seen.push(pyodide[0]);
                            pyodide[0] = 0;
                        }
                        return seen;
                    }"""));
        }
    }

    @Test void keepsMemoryWithinBounds() {
        PythonReport report = run(room, "blocks = [np.ones(20_000_000) for _ in range(100)]");
        assertEquals(PythonReport.End.MEMORY, report.end(), report.error());
        assertEquals("2\n", text(run(room, "1 + 1")));
    }

    @Test void doesNotWaitForeverForData() {
        PythonReport report = run(room, "import _room\nprint(_room.ask('slow', '{}').split(chr(10))[0])");
        assertEquals("no\n", text(report), report.error());
    }
}
