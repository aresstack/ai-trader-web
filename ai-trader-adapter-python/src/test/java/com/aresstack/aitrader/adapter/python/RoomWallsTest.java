package com.aresstack.aitrader.adapter.python;

import com.aresstack.aitrader.application.python.PythonReport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import java.time.Duration;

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
        run(room, "1");
        Thread user = new Thread(() -> {
            try {
                Thread.sleep(700);
            } catch (InterruptedException interrupted) {
                return;
            }
            room.stop();
        });
        user.start();
        long from = System.nanoTime();
        assertEquals(PythonReport.End.STOPPED, run(room, "import time\nwhile True: time.sleep(0.01)").end());
        assertTrue(System.nanoTime() - from < 2_500_000_000L, "sooner than the limit");
        user.join();
        assertEquals(PythonReport.End.OK, run(room, "1 + 1").end(), "a late wish does not hit the next script");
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
