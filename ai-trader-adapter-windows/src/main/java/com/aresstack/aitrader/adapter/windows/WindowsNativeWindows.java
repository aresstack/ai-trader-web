package com.aresstack.aitrader.adapter.windows;

import java.util.Locale;

/**
 * Entry point of the Windows integration. The Win32 calls live in {@code User32Windows}, which
 * is compiled with the Java 21 preview flag for the Foreign Function & Memory API and loaded
 * here by name: on another operating system, or in a JVM started without {@code --enable-preview},
 * the loading fails and {@link #detect()} reports why instead of breaking the application.
 */
public final class WindowsNativeWindows {
    static final String IMPLEMENTATION = "com.aresstack.aitrader.adapter.windows.ffm.User32Windows";

    private WindowsNativeWindows() {
    }

    /** The working implementation, or {@link NativeWindowSupport#NONE} with the reason recorded. */
    public static NativeWindowSupport detect() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (!os.contains("win")) return unavailable("Keine native Fensterverwaltung auf " + System.getProperty("os.name") + ".");
        try {
            Class<?> type = Class.forName(IMPLEMENTATION, true, WindowsNativeWindows.class.getClassLoader());
            Object instance = type.getConstructor().newInstance();
            NativeWindowSupport support = (NativeWindowSupport) instance;
            return support.available() ? support : unavailable(support.unavailableReason());
        } catch (UnsupportedClassVersionError preview) {
            return unavailable("Die JVM läuft ohne --enable-preview; die native Fensterverwaltung bleibt aus.");
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
            String message = failure.getCause() != null ? failure.getCause().toString() : failure.toString();
            return unavailable("Native Fensterverwaltung nicht ladbar: " + message);
        }
    }

    private static NativeWindowSupport unavailable(String reason) {
        return new NativeWindowSupport() {
            @Override public boolean available() { return false; }
            @Override public String unavailableReason() { return reason; }
            @Override public long findWindow(String title) { return 0; }
            @Override public boolean makeStandardWindow(long hwnd) { return false; }
            @Override public boolean beginMove(long hwnd) { return false; }
            @Override public long style(long hwnd) { return 0; }
            @Override public int[] windowRect(long hwnd) { return new int[0]; }
            @Override public int[] clientRect(long hwnd) { return new int[0]; }
        };
    }
}
