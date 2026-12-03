package org.example.agent.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Thin Win32 bridge (Java FFM, no native library to ship) used to answer two questions the agent
 * previously could not answer:
 *
 * <ol>
 *   <li>Which Windows session is this process in? A process in Session 0 (service / SYSTEM) cannot
 *       show UI or capture the employee's desktop, no matter what Java/Robot does.</li>
 *   <li>Which top-level windows are on the interactive desktop, so windows opened by a remote
 *       terminal command can be brought in front of the employee's other windows?</li>
 * </ol>
 *
 * Every call degrades gracefully (returns "unknown") on non-Windows hosts or if FFM is unavailable.
 */
public final class WindowsSession {

    private static Logger log() {
        return LoggerFactory.getLogger(WindowsSession.class);
    }

    public record WindowInfo(long hwnd, long pid, String title) {}

    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase().contains("win");

    private static MethodHandle processIdToSessionId;
    private static MethodHandle activeConsoleSessionId;
    private static MethodHandle enumWindows;
    private static MethodHandle isWindowVisible;
    private static MethodHandle getWindowTextLength;
    private static MethodHandle getWindowText;
    private static MethodHandle getWindowThreadProcessId;
    private static MethodHandle getWindow;
    private static MethodHandle getWindowLongPtr;
    private static MethodHandle dwmGetWindowAttribute;
    private static MethodHandle isIconic;
    private static MethodHandle showWindow;
    private static MethodHandle setWindowPos;
    private static MethodHandle getForegroundWindow;
    private static MethodHandle setForegroundWindow;
    private static MethodHandle attachThreadInput;
    private static MethodHandle getCurrentThreadId;
    private static MethodHandle getThreadDesktop;
    private static MethodHandle getUserObjectInformationW;
    private static MethodHandle openDesktopW;
    private static MethodHandle closeDesktop;
    private static MethodHandle createProcessW;
    private static MethodHandle closeHandle;
    private static MethodHandle enumCallbackHandle;
    private static volatile boolean initialised;
    private static volatile boolean available;

    private static final ThreadLocal<List<Long>> ENUM_SINK = new ThreadLocal<>();

    private WindowsSession() {}

    private static synchronized void init() {
        if (initialised) return;
        initialised = true;
        if (!WINDOWS) return;
        try {
            Linker linker = Linker.nativeLinker();
            Arena arena = Arena.global();
            SymbolLookup k32 = SymbolLookup.libraryLookup("kernel32", arena);
            SymbolLookup u32 = SymbolLookup.libraryLookup("user32", arena);
            SymbolLookup dwm = SymbolLookup.libraryLookup("dwmapi", arena);
            ValueLayout.OfInt I = ValueLayout.JAVA_INT;
            ValueLayout.OfLong L = ValueLayout.JAVA_LONG;

            processIdToSessionId = linker.downcallHandle(k32.find("ProcessIdToSessionId").orElseThrow(),
                    FunctionDescriptor.of(I, I, ValueLayout.ADDRESS));
            activeConsoleSessionId = linker.downcallHandle(k32.find("WTSGetActiveConsoleSessionId").orElseThrow(),
                    FunctionDescriptor.of(I));
            getCurrentThreadId = linker.downcallHandle(k32.find("GetCurrentThreadId").orElseThrow(),
                    FunctionDescriptor.of(I));

            enumWindows = linker.downcallHandle(u32.find("EnumWindows").orElseThrow(),
                    FunctionDescriptor.of(I, ValueLayout.ADDRESS, L));
            isWindowVisible = linker.downcallHandle(u32.find("IsWindowVisible").orElseThrow(),
                    FunctionDescriptor.of(I, L));
            getWindowTextLength = linker.downcallHandle(u32.find("GetWindowTextLengthW").orElseThrow(),
                    FunctionDescriptor.of(I, L));
            getWindowText = linker.downcallHandle(u32.find("GetWindowTextW").orElseThrow(),
                    FunctionDescriptor.of(I, L, ValueLayout.ADDRESS, I));
            getWindowThreadProcessId = linker.downcallHandle(u32.find("GetWindowThreadProcessId").orElseThrow(),
                    FunctionDescriptor.of(I, L, ValueLayout.ADDRESS));
            getWindow = linker.downcallHandle(u32.find("GetWindow").orElseThrow(),
                    FunctionDescriptor.of(L, L, I));
            getWindowLongPtr = linker.downcallHandle(u32.find("GetWindowLongPtrW").orElseThrow(),
                    FunctionDescriptor.of(L, L, I));
            isIconic = linker.downcallHandle(u32.find("IsIconic").orElseThrow(),
                    FunctionDescriptor.of(I, L));
            showWindow = linker.downcallHandle(u32.find("ShowWindow").orElseThrow(),
                    FunctionDescriptor.of(I, L, I));
            setWindowPos = linker.downcallHandle(u32.find("SetWindowPos").orElseThrow(),
                    FunctionDescriptor.of(I, L, L, I, I, I, I, I));
            getForegroundWindow = linker.downcallHandle(u32.find("GetForegroundWindow").orElseThrow(),
                    FunctionDescriptor.of(L));
            setForegroundWindow = linker.downcallHandle(u32.find("SetForegroundWindow").orElseThrow(),
                    FunctionDescriptor.of(I, L));
            attachThreadInput = linker.downcallHandle(u32.find("AttachThreadInput").orElseThrow(),
                    FunctionDescriptor.of(I, I, I, I));
            getThreadDesktop = linker.downcallHandle(u32.find("GetThreadDesktop").orElseThrow(),
                    FunctionDescriptor.of(L, I));
            getUserObjectInformationW = linker.downcallHandle(u32.find("GetUserObjectInformationW").orElseThrow(),
                    FunctionDescriptor.of(I, L, I, ValueLayout.ADDRESS, I, ValueLayout.ADDRESS));
            openDesktopW = linker.downcallHandle(u32.find("OpenDesktopW").orElseThrow(),
                    FunctionDescriptor.of(L, ValueLayout.ADDRESS, I, I, I));
            closeDesktop = linker.downcallHandle(u32.find("CloseDesktop").orElseThrow(),
                    FunctionDescriptor.of(I, L));
            createProcessW = linker.downcallHandle(k32.find("CreateProcessW").orElseThrow(),
                    FunctionDescriptor.of(I, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
                            ValueLayout.ADDRESS, I, I, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
                            ValueLayout.ADDRESS, ValueLayout.ADDRESS));
            closeHandle = linker.downcallHandle(k32.find("CloseHandle").orElseThrow(),
                    FunctionDescriptor.of(I, L));
            dwmGetWindowAttribute = linker.downcallHandle(dwm.find("DwmGetWindowAttribute").orElseThrow(),
                    FunctionDescriptor.of(I, L, I, ValueLayout.ADDRESS, I));

            MethodHandle cb = MethodHandles.lookup().findStatic(WindowsSession.class, "onEnumWindow",
                    MethodType.methodType(int.class, long.class, long.class));
            enumCallbackHandle = cb;
            available = true;
        } catch (Throwable t) {
            available = false;
            log().error("Win32 bridge unavailable", t);
        }
    }

    // ------------------------------------------------------------------ session ids

    /** Windows session id of this process, or -1 if unknown. Session 0 = non-interactive services. */
    public static int currentSessionId() {
        init();
        if (!available) return -1;
        try (Arena a = Arena.ofConfined()) {
            MemorySegment out = a.allocate(ValueLayout.JAVA_INT);
            int ok = (int) processIdToSessionId.invokeExact((int) ProcessHandle.current().pid(), out);
            return ok != 0 ? out.get(ValueLayout.JAVA_INT, 0) : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    /** Session currently attached to the physical console / foreground user, or -1 if none/unknown. */
    public static int activeConsoleSessionId() {
        init();
        if (!available) return -1;
        try {
            int id = (int) activeConsoleSessionId.invokeExact();
            return id == -1 ? -1 : id; // 0xFFFFFFFF == no session
        } catch (Throwable t) {
            return -1;
        }
    }

    /**
     * True when this process can show UI to / capture from a logged-in user's desktop.
     * Session 0 (Windows service, SYSTEM scheduled task) is non-interactive since Windows Vista.
     */
    public static boolean isInteractiveSession() {
        if (!WINDOWS) return true;
        int s = currentSessionId();
        return s != 0; // unknown (-1) is treated as interactive; real failures surface via AWT/Robot errors
    }

    /** Name of the Windows desktop object this thread is attached to (e.g. "Default"), or "unknown". */
    public static String currentDesktopName() {
        if (!WINDOWS) return "non-windows";
        init();
        if (!available) return "unknown";
        try (Arena arena = Arena.ofConfined()) {
            int tid = (int) getCurrentThreadId.invokeExact();
            long hDesk = (long) getThreadDesktop.invokeExact(tid);
            if (hDesk == 0L) return "unknown";
            MemorySegment buf = arena.allocate(512);
            MemorySegment needed = arena.allocate(ValueLayout.JAVA_INT);
            int ok = (int) getUserObjectInformationW.invokeExact(hDesk, 2 /* UOI_NAME */, buf, 512, needed);
            if (ok == 0) return "unknown";
            byte[] raw = buf.toArray(ValueLayout.JAVA_BYTE);
            String s = new String(raw, StandardCharsets.UTF_16LE);
            int nul = s.indexOf('\0');
            return nul >= 0 ? s.substring(0, nul) : s;
        } catch (Throwable t) {
            return "unknown";
        }
    }

    /** True if running on the logged-in user's visible desktop ("Default"). */
    public static boolean isOnDefaultDesktop() {
        if (!WINDOWS) return true;
        String name = currentDesktopName();
        return "Default".equalsIgnoreCase(name) || "unknown".equalsIgnoreCase(name);
    }

    /**
     * When started from an automated runner on a secondary hidden desktop (such as WinSta0\exebox-*)
     * inside an interactive user session, re-launches the agent onto WinSta0\Default so consent dialogs,
     * ScreenCaptureService, and Terminal GUI windows appear on the employee's real screen.
     */
    public static boolean relaunchSelfOnDefaultDesktop() {
        if (!WINDOWS || Boolean.getBoolean("agent.desktop.relaunched")) return false;
        init();
        if (!available) return false;
        if (currentSessionId() == 0 || isOnDefaultDesktop()) return false;

        try (Arena arena = Arena.ofConfined()) {
            MemorySegment defName = toUtf16Null(arena, "Default");
            long hDesk = (long) openDesktopW.invokeExact(defName, 0, 0, 0x0100 | 0x0080 | 0x0002);
            if (hDesk == 0L) {
                return false;
            }
            int ignored = (int) closeDesktop.invokeExact(hDesk);

            ProcessHandle.Info info = ProcessHandle.current().info();
            Optional<String> cmdOpt = info.command();
            if (cmdOpt.isEmpty()) return false;

            StringBuilder cmdLine = new StringBuilder();
            cmdLine.append('"').append(cmdOpt.get()).append('"');
            String[] args = info.arguments().orElse(new String[0]);
            boolean injectedProp = false;
            for (String a : args) {
                if (!injectedProp && ("-jar".equals(a) || "-cp".equals(a) || "-classpath".equals(a))) {
                    cmdLine.append(" -Dagent.desktop.relaunched=true");
                    injectedProp = true;
                }
                cmdLine.append(' ').append(quoteWinArg(a));
            }
            if (!injectedProp && !cmdOpt.get().toLowerCase().endsWith(".exe")) {
                cmdLine.append(" -Dagent.desktop.relaunched=true");
            }
            if (args.length == 0 && cmdOpt.get().toLowerCase().endsWith("java.exe")) {
                // Fallback if ProcessHandle omitted arguments
                String cp = System.getProperty("java.class.path", "");
                String sunCmd = System.getProperty("sun.java.command", "org.example.agent.AgentApplication").trim();
                if (!cp.isBlank()) {
                    cmdLine.append(" -Dagent.desktop.relaunched=true");
                    if (sunCmd.equals(cp) || sunCmd.startsWith(cp + " ")) {
                        cmdLine.append(" -jar ").append(quoteWinArg(cp));
                        if (sunCmd.length() > cp.length()) {
                            cmdLine.append(sunCmd.substring(cp.length()));
                        }
                    } else {
                        cmdLine.append(" -cp ").append(quoteWinArg(cp)).append(' ').append(sunCmd);
                    }
                }
            }

            MemorySegment cmdSeg = toUtf16Null(arena, cmdLine.toString());
            MemorySegment desktopSeg = toUtf16Null(arena, "WinSta0\\Default");
            MemorySegment cwdSeg = toUtf16Null(arena, new File(".").getAbsolutePath());

            MemorySegment si = arena.allocate(104);
            si.fill((byte) 0);
            si.set(ValueLayout.JAVA_INT, 0, 104); // cb = sizeof(STARTUPINFOW)
            si.set(ValueLayout.ADDRESS, 16, desktopSeg); // lpDesktop

            MemorySegment pi = arena.allocate(24);
            pi.fill((byte) 0);

            final int CREATE_NO_WINDOW = 0x08000000;
            final int CREATE_BREAKAWAY_FROM_JOB = 0x01000000;
            int ok = (int) createProcessW.invokeExact(
                    MemorySegment.NULL, cmdSeg, MemorySegment.NULL, MemorySegment.NULL,
                    0, CREATE_NO_WINDOW | CREATE_BREAKAWAY_FROM_JOB, MemorySegment.NULL, cwdSeg, si, pi);
            if (ok == 0) {
                pi.fill((byte) 0);
                ok = (int) createProcessW.invokeExact(
                        MemorySegment.NULL, cmdSeg, MemorySegment.NULL, MemorySegment.NULL,
                        0, CREATE_NO_WINDOW, MemorySegment.NULL, cwdSeg, si, pi);
            }
            if (ok == 0) {
                return false;
            }
            long hProc = pi.get(ValueLayout.JAVA_LONG, 0);
            long hThread = pi.get(ValueLayout.JAVA_LONG, 8);
            int childPid = pi.get(ValueLayout.JAVA_INT, 16);
            if (hThread != 0L) { int c1 = (int) closeHandle.invokeExact(hThread); }
            if (hProc != 0L) { int c2 = (int) closeHandle.invokeExact(hProc); }
            log().info("Relaunched agent (PID {}) directly onto WinSta0\\Default (previous desktop was '{}').",
                    childPid, currentDesktopName());
            if (Boolean.getBoolean("agent.desktop.wait")) {
                ProcessHandle.of(childPid & 0xFFFFFFFFL).ifPresent(ph -> ph.onExit().join());
            }
            return true;
        } catch (Throwable t) {
            log().error("Failed to relaunch onto WinSta0\\Default", t);
            return false;
        }
    }

    /** Brings the visible window belonging to {@code pid} to the front of the employee's desktop. */
    public static boolean bringProcessWindowToFront(long pid) {
        if (!WINDOWS || pid <= 0) return false;
        for (int attempt = 0; attempt < 6; attempt++) {
            for (WindowInfo w : listUserWindows()) {
                if (w.pid() == pid) {
                    return bringToFront(w.hwnd());
                }
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return false;
    }

    private static MemorySegment toUtf16Null(Arena arena, String s) {
        byte[] bytes = (s + "\0").getBytes(StandardCharsets.UTF_16LE);
        MemorySegment seg = arena.allocate(bytes.length);
        seg.copyFrom(MemorySegment.ofArray(bytes));
        return seg;
    }

    private static String quoteWinArg(String a) {
        if (a == null) return "\"\"";
        if (!a.isEmpty() && a.indexOf(' ') < 0 && a.indexOf('\t') < 0 && a.indexOf('"') < 0) {
            return a;
        }
        return "\"" + a.replace("\"", "\\\"") + "\"";
    }

    public static String describe() {
        return "sessionId=" + currentSessionId() + ", activeConsoleSessionId=" + activeConsoleSessionId()
                + ", desktop=" + currentDesktopName()
                + ", interactive=" + isInteractiveSession()
                + ", user=" + System.getProperty("user.name");
    }

    // ------------------------------------------------------------------ windows

    @SuppressWarnings("unused") // invoked via upcall
    private static int onEnumWindow(long hwnd, long lParam) {
        List<Long> sink = ENUM_SINK.get();
        if (sink != null) sink.add(hwnd);
        return 1;
    }

    /** Visible, titled, un-owned, non-tool top-level windows on the current desktop (front to back). */
    public static List<WindowInfo> listUserWindows() {
        init();
        List<WindowInfo> result = new ArrayList<>();
        if (!available) return result;
        List<Long> handles = new ArrayList<>();
        ENUM_SINK.set(handles);
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment stub = Linker.nativeLinker().upcallStub(enumCallbackHandle,
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG), arena);
            int ignored = (int) enumWindows.invokeExact(stub, 0L);
            for (long h : handles) {
                if ((int) isWindowVisible.invokeExact(h) == 0) continue;
                if ((long) getWindow.invokeExact(h, 4 /* GW_OWNER */) != 0L) continue;
                long ex = (long) getWindowLongPtr.invokeExact(h, -20 /* GWL_EXSTYLE */);
                if ((ex & 0x00000080L) != 0) continue; // WS_EX_TOOLWINDOW
                MemorySegment cloaked = arena.allocate(ValueLayout.JAVA_INT);
                int hr = (int) dwmGetWindowAttribute.invokeExact(h, 14 /* DWMWA_CLOAKED */, cloaked, 4);
                if (hr == 0 && cloaked.get(ValueLayout.JAVA_INT, 0) != 0) continue;
                int len = (int) getWindowTextLength.invokeExact(h);
                if (len <= 0) continue;
                MemorySegment buf = arena.allocate((len + 2L) * 2);
                int n = (int) getWindowText.invokeExact(h, buf, len + 1);
                String title = new String(buf.toArray(ValueLayout.JAVA_BYTE), 0, Math.max(0, n) * 2,
                        java.nio.charset.StandardCharsets.UTF_16LE);
                MemorySegment pidSeg = arena.allocate(ValueLayout.JAVA_INT);
                int tid = (int) getWindowThreadProcessId.invokeExact(h, pidSeg);
                result.add(new WindowInfo(h, pidSeg.get(ValueLayout.JAVA_INT, 0) & 0xFFFFFFFFL, title));
            }
        } catch (Throwable t) {
            log().error("listUserWindows failed", t);
        } finally {
            ENUM_SINK.remove();
        }
        return result;
    }

    public static Set<Long> windowHandles() {
        Set<Long> set = new HashSet<>();
        for (WindowInfo w : listUserWindows()) set.add(w.hwnd());
        return set;
    }

    /**
     * Brings a window in front of the employee's other windows. A background process is normally
     * denied foreground activation (foreground lock), which makes freshly launched apps open
     * <em>behind</em> the window the employee is working in. Toggling TOPMOST changes z-order
     * without needing activation rights; the AttachThreadInput path additionally tries to give it
     * focus. Both are best effort. Returns true if the window ended up foreground.
     */
    public static boolean bringToFront(long hwnd) {
        init();
        if (!available) return false;
        try {
            if ((int) isIconic.invokeExact(hwnd) != 0) {
                int r = (int) showWindow.invokeExact(hwnd, 9 /* SW_RESTORE */);
            }
            long ex = (long) getWindowLongPtr.invokeExact(hwnd, -20 /* GWL_EXSTYLE */);
            boolean wasTopMost = (ex & 0x00000008L) != 0; // WS_EX_TOPMOST
            final int NOMOVE_NOSIZE_NOACTIVATE = 0x0001 | 0x0002 | 0x0010;
            int a = (int) setWindowPos.invokeExact(hwnd, -1L /* HWND_TOPMOST */, 0, 0, 0, 0, NOMOVE_NOSIZE_NOACTIVATE);
            if (!wasTopMost) {
                int b = (int) setWindowPos.invokeExact(hwnd, -2L /* HWND_NOTOPMOST */, 0, 0, 0, 0, NOMOVE_NOSIZE_NOACTIVATE);
            }

            long fg = (long) getForegroundWindow.invokeExact();
            if (fg != hwnd) {
                MemorySegment dummy;
                try (Arena arena = Arena.ofConfined()) {
                    dummy = arena.allocate(ValueLayout.JAVA_INT);
                    int fgThread = (fg != 0L) ? (int) getWindowThreadProcessId.invokeExact(fg, dummy) : 0;
                    int me = (int) getCurrentThreadId.invokeExact();
                    boolean attached = fgThread != 0 && fgThread != me
                            && (int) attachThreadInput.invokeExact(me, fgThread, 1) != 0;
                    int sf = (int) setForegroundWindow.invokeExact(hwnd);
                    if (attached) {
                        int d = (int) attachThreadInput.invokeExact(me, fgThread, 0);
                    }
                }
            }
            return (long) getForegroundWindow.invokeExact() == hwnd;
        } catch (Throwable t) {
            log().error("bringToFront failed", t);
            return false;
        }
    }
}
