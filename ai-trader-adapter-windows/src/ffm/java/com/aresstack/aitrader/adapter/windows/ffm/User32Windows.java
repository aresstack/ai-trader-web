package com.aresstack.aitrader.adapter.windows.ffm;

import com.aresstack.aitrader.adapter.windows.IconPictures;
import com.aresstack.aitrader.adapter.windows.NativeWindowSupport;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Win32 through the Foreign Function & Memory API, no JNA, no JNI, no own DLL. Three things
 * happen here for an undecorated JavaFX window:
 *
 * <ol>
 *   <li>{@link #makeStandardWindow(long)} adds {@code WS_THICKFRAME}, {@code WS_MINIMIZEBOX} and
 *       {@code WS_MAXIMIZEBOX}; FancyZones only zones popup windows that carry them. The window
 *       procedure is subclassed so {@code WM_NCCALCSIZE} keeps the client area the whole window:
 *       the frame exists for Windows but is never drawn, and DWM's thin border is switched off.</li>
 *   <li>{@link #beginMove(long)} releases the mouse capture and sends {@code WM_NCLBUTTONDOWN}
 *       with {@code HTCAPTION}: Windows runs its own move loop, raises {@code
 *       EVENT_SYSTEM_MOVESIZESTART/END}, and FancyZones and Snap react as they do for any window.</li>
 *   <li>A maximized window (Win+Up, Snap) is inset by the frame thickness for its DPI so the
 *       content does not run off the monitor.</li>
 *   <li>Windows never paints the frame itself, see {@link FrameMessages}: without that it draws
 *       its own light frame over the window's edge each time the window gains or loses the focus.</li>
 * </ol>
 */
public final class User32Windows implements NativeWindowSupport {
    private static final int GWL_STYLE = -16;
    private static final int GWLP_WNDPROC = -4;
    private static final long WS_MAXIMIZEBOX = 0x00010000L;
    private static final long WS_MINIMIZEBOX = 0x00020000L;
    private static final long WS_THICKFRAME = 0x00040000L;
    private static final int WM_NCCALCSIZE = 0x0083;
    private static final int WM_NCLBUTTONDOWN = 0x00A1;
    private static final int HTCAPTION = 2;
    private static final int SWP_FRAMECHANGED_NO_MOVE_SIZE = 0x0001 | 0x0002 | 0x0004 | 0x0010 | 0x0020;
    private static final int SM_CXSIZEFRAME = 32;
    private static final int SM_CYSIZEFRAME = 33;
    private static final int SM_CXPADDEDBORDER = 92;
    private static final int WM_GETICON = 0x007F;
    private static final int WM_SETICON = 0x0080;
    private static final long ICON_SMALL = 0L;
    private static final long ICON_BIG = 1L;
    private static final int GCLP_HICON = -14;
    private static final int GCLP_HICONSM = -34;
    private static final int SM_CXICON = 11;
    private static final int SM_CXSMICON = 49;
    private static final int ICON_VERSION = 0x00030000;
    private static final int MONITOR_DEFAULTTOPRIMARY = 1;
    private static final int MDT_EFFECTIVE_DPI = 0;
    private static final double DPI_AT_100_PERCENT = 96;
    private static final MemoryLayout POINT = MemoryLayout.structLayout(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT);
    private static final int DWMWA_BORDER_COLOR = 34;
    private static final int DWMWA_COLOR_NONE = 0xFFFFFFFE;

    private final Linker linker = Linker.nativeLinker();
    private final Arena arena = Arena.ofAuto();
    private final Map<Long, Long> originalProcedures = new ConcurrentHashMap<>();
    private final Map<Long, MemorySegment> subclassStubs = new ConcurrentHashMap<>();
    private final Map<Integer, Long> icons = new ConcurrentHashMap<>();
    private final String reason;
    private MethodHandle findWindow;
    private MethodHandle releaseCapture;
    private MethodHandle sendMessage;
    private MethodHandle getWindowLongPtr;
    private MethodHandle setWindowLongPtr;
    private MethodHandle setWindowPos;
    private MethodHandle callWindowProc;
    private MethodHandle getWindowRect;
    private MethodHandle getClientRect;
    private MethodHandle clientToScreen;
    private MethodHandle isZoomed;
    private MethodHandle getDpiForWindow;
    private MethodHandle getSystemMetricsForDpi;
    private MethodHandle dwmSetWindowAttribute;
    private MethodHandle setAppUserModelId;
    private MethodHandle createIconFromResource;
    private MethodHandle setClassLongPtr;
    private MethodHandle getSystemMetrics;
    private MethodHandle monitorFromPoint;
    private MethodHandle getDpiForMonitor;
    private MethodHandle allowSetForegroundWindow;

    public User32Windows() {
        String failure = "";
        try {
            SymbolLookup user32 = SymbolLookup.libraryLookup("user32.dll", arena);
            findWindow = bind(user32, "FindWindowW", FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
            releaseCapture = bind(user32, "ReleaseCapture", FunctionDescriptor.of(ValueLayout.JAVA_INT));
            sendMessage = bind(user32, "SendMessageW", FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
                    ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG));
            getWindowLongPtr = bind(user32, "GetWindowLongPtrW", FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
            setWindowLongPtr = bind(user32, "SetWindowLongPtrW", FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
                    ValueLayout.JAVA_LONG));
            setWindowPos = bind(user32, "SetWindowPos", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
                    ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
            callWindowProc = bind(user32, "CallWindowProcW", FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
                    ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG));
            getWindowRect = bind(user32, "GetWindowRect", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
            getClientRect = bind(user32, "GetClientRect", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
            clientToScreen = bind(user32, "ClientToScreen", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
            isZoomed = bind(user32, "IsZoomed", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
            getDpiForWindow = bind(user32, "GetDpiForWindow", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
            getSystemMetricsForDpi = bind(user32, "GetSystemMetricsForDpi", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
            try {
                createIconFromResource = bind(user32, "CreateIconFromResourceEx", FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS,
                        ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
                setClassLongPtr = bind(user32, "SetClassLongPtrW", FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
                        ValueLayout.JAVA_LONG));
                getSystemMetrics = bind(user32, "GetSystemMetrics", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
            } catch (RuntimeException noIcons) {
                createIconFromResource = null;
            }
            try {
                SymbolLookup dwmapi = SymbolLookup.libraryLookup("dwmapi.dll", arena);
                dwmSetWindowAttribute = bind(dwmapi, "DwmSetWindowAttribute", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS,
                        ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
            } catch (RuntimeException noDwm) {
                dwmSetWindowAttribute = null;
            }
            try {
                SymbolLookup shell32 = SymbolLookup.libraryLookup("shell32.dll", arena);
                setAppUserModelId = bind(shell32, "SetCurrentProcessExplicitAppUserModelID", FunctionDescriptor.of(ValueLayout.JAVA_INT,
                        ValueLayout.ADDRESS));
            } catch (RuntimeException noShell) {
                setAppUserModelId = null;
            }
            try {
                SymbolLookup shcore = SymbolLookup.libraryLookup("shcore.dll", arena);
                monitorFromPoint = bind(user32, "MonitorFromPoint", FunctionDescriptor.of(ValueLayout.ADDRESS, POINT, ValueLayout.JAVA_INT));
                getDpiForMonitor = bind(shcore, "GetDpiForMonitor", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS,
                        ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
            } catch (RuntimeException noScale) {
                getDpiForMonitor = null;
            }
            try {
                allowSetForegroundWindow = bind(user32, "AllowSetForegroundWindow", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
            } catch (RuntimeException notThere) {
                allowSetForegroundWindow = null;
            }
        } catch (RuntimeException | LinkageError problem) {
            failure = "Win32-Funktionen nicht gebunden: " + problem;
        }
        reason = failure;
    }

    private MethodHandle bind(SymbolLookup lookup, String name, FunctionDescriptor descriptor) {
        MemorySegment symbol = lookup.find(name).orElseThrow(() -> new IllegalStateException(name + " fehlt"));
        return linker.downcallHandle(symbol, descriptor);
    }

    @Override public boolean available() {
        return reason.isEmpty();
    }

    @Override public String unavailableReason() {
        return reason;
    }

    private static MemorySegment handle(long hwnd) {
        return MemorySegment.ofAddress(hwnd);
    }

    @Override public long findWindow(String title) {
        if (!available() || title == null || title.isEmpty()) return 0;
        try (Arena local = Arena.ofConfined()) {
            MemorySegment text = utf16(local, title);
            MemorySegment found = (MemorySegment) findWindow.invokeExact(MemorySegment.NULL, text);
            return found.address();
        } catch (Throwable failure) {
            return 0;
        }
    }

    /** A null-terminated UTF-16 string as Windows' W functions expect it. */
    private static MemorySegment utf16(Arena local, String text) {
        MemorySegment segment = local.allocate((long) (text.length() + 1) * 2, 2);
        for (int i = 0; i < text.length(); i++) segment.setAtIndex(ValueLayout.JAVA_CHAR, i, text.charAt(i));
        segment.setAtIndex(ValueLayout.JAVA_CHAR, text.length(), (char) 0);
        return segment;
    }

    @Override public boolean makeStandardWindow(long hwnd) {
        if (!available() || hwnd == 0) return false;
        try {
            if (!originalProcedures.containsKey(hwnd)) subclass(hwnd);
            long style = (long) getWindowLongPtr.invokeExact(handle(hwnd), GWL_STYLE);
            long wanted = style | WS_THICKFRAME | WS_MINIMIZEBOX | WS_MAXIMIZEBOX;
            if (wanted != style) {
                long ignored = (long) setWindowLongPtr.invokeExact(handle(hwnd), GWL_STYLE, wanted);
            }
            int moved = (int) setWindowPos.invokeExact(handle(hwnd), MemorySegment.NULL, 0, 0, 0, 0, SWP_FRAMECHANGED_NO_MOVE_SIZE);
            hideDwmBorder(hwnd);
            return moved != 0;
        } catch (Throwable failure) {
            return false;
        }
    }

    /** DWM paints a one pixel border around framed windows on Windows 11; none is wanted here. */
    private void hideDwmBorder(long hwnd) {
        if (dwmSetWindowAttribute == null) return;
        try (Arena local = Arena.ofConfined()) {
            MemorySegment value = local.allocate(ValueLayout.JAVA_INT);
            value.set(ValueLayout.JAVA_INT, 0, DWMWA_COLOR_NONE);
            int ignored = (int) dwmSetWindowAttribute.invokeExact(handle(hwnd), DWMWA_BORDER_COLOR, value, 4);
        } catch (Throwable ignored) {
            // Older Windows without the attribute keep their border; the sizing frame itself is still invisible.
        }
    }

    /** Replace the window procedure with one that keeps the whole window as client area. */
    private void subclass(long hwnd) throws Throwable {
        MethodHandle target = MethodHandles.lookup().findVirtual(User32Windows.class, "windowProcedure",
                MethodType.methodType(long.class, MemorySegment.class, int.class, long.class, long.class)).bindTo(this);
        FunctionDescriptor descriptor = FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
                ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG);
        MemorySegment stub = linker.upcallStub(target, descriptor, arena);
        long original = (long) setWindowLongPtr.invokeExact(handle(hwnd), GWLP_WNDPROC, stub.address());
        originalProcedures.put(hwnd, original);
        subclassStubs.put(hwnd, stub);
    }

    /** The subclass procedure: no non-client area, inset when maximized, everything else as before. */
    @SuppressWarnings("unused")
    long windowProcedure(MemorySegment hwnd, int message, long wParam, long lParam) {
        long original = originalProcedures.getOrDefault(hwnd.address(), 0L);
        try {
            if (message == WM_NCCALCSIZE && lParam != 0) {
                // wParam TRUE: NCCALCSIZE_PARAMS whose first RECT is the proposed window rect; FALSE: a RECT. Same offset.
                MemorySegment rect = MemorySegment.ofAddress(lParam).reinterpret(16);
                int zoomed = (int) isZoomed.invokeExact(hwnd);
                if (zoomed != 0) {
                    int dpi = (int) getDpiForWindow.invokeExact(hwnd);
                    int padded = (int) getSystemMetricsForDpi.invokeExact(SM_CXPADDEDBORDER, dpi);
                    int frameX = (int) getSystemMetricsForDpi.invokeExact(SM_CXSIZEFRAME, dpi) + padded;
                    int frameY = (int) getSystemMetricsForDpi.invokeExact(SM_CYSIZEFRAME, dpi) + padded;
                    rect.set(ValueLayout.JAVA_INT, 0, rect.get(ValueLayout.JAVA_INT, 0) + frameX);
                    rect.set(ValueLayout.JAVA_INT, 4, rect.get(ValueLayout.JAVA_INT, 4) + frameY);
                    rect.set(ValueLayout.JAVA_INT, 8, rect.get(ValueLayout.JAVA_INT, 8) - frameX);
                    rect.set(ValueLayout.JAVA_INT, 12, rect.get(ValueLayout.JAVA_INT, 12) - frameY);
                }
                return 0;
            }
            if (FrameMessages.paintsFrame(message)) return 0;
            return (long) callWindowProc.invokeExact(handle(original), hwnd, message, wParam, FrameMessages.lParam(message, lParam));
        } catch (Throwable failure) {
            return 0;
        }
    }

    @Override public boolean identifyProcess(String identity) {
        if (!available() || setAppUserModelId == null || identity == null || identity.isEmpty()) return false;
        try (Arena local = Arena.ofConfined()) {
            // S_OK is 0; the identity then holds for every window this process opens afterwards.
            int result = (int) setAppUserModelId.invokeExact(utf16(local, identity));
            return result == 0;
        } catch (Throwable failure) {
            return false;
        }
    }

    @Override public boolean letComeUp(long process) {
        if (!available() || allowSetForegroundWindow == null) return false;
        try {
            return (int) allowSetForegroundWindow.invokeExact((int) process) != 0;
        } catch (Throwable failure) {
            return false;
        }
    }

    @Override public double mainScreenScale() {
        if (!available() || getDpiForMonitor == null) return 0;
        try (Arena local = Arena.ofConfined()) {
            // The point 0, 0 lies on the main screen.
            MemorySegment monitor = (MemorySegment) monitorFromPoint.invokeExact(local.allocate(POINT), MONITOR_DEFAULTTOPRIMARY);
            MemorySegment across = local.allocate(ValueLayout.JAVA_INT);
            MemorySegment down = local.allocate(ValueLayout.JAVA_INT);
            int result = (int) getDpiForMonitor.invokeExact(monitor, MDT_EFFECTIVE_DPI, across, down);
            return result == 0 ? across.get(ValueLayout.JAVA_INT, 0) / DPI_AT_100_PERCENT : 0;
        } catch (Throwable failure) {
            return 0;
        }
    }

    @Override public IconState applyIcon(long hwnd, IconPictures pictures) {
        if (!available() || hwnd == 0 || createIconFromResource == null || pictures == null || pictures.isEmpty()) return IconState.NOTHING;
        try {
            boolean before = (long) sendMessage.invokeExact(handle(hwnd), WM_GETICON, ICON_BIG, 0L) != 0;
            long big = icon(pictures, (int) getSystemMetrics.invokeExact(SM_CXICON));
            long small = icon(pictures, (int) getSystemMetrics.invokeExact(SM_CXSMICON));
            boolean window = false;
            boolean windowClass = false;
            if (big != 0) {
                long ignored = (long) sendMessage.invokeExact(handle(hwnd), WM_SETICON, ICON_BIG, big);
                long previous = (long) setClassLongPtr.invokeExact(handle(hwnd), GCLP_HICON, big);
                window = true;
                windowClass = true;
            }
            if (small != 0) {
                long ignored = (long) sendMessage.invokeExact(handle(hwnd), WM_SETICON, ICON_SMALL, small);
                long previous = (long) setClassLongPtr.invokeExact(handle(hwnd), GCLP_HICONSM, small);
            }
            return new IconState(before, window, windowClass);
        } catch (Throwable failure) {
            return IconState.NOTHING;
        }
    }

    /** An icon handle from the PNG that serves this size; kept for the life of the process, as the class uses it. */
    private long icon(IconPictures pictures, int wanted) throws Throwable {
        int size = wanted <= 0 ? 32 : wanted;
        byte[] png = pictures.pictureFor(size);
        if (png.length == 0) return 0;
        Long known = icons.get(size);
        if (known != null) return known;
        try (Arena local = Arena.ofConfined()) {
            MemorySegment bytes = local.allocate(png.length);
            MemorySegment.copy(png, 0, bytes, ValueLayout.JAVA_BYTE, 0, png.length);
            // Windows reads PNG data here since Vista and scales it to the size asked for.
            MemorySegment created = (MemorySegment) createIconFromResource.invokeExact(bytes, png.length, 1, ICON_VERSION, size, size, 0);
            long handle = created.address();
            if (handle != 0) icons.put(size, handle);
            return handle;
        }
    }

    @Override public boolean beginMove(long hwnd) {
        if (!available() || hwnd == 0) return false;
        try {
            int ignored = (int) releaseCapture.invokeExact();
            long result = (long) sendMessage.invokeExact(handle(hwnd), WM_NCLBUTTONDOWN, (long) HTCAPTION, 0L);
            return true;
        } catch (Throwable failure) {
            return false;
        }
    }

    @Override public long style(long hwnd) {
        if (!available() || hwnd == 0) return 0;
        try {
            return (long) getWindowLongPtr.invokeExact(handle(hwnd), GWL_STYLE);
        } catch (Throwable failure) {
            return 0;
        }
    }

    @Override public int[] windowRect(long hwnd) {
        if (!available() || hwnd == 0) return new int[0];
        try (Arena local = Arena.ofConfined()) {
            MemorySegment rect = local.allocate(16, 4);
            int ok = (int) getWindowRect.invokeExact(handle(hwnd), rect);
            return ok == 0 ? new int[0] : ints(rect);
        } catch (Throwable failure) {
            return new int[0];
        }
    }

    @Override public int[] clientRect(long hwnd) {
        if (!available() || hwnd == 0) return new int[0];
        try (Arena local = Arena.ofConfined()) {
            MemorySegment rect = local.allocate(16, 4);
            int ok = (int) getClientRect.invokeExact(handle(hwnd), rect);
            if (ok == 0) return new int[0];
            MemorySegment origin = local.allocate(8, 4);
            origin.set(ValueLayout.JAVA_INT, 0, 0);
            origin.set(ValueLayout.JAVA_INT, 4, 0);
            int converted = (int) clientToScreen.invokeExact(handle(hwnd), origin);
            int[] values = ints(rect);
            if (converted != 0) {
                int dx = origin.get(ValueLayout.JAVA_INT, 0);
                int dy = origin.get(ValueLayout.JAVA_INT, 4);
                values[0] += dx;
                values[2] += dx;
                values[1] += dy;
                values[3] += dy;
            }
            return values;
        } catch (Throwable failure) {
            return new int[0];
        }
    }

    private static int[] ints(MemorySegment rect) {
        return new int[] {rect.get(ValueLayout.JAVA_INT, 0), rect.get(ValueLayout.JAVA_INT, 4), rect.get(ValueLayout.JAVA_INT, 8),
                rect.get(ValueLayout.JAVA_INT, 12)};
    }
}
