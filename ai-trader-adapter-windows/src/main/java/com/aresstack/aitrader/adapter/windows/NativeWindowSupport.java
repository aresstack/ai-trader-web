package com.aresstack.aitrader.adapter.windows;

/**
 * What the desktop needs from the operating system to let an undecorated JavaFX window take
 * part in the native window management: find its handle, give it the styles a standard window
 * has without showing a frame, and move it through the system's own move loop so tools such
 * as Windows Snap and PowerToys FancyZones see a regular drag.
 */
public interface NativeWindowSupport {
    /** True when the implementation can act on this machine and JVM. */
    boolean available();

    /** Why it is not available, for the diagnostic log; empty when it is. */
    String unavailableReason();

    /** The handle of the top-level window with exactly this title, 0 when there is none. */
    long findWindow(String title);

    /**
     * Give the window the styles of a standard window (sizing frame, minimize and maximize
     * boxes) while keeping its client area the whole window, so nothing visible changes.
     */
    boolean makeStandardWindow(long hwnd);

    /** Start the system's move loop for the window; returns when the user released the button. */
    boolean beginMove(long hwnd);

    /** The window style bits, for diagnostics and tests. */
    long style(long hwnd);

    /** Left, top, right, bottom of the window in screen pixels; empty array when unknown. */
    int[] windowRect(long hwnd);

    /** Left, top, right, bottom of the client area in screen pixels; empty array when unknown. */
    int[] clientRect(long hwnd);

    /**
     * Tell the task bar that this process is a program of its own with this identity. Without it
     * Windows files every program started through {@code java.exe} or {@code javaw.exe} under
     * Java: one shared task bar button, the Java icon when grouped. Call before the first window.
     */
    default boolean identifyProcess(String identity) {
        return false;
    }

    /**
     * Put the program icon on the window itself and on its window class, straight through Windows.
     * The task bar asks the window for its icon and takes the system's blank one when it gets no
     * answer; the class icon is what it falls back to, so the program's picture is there in both places.
     *
     * @return what was found and done, for the diagnostic log
     */
    default IconState applyIcon(long hwnd, IconPictures pictures) {
        return IconState.NOTHING;
    }

    /**
     * How large Windows draws on the main screen, as the user has set it there: 1.5 for 150 %. It can be asked
     * before the first window. 0 when it is not known.
     */
    default double mainScreenScale() {
        return 0;
    }

    /**
     * Pass the right to come to the front on to another process. Windows gives it to the program in use only, so
     * that no window pushes itself between the user and their work.
     */
    default boolean letComeUp(long process) {
        return false;
    }

    /** What {@link #applyIcon} found on the window before and whether it set the icon. */
    record IconState(boolean hadIconBefore, boolean windowIconSet, boolean classIconSet) {
        public static final IconState NOTHING = new IconState(false, false, false);
    }

    /** Implementation that does nothing, for other operating systems. */
    NativeWindowSupport NONE = new NativeWindowSupport() {
        @Override public boolean available() { return false; }
        @Override public String unavailableReason() { return "Keine native Fensterverwaltung auf diesem System."; }
        @Override public long findWindow(String title) { return 0; }
        @Override public boolean makeStandardWindow(long hwnd) { return false; }
        @Override public boolean beginMove(long hwnd) { return false; }
        @Override public long style(long hwnd) { return 0; }
        @Override public int[] windowRect(long hwnd) { return new int[0]; }
        @Override public int[] clientRect(long hwnd) { return new int[0]; }
    };
}
