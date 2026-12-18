package com.aresstack.aitrader.adapter.tbmx;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;

import static org.junit.jupiter.api.Assertions.*;

class TbmxConnectionLogTest {
    /** Captures formatted messages; the real backend is java.util.logging. */
    private static final class Capture implements System.Logger {
        final List<String> lines = new ArrayList<>();

        @Override public String getName() {
            return "capture";
        }

        @Override public boolean isLoggable(Level level) {
            return true;
        }

        @Override public void log(Level level, ResourceBundle bundle, String message, Throwable thrown) {
            lines.add(level + " " + message);
        }

        @Override public void log(Level level, ResourceBundle bundle, String format, Object... params) {
            lines.add(level + " " + java.text.MessageFormat.format(format, params));
        }
    }

    @Test void recordsTypesAndTimesButNeverPayloads() {
        Capture capture = new Capture();
        TbmxConnectionLog log = new TbmxConnectionLog(capture);
        log.opened("tbmx.example");
        log.sent("connect 79");
        log.received("connected");
        log.sent("sub 7 marketdata/DE0007164600.ETR secret=abc");
        log.received("{\"id\":7,\"bid\":123.4}");
        log.heartbeat(true, 23);
        log.closed(1006, "");
        log.ended("WebSocket geschlossen (Code 1006).");
        String all = String.join("\n", capture.lines);
        assertTrue(all.contains("opened to tbmx.example"));
        assertTrue(all.contains("heartbeat answered in 23 ms"));
        assertTrue(all.contains("closed by peer, code 1006"));
        assertTrue(all.contains("2 messages sent, last sub at"), all);
        assertTrue(all.contains("2 received, last json at"), all);
        assertFalse(all.contains("secret"), "payloads are never logged");
        assertFalse(all.contains("123.4"), "payloads are never logged");
        assertEquals(1, capture.lines.stream().filter(line -> line.contains("connected for")).count(), "one summary per session");
    }

    @Test void typeIsTheFirstTokenAndDurationIsClockLike() {
        assertEquals("sub", TbmxConnectionLog.type("sub 12 topic"));
        assertEquals("json", TbmxConnectionLog.type("{\"a\":1}"));
        assertEquals("(empty)", TbmxConnectionLog.type("  "));
        assertEquals("01:02:03", TbmxConnectionLog.duration(Duration.ofSeconds(3723)));
    }
}
