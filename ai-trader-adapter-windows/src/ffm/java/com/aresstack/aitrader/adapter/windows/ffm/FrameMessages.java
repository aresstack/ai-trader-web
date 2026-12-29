package com.aresstack.aitrader.adapter.windows.ffm;

/**
 * Which window messages would make Windows paint a frame of its own. A window with a sizing
 * frame but no visible one (the whole window is client area) still gets that frame painted by
 * the default window procedure: on every change of the active window ({@code WM_NCACTIVATE}),
 * on {@code WM_NCPAINT} and through two undocumented theme messages. It is drawn straight over
 * the window's edge in the system's light colours and stays until JavaFX paints its next frame,
 * which on a dark theme shows as a white border flashing up.
 */
final class FrameMessages {
    static final int WM_NCPAINT = 0x0085;
    static final int WM_NCACTIVATE = 0x0086;
    /** Undocumented: the theme engine drawing caption and frame. */
    static final int WM_NCUAHDRAWCAPTION = 0x00AE;
    static final int WM_NCUAHDRAWFRAME = 0x00AF;

    private FrameMessages() {
    }

    /** Messages that only paint the frame; they are answered with 0 and go no further. */
    static boolean paintsFrame(int message) {
        return message == WM_NCPAINT || message == WM_NCUAHDRAWCAPTION || message == WM_NCUAHDRAWFRAME;
    }

    /**
     * The lParam to pass on. The activation itself must reach the default procedure, or the window
     * could not be left any more; with -1 it changes the state and paints nothing.
     */
    static long lParam(int message, long lParam) {
        return message == WM_NCACTIVATE ? -1L : lParam;
    }
}
