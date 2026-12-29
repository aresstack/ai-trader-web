package com.aresstack.aitrader.adapter.windows.ffm;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FrameMessagesTest {
    @Test void windowsNeverPaintsAFrameOfItsOwn() {
        assertTrue(FrameMessages.paintsFrame(FrameMessages.WM_NCPAINT));
        assertTrue(FrameMessages.paintsFrame(FrameMessages.WM_NCUAHDRAWCAPTION));
        assertTrue(FrameMessages.paintsFrame(FrameMessages.WM_NCUAHDRAWFRAME));
    }

    @Test void changingTheActiveWindowStillReachesWindowsButPaintsNothing() {
        assertFalse(FrameMessages.paintsFrame(FrameMessages.WM_NCACTIVATE), "swallowing it would keep the window from being left");
        assertEquals(-1L, FrameMessages.lParam(FrameMessages.WM_NCACTIVATE, 0L));
        assertEquals(-1L, FrameMessages.lParam(FrameMessages.WM_NCACTIVATE, 4711L));
    }

    @Test void everythingElsePassesUnchanged() {
        int size = 0x0005;
        assertFalse(FrameMessages.paintsFrame(size));
        assertEquals(4711L, FrameMessages.lParam(size, 4711L));
    }
}
