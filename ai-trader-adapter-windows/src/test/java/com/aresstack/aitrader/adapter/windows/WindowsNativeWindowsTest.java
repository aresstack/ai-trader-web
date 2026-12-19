package com.aresstack.aitrader.adapter.windows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;

import static org.junit.jupiter.api.Assertions.*;

class WindowsNativeWindowsTest {
    private static final long WS_THICKFRAME = 0x00040000L;
    private static final long WS_MINIMIZEBOX = 0x00020000L;
    private static final long WS_MAXIMIZEBOX = 0x00010000L;

    @Test void detectsWhetherTheIntegrationIsPossibleHere() {
        NativeWindowSupport support = WindowsNativeWindows.detect();
        boolean windows = System.getProperty("os.name", "").toLowerCase().contains("win");
        assertEquals(windows, support.available(), support.unavailableReason());
        if (!windows) assertFalse(support.unavailableReason().isEmpty(), "the reason is named");
        assertEquals(0, NativeWindowSupport.NONE.findWindow("x"));
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void makesAnUndecoratedWindowAStandardWindowWithoutAFrame() throws Exception {
        if (GraphicsEnvironment.isHeadless()) return;
        NativeWindowSupport support = WindowsNativeWindows.detect();
        assertTrue(support.available(), support.unavailableReason());
        String title = "AiTrader native test " + System.nanoTime();
        JFrame frame = new JFrame(title);
        try {
            SwingUtilities.invokeAndWait(() -> {
                frame.setUndecorated(true);
                frame.setSize(400, 300);
                frame.setLocation(100, 100);
                frame.setVisible(true);
            });
            Thread.sleep(300);
            long hwnd = support.findWindow(title);
            assertNotEquals(0, hwnd, "the window is found by its title");
            assertEquals(0, support.findWindow(title + " nope"));
            long before = support.style(hwnd);
            assertEquals(0, before & WS_THICKFRAME, "an undecorated window starts without a sizing frame");
            assertTrue(support.makeStandardWindow(hwnd));
            long after = support.style(hwnd);
            assertEquals(WS_THICKFRAME, after & WS_THICKFRAME, "sizing frame added");
            assertEquals(WS_MINIMIZEBOX, after & WS_MINIMIZEBOX);
            assertEquals(WS_MAXIMIZEBOX, after & WS_MAXIMIZEBOX);
            Thread.sleep(200);
            int[] window = support.windowRect(hwnd);
            int[] client = support.clientRect(hwnd);
            assertEquals(4, window.length);
            assertArrayEquals(window, client, "the client area is the whole window: no frame is drawn");
            // AWT re-applies its own idea of insets after a style change; JavaFX does not. Only the invariant counts here.
            SwingUtilities.invokeAndWait(() -> frame.setSize(500, 350));
            Thread.sleep(200);
            assertArrayEquals(support.windowRect(hwnd), support.clientRect(hwnd), "resizing keeps the frame invisible");
            assertTrue(support.windowRect(hwnd)[2] - support.windowRect(hwnd)[0] >= 500);
        } finally {
            SwingUtilities.invokeAndWait(frame::dispose);
        }
    }
}
