package com.aresstack.aitrader.adapter.windows;

/**
 * Notices of the operating system: what appears at the edge of the screen even while the program is minimized or
 * behind other windows. Where the system offers none, nothing is shown and {@link #available()} says so.
 */
public interface SystemNotices extends AutoCloseable {
    boolean available();

    /** Why there are none, in words for the user; empty when there are. */
    String unavailableReason();

    /**
     * Shows a notice. Returns at once; may be called from any thread.
     *
     * @param clicked called when the user clicks on it, on a thread of the system; may be null
     */
    void show(String title, String text, Runnable clicked);

    /** Takes away what is left on the screen and in the task bar. */
    @Override void close();

    /** Shows nothing. */
    static SystemNotices none(String reason) {
        return new SystemNotices() {
            @Override public boolean available() { return false; }
            @Override public String unavailableReason() { return reason; }
            @Override public void show(String title, String text, Runnable clicked) { }
            @Override public void close() { }
        };
    }
}
