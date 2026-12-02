package org.example.agent.terminal;

import org.example.agent.util.WindowsSession;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Manages an interactive local Windows shell process (PowerShell or CMD)
 * using Java's standard ProcessBuilder with interactive line discipline,
 * local character echoing, backspace erasing, and CRLF handling.
 *
 * <p>GUI launching: the shell is a child of the agent, so it lives in the agent's Windows session. When
 * the agent runs in the employee's logon session (Startup shortcut) every program the admin starts is on
 * the employee's real desktop. Two things used to make that look broken and are handled here:
 * <ul>
 *   <li>PowerShell blocks on GUI programs when its stdout is redirected - fixed by {@code terminal-init.ps1}.</li>
 *   <li>A background process is denied foreground rights, so new windows can open behind the employee's
 *       current window - a watcher raises windows that appear shortly after a command is submitted.</li>
 * </ul>
 */
public class TerminalManager {

    /** How long after an Enter keypress newly appearing windows are attributed to the command. */
    private static final long WINDOW_WATCH_MS = 12_000;

    private final String shellType;
    private final Consumer<String> outputCallback;
    private final Runnable onProcessExit;

    private Process process;
    private OutputStream processInput;
    private Thread outputReaderThread;
    private Thread windowWatcherThread;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean closedByCaller = new AtomicBoolean(false);
    private final StringBuilder lineBuffer = new StringBuilder();

    private volatile long watchWindowsUntil = 0;
    private volatile Set<Long> knownWindows = Set.of();

    public TerminalManager(String shellType, Consumer<String> outputCallback, Runnable onProcessExit) {
        this.shellType = (shellType != null && "cmd".equalsIgnoreCase(shellType)) ? "cmd" : "powershell";
        this.outputCallback = outputCallback;
        this.onProcessExit = onProcessExit;
    }

    /** Loads terminal-init.ps1 and encodes it for powershell -EncodedCommand (UTF-16LE base64). */
    private static String loadEncodedBootstrap() {
        try (InputStream in = TerminalManager.class.getResourceAsStream("/terminal-init.ps1")) {
            if (in == null) {
                System.err.println("[TerminalManager] terminal-init.ps1 not found in agent jar; GUI launch fix disabled.");
                return null;
            }
            String script = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
        } catch (Exception e) {
            System.err.println("[TerminalManager] Could not load terminal-init.ps1: " + e.getMessage());
            return null;
        }
    }

    public synchronized boolean start() {
        if (running.get()) {
            return true;
        }

        try {
            ProcessBuilder pb;
            if ("cmd".equals(shellType)) {
                // Launch cmd.exe with /Q (quiet mode: turns command echo off so commands are not echoed twice after our line discipline echoes them)
                pb = new ProcessBuilder("cmd.exe", "/Q");
            } else {
                // Launch powershell.exe as an interactive shell. The bootstrap (-EncodedCommand + -NoExit) installs
                // the GUI-launch hook and then leaves the shell reading commands from stdin as before.
                java.util.List<String> cmd = new java.util.ArrayList<>(java.util.List.of(
                        "powershell.exe", "-NoLogo", "-NoExit", "-ExecutionPolicy", "Bypass"));
                String encoded = loadEncodedBootstrap();
                if (encoded != null) {
                    cmd.add("-EncodedCommand");
                    cmd.add(encoded);
                }
                pb = new ProcessBuilder(cmd);
            }

            // Merge stdout and stderr so admin sees errors inline
            pb.redirectErrorStream(true);

            // Start in user home directory
            String userHome = System.getProperty("user.home");
            if (userHome != null) {
                pb.directory(new java.io.File(userHome));
            }

            process = pb.start();
            final Process startedProcess = process;
            processInput = process.getOutputStream();
            running.set(true);
            System.out.println("[TerminalManager] Started " + shellType + " (pid " + startedProcess.pid()
                    + ") in Windows session: " + WindowsSession.describe());

            // Dedicated async reader thread
            outputReaderThread = new Thread(this::readProcessOutput, "TerminalOutputReader-" + shellType);
            outputReaderThread.setDaemon(true);
            outputReaderThread.start();

            startWindowWatcher();

            // Process exit monitor thread
            Thread exitMonitorThread = new Thread(() -> {
                try {
                    startedProcess.waitFor();
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                } finally {
                    running.set(false);
                    if (onProcessExit != null && !closedByCaller.get()) {
                        onProcessExit.run();
                    }
                }
            }, "TerminalExitMonitor-" + shellType);
            exitMonitorThread.setDaemon(true);
            exitMonitorThread.start();

            return true;
        } catch (Exception e) {
            System.err.println("[TerminalManager] Failed to start shell process: " + e.getMessage());
            e.printStackTrace();
            running.set(false);
            return false;
        }
    }

    /**
     * Handles keyboard input from browser xterm.js:
     * - Handles character-by-character typing with instant echo for CMD
     * - Translates \r (Enter) to \r\n for Windows shell execution
     * - Handles Backspace (\x7f or \b) by sending \b \b back to terminal
     * - Handles Ctrl+C (\x03) to cancel current line
     */
    public synchronized void writeInput(String input) {
        if (!running.get() || processInput == null || input == null) {
            return;
        }

        // A submitted command may open a window: remember what is on screen now so the watcher can tell
        // which windows are new, and attribute them to this command for the next few seconds.
        if (input.indexOf('\r') >= 0 || input.indexOf('\n') >= 0) {
            armWindowWatcher();
        }

        try {
            if ("cmd".equals(shellType)) {
                // CMD interactive line discipline
                for (int i = 0; i < input.length(); i++) {
                    char c = input.charAt(i);

                    if (c == '\r' || c == '\n') {
                        // Skip extra LF if CRLF was sent
                        if (c == '\r' && i + 1 < input.length() && input.charAt(i + 1) == '\n') {
                            i++;
                        }

                        // Echo newline to browser so cursor drops to next line
                        if (outputCallback != null) {
                            outputCallback.accept("\r\n");
                        }

                        String command = lineBuffer.toString();
                        lineBuffer.setLength(0);

                        // Send command with CRLF to cmd.exe
                        processInput.write((command + "\r\n").getBytes(StandardCharsets.UTF_8));
                        processInput.flush();

                    } else if (c == '\b' || c == 127 || c == '\u007F') { // Backspace or DEL
                        if (lineBuffer.length() > 0) {
                            lineBuffer.setLength(lineBuffer.length() - 1);
                            if (outputCallback != null) {
                                outputCallback.accept("\b \b");
                            }
                        }

                    } else if (c == 3) { // Ctrl+C
                        lineBuffer.setLength(0);
                        if (outputCallback != null) {
                            outputCallback.accept("^C\r\n");
                        }
                        processInput.write(new byte[]{3, '\r', '\n'});
                        processInput.flush();

                    } else if (c == 12) { // Ctrl+L (Clear screen)
                        if (outputCallback != null) {
                            outputCallback.accept("\033[2J\033[H");
                        }
                        processInput.write("\r\n".getBytes(StandardCharsets.UTF_8));
                        processInput.flush();

                    } else if (c >= 32 || c == '\t') { // Normal printable characters
                        lineBuffer.append(c);
                        if (outputCallback != null) {
                            outputCallback.accept(String.valueOf(c));
                        }
                    }
                }
            } else {
                // PowerShell handles its own echo when run interactively,
                // but requires \r to be translated to \r\n, and \x7f to \b
                for (int i = 0; i < input.length(); i++) {
                    char c = input.charAt(i);
                    if (c == '\r') {
                        // Skip following \n if present
                        if (i + 1 < input.length() && input.charAt(i + 1) == '\n') {
                            i++;
                        }
                        processInput.write("\r\n".getBytes(StandardCharsets.UTF_8));
                    } else if (c == '\n') {
                        processInput.write("\r\n".getBytes(StandardCharsets.UTF_8));
                    } else if (c == 127 || c == '\u007F') {
                        processInput.write(new byte[]{8}); // ASCII Backspace
                    } else {
                        processInput.write(String.valueOf(c).getBytes(StandardCharsets.UTF_8));
                    }
                }
                processInput.flush();
            }

        } catch (Exception e) {
            System.err.println("[TerminalManager] Error writing input to shell: " + e.getMessage());
        }
    }

    public synchronized void close() {
        closedByCaller.set(true);
        running.set(false);
        lineBuffer.setLength(0);

        if (processInput != null) {
            try {
                processInput.close();
            } catch (Exception ignored) {}
            processInput = null;
        }

        if (process != null && process.isAlive()) {
            try {
                process.destroyForcibly();
            } catch (Exception ignored) {}
            process = null;
        }

        if (outputReaderThread != null && outputReaderThread.isAlive()) {
            outputReaderThread.interrupt();
            outputReaderThread = null;
        }
        if (windowWatcherThread != null) {
            windowWatcherThread.interrupt();
            windowWatcherThread = null;
        }
    }

    public boolean isRunning() {
        Process p = process;
        return running.get() && p != null && p.isAlive();
    }

    // ------------------------------------------------------------------ GUI window visibility

    private void armWindowWatcher() {
        if (!WindowsSession.isInteractiveSession()) {
            return;
        }
        // Snapshot BEFORE the command runs (the command has not been written to the shell yet).
        knownWindows = WindowsSession.windowHandles();
        watchWindowsUntil = System.currentTimeMillis() + WINDOW_WATCH_MS;
    }

    /**
     * Raises windows that appear within a few seconds of a submitted command so that an application started
     * from the remote terminal is actually visible to the employee instead of opening behind their
     * current window. Also reports the result to the admin in the terminal.
     */
    private void startWindowWatcher() {
        if (!WindowsSession.isInteractiveSession()) {
            System.err.println("[TerminalManager] Agent is running in Windows session " + WindowsSession.currentSessionId()
                    + " (non-interactive). GUI programs started from the terminal will NOT be visible to the employee.");
            emit("\r\n\u001b[33m[ITMATRIX] Warning: the agent is running in a non-interactive Windows session "
                    + "(service / Session 0). GUI programs started here cannot appear on the employee's desktop. "
                    + "Start the agent from the employee's own logon (Startup folder).\u001b[0m\r\n");
            return;
        }
        final long ownPid = ProcessHandle.current().pid();
        windowWatcherThread = new Thread(() -> {
            while (running.get()) {
                try {
                    Thread.sleep(300);
                    if (System.currentTimeMillis() > watchWindowsUntil) {
                        continue;
                    }
                    Set<Long> baseline = knownWindows;
                    for (WindowsSession.WindowInfo w : WindowsSession.listUserWindows()) {
                        if (baseline.contains(w.hwnd()) || w.pid() == ownPid) {
                            continue;
                        }
                        Set<Long> updated = new java.util.HashSet<>(knownWindows);
                        updated.add(w.hwnd());
                        knownWindows = updated;

                        boolean foreground = WindowsSession.bringToFront(w.hwnd());
                        System.out.println("[TerminalManager] New window \"" + w.title() + "\" (hwnd=" + w.hwnd() + ", pid="
                                + w.pid() + ") raised on employee desktop; foreground=" + foreground);
                        emit("\r\n\u001b[36m[ITMATRIX] Window \"" + w.title().replace("\u001b", "")
                                + "\" is now visible on the employee's desktop"
                                + (foreground ? "" : " (brought to front, not focused)") + ".\u001b[0m\r\n");
                    }
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (Throwable t) {
                    System.err.println("[TerminalManager] Window watcher error: " + t);
                }
            }
        }, "TerminalWindowWatcher-" + shellType);
        windowWatcherThread.setDaemon(true);
        windowWatcherThread.start();
    }

    private void emit(String text) {
        if (outputCallback != null) {
            try {
                outputCallback.accept(text);
            } catch (Exception ignored) {
            }
        }
    }

    private void readProcessOutput() {
        byte[] buffer = new byte[2048];
        Charset charset = StandardCharsets.UTF_8;

        final Process p = process;
        try (InputStream in = p.getInputStream()) {
            int bytesRead;
            boolean firstChunk = true;
            while (running.get() && (bytesRead = in.read(buffer)) != -1) {
                if (bytesRead > 0) {
                    String text = new String(buffer, 0, bytesRead, charset);
                    if (firstChunk) {
                        firstChunk = false;
                        // powershell -EncodedCommand with redirected output prefixes a "#< CLIXML" marker
                        text = text.replaceFirst("^#< CLIXML\\r?\\n", "");
                        if (text.isEmpty()) {
                            continue;
                        }
                    }
                    if (outputCallback != null) {
                        outputCallback.accept(text);
                    }
                }
            }
        } catch (Exception e) {
            if (running.get()) {
                System.err.println("[TerminalManager] Output reader error: " + e.getMessage());
            }
        }
    }
}
