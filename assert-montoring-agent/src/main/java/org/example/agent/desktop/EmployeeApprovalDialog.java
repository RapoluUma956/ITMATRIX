package org.example.agent.desktop;

import org.example.agent.util.WindowsSession;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Employee consent prompt for remote desktop access.
 *
 * <p>Each prompt is bound to a remote-access session id, so cancelling session A can never dismiss the
 * prompt that belongs to session B (the old static "cancel whatever dialog is open" caused the prompt to be
 * killed - and reported as DENIED - whenever a stale DISCONNECT for an earlier request arrived).
 *
 * <p>Order of presentation: native Windows Forms dialog (separate PowerShell process, always on top) ->
 * Swing dialog -> Win32 message box. A presenter that fails to <em>show</em> (script blocked by policy,
 * headless, ...) moves on to the next one and is never reported as the employee denying the request.
 * If nothing can be shown the result is {@link ConsentResult#FAILED}.
 */
public final class EmployeeApprovalDialog {

    public enum ConsentResult { APPROVED, DENIED, EXPIRED, CANCELLED, FAILED }

    /** Seconds the employee has to answer. */
    public static final int CONSENT_TIMEOUT_SECONDS = 60;

    private static final int EXIT_ALLOW = 10;
    private static final int EXIT_DENY = 11;
    private static final int EXIT_TIMEOUT = 13;
    private static final String SHOWN_MARKER = "ITM_CONSENT_SHOWN";

    private static final Map<String, Prompt> ACTIVE = new ConcurrentHashMap<>();

    /** State of one on-screen prompt. */
    private static final class Prompt {
        final String sessionId;
        volatile boolean cancelled;
        volatile Process process;
        volatile JFrame frame;
        final CountDownLatch swingDone = new CountDownLatch(1);

        Prompt(String sessionId) {
            this.sessionId = sessionId;
        }
    }

    private EmployeeApprovalDialog() {}

    /** Result plus the reason when {@link ConsentResult#FAILED}. */
    public record Outcome(ConsentResult result, String detail) {}

    /**
     * Shows the consent prompt for {@code sessionId} and blocks until the employee answers, the timeout
     * expires, the prompt is cancelled via {@link #cancel(String)}, or no prompt could be displayed.
     *
     * @param onDisplayed invoked (once) when a prompt is verifiably on the employee's screen
     */
    public static Outcome request(String sessionId, String adminName, String adminEmail, String deviceName,
                                  Runnable onDisplayed) {
        if ("true".equalsIgnoreCase(System.getenv("AGENT_AUTO_APPROVE")) || Boolean.getBoolean("agent.auto.approve")) {
            System.out.println("[EmployeeApproval] [sessionId=" + sessionId + "] WARNING: AGENT_AUTO_APPROVE is set - "
                    + "consent prompt skipped. This must never be enabled on employee machines.");
            if (onDisplayed != null) onDisplayed.run();
            return new Outcome(ConsentResult.APPROVED, "auto-approved by configuration");
        }

        if (!WindowsSession.isInteractiveSession()) {
            String why = "The agent is running in Windows session " + WindowsSession.currentSessionId()
                    + " (a service / non-interactive session), so it cannot show a prompt to the logged-in employee.";
            System.err.println("[EmployeeApproval] [sessionId=" + sessionId + "] " + why);
            return new Outcome(ConsentResult.FAILED, why);
        }

        Prompt prompt = new Prompt(sessionId);
        Prompt previous = ACTIVE.put(sessionId, prompt);
        if (previous != null) {
            previous.cancelled = true;
            dispose(previous);
        }

        final String admin = clean(adminName, "IT Administrator", 80);
        final String email = clean(adminEmail, "N/A", 120);
        final String device = clean(deviceName, "This Computer", 80);
        final AtomicReference<Boolean> displayedReported = new AtomicReference<>(false);
        Runnable reportDisplayed = () -> {
            if (displayedReported.compareAndSet(false, true) && onDisplayed != null && !prompt.cancelled) {
                try {
                    onDisplayed.run();
                } catch (Exception e) {
                    System.err.println("[EmployeeApproval] onDisplayed callback failed: " + e.getMessage());
                }
            }
        };

        try {
            System.out.println("[EmployeeApproval] [sessionId=" + sessionId + "] Prompting employee: admin='" + admin
                    + "', email='" + email + "', device='" + device + "'");
            StringBuilder failures = new StringBuilder();
            boolean windows = System.getProperty("os.name", "").toLowerCase().contains("win");

            // 1. Native Windows Forms dialog in its own process
            if (windows) {
                Outcome o = viaPowerShellDialog(prompt, admin, email, device, reportDisplayed);
                if (o.result() != ConsentResult.FAILED) return o;
                failures.append("native dialog: ").append(o.detail()).append("; ");
            }
            if (prompt.cancelled) return new Outcome(ConsentResult.CANCELLED, "cancelled");

            // 2. Swing
            if (!GraphicsEnvironment.isHeadless()) {
                Outcome o = viaSwing(prompt, admin, email, device, reportDisplayed);
                if (o.result() != ConsentResult.FAILED) return o;
                failures.append("swing dialog: ").append(o.detail()).append("; ");
            } else {
                failures.append("swing dialog: headless; ");
            }
            if (prompt.cancelled) return new Outcome(ConsentResult.CANCELLED, "cancelled");

            // 3. Win32 message box
            if (windows) {
                Outcome o = viaMessageBox(prompt, admin, email, reportDisplayed);
                if (o.result() != ConsentResult.FAILED) return o;
                failures.append("message box: ").append(o.detail());
            }

            System.err.println("[EmployeeApproval] [sessionId=" + sessionId + "] No consent prompt could be displayed: " + failures);
            return new Outcome(ConsentResult.FAILED, "Could not show the consent prompt on the employee's screen (" + failures + ")");
        } finally {
            ACTIVE.remove(sessionId, prompt);
            dispose(prompt);
        }
    }

    /**
     * Cancels the prompt that belongs to {@code sessionId} (and only that one).
     *
     * @return true if a prompt for that session was showing
     */
    public static boolean cancel(String sessionId) {
        if (sessionId == null) return false;
        Prompt p = ACTIVE.get(sessionId);
        if (p == null) return false;
        System.out.println("[EmployeeApproval] [sessionId=" + sessionId + "] Cancelling consent prompt.");
        p.cancelled = true;
        dispose(p);
        return true;
    }

    public static boolean isPromptActive(String sessionId) {
        return sessionId != null && ACTIVE.containsKey(sessionId);
    }

    private static void dispose(Prompt p) {
        Process proc = p.process;
        if (proc != null && proc.isAlive()) {
            proc.destroyForcibly();
        }
        JFrame f = p.frame;
        if (f != null) {
            SwingUtilities.invokeLater(f::dispose);
        }
        p.swingDone.countDown();
    }

    private static String clean(String s, String fallback, int max) {
        if (s == null || s.isBlank()) return fallback;
        String c = s.replaceAll("[\\p{Cntrl}]", " ").trim();
        return c.length() > max ? c.substring(0, max) : c;
    }

    // ---------------------------------------------------------------------------------------------
    // 1. Native PowerShell / WinForms dialog
    // ---------------------------------------------------------------------------------------------

    private static Outcome viaPowerShellDialog(Prompt prompt, String admin, String email, String device, Runnable displayed) {
        Path script = null;
        try {
            script = Files.createTempFile("itm-consent-", ".ps1");
            try (InputStream in = EmployeeApprovalDialog.class.getResourceAsStream("/consent-dialog.ps1")) {
                if (in == null) {
                    return new Outcome(ConsentResult.FAILED, "consent-dialog.ps1 missing from agent jar");
                }
                Files.copy(in, script, StandardCopyOption.REPLACE_EXISTING);
            }

            ProcessBuilder pb = new ProcessBuilder("powershell.exe", "-NoProfile", "-WindowStyle", "Hidden",
                    "-STA", "-ExecutionPolicy", "Bypass", "-File", script.toAbsolutePath().toString());
            pb.redirectErrorStream(true);
            // Values travel as environment variables, never as command-line arguments (no quoting/injection issues)
            pb.environment().put("ITM_ADMIN_NAME", admin);
            pb.environment().put("ITM_ADMIN_EMAIL", email);
            pb.environment().put("ITM_DEVICE_NAME", device);
            pb.environment().put("ITM_TIMEOUT", String.valueOf(CONSENT_TIMEOUT_SECONDS));

            Process proc = pb.start();
            prompt.process = proc;
            if (prompt.cancelled) { // cancel() raced with startup
                proc.destroyForcibly();
                return new Outcome(ConsentResult.CANCELLED, "cancelled");
            }

            final StringBuilder output = new StringBuilder();
            final boolean[] shown = {false};
            Thread reader = new Thread(() -> {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (line.contains(SHOWN_MARKER)) {
                            shown[0] = true;
                            boolean fg = WindowsSession.bringProcessWindowToFront(proc.pid());
                            System.out.println("[EmployeeApproval] [sessionId=" + prompt.sessionId
                                    + "] Consent dialog is on screen (foreground=" + fg + ").");
                            displayed.run();
                        } else if (!line.isBlank() && output.length() < 2000) {
                            output.append(line.trim()).append(' ');
                        }
                    }
                } catch (IOException ignored) {
                }
            }, "ConsentDialog-OutputReader");
            reader.setDaemon(true);
            reader.start();

            boolean finished = proc.waitFor(CONSENT_TIMEOUT_SECONDS + 15L, TimeUnit.SECONDS);
            if (!finished) {
                proc.destroyForcibly();
                System.out.println("[EmployeeApproval] [sessionId=" + prompt.sessionId + "] Native dialog still open after "
                        + (CONSENT_TIMEOUT_SECONDS + 15) + "s; treating as expired.");
                return new Outcome(shown[0] ? ConsentResult.EXPIRED : ConsentResult.FAILED, "dialog did not finish");
            }
            reader.join(1000);

            int exit = proc.exitValue();
            System.out.println("[EmployeeApproval] [sessionId=" + prompt.sessionId + "] Native dialog exited with code " + exit
                    + (shown[0] ? "" : " (dialog was never displayed)") + (output.length() > 0 ? " output: " + output : ""));

            if (prompt.cancelled) return new Outcome(ConsentResult.CANCELLED, "cancelled");
            if (!shown[0]) {
                // Exit code alone is not trustworthy: script blocked by policy/AV, crash, etc. Never a "Deny".
                return new Outcome(ConsentResult.FAILED, "script exited with code " + exit + " before showing"
                        + (output.length() > 0 ? " (" + output.toString().trim() + ")" : ""));
            }
            return switch (exit) {
                case EXIT_ALLOW -> new Outcome(ConsentResult.APPROVED, "employee allowed");
                case EXIT_DENY -> new Outcome(ConsentResult.DENIED, "employee denied");
                case EXIT_TIMEOUT -> new Outcome(ConsentResult.EXPIRED, "no answer in " + CONSENT_TIMEOUT_SECONDS + "s");
                default -> new Outcome(ConsentResult.FAILED, "dialog closed unexpectedly (exit " + exit + ")");
            };
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            return new Outcome(ConsentResult.CANCELLED, "interrupted");
        } catch (Exception e) {
            System.err.println("[EmployeeApproval] [sessionId=" + prompt.sessionId + "] Native dialog error: " + e);
            return new Outcome(ConsentResult.FAILED, e.toString());
        } finally {
            prompt.process = null;
            if (script != null) {
                try { Files.deleteIfExists(script); } catch (IOException ignored) { }
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 2. Swing fallback
    // ---------------------------------------------------------------------------------------------

    private static Outcome viaSwing(Prompt prompt, String admin, String email, String device, Runnable displayed) {
        final AtomicReference<ConsentResult> result = new AtomicReference<>(null);
        final AtomicReference<String> error = new AtomicReference<>(null);
        final CountDownLatch shownLatch = new CountDownLatch(1);

        SwingUtilities.invokeLater(() -> {
            try {
                try {
                    UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
                } catch (Exception ignored) {
                }
                if (prompt.cancelled) {
                    result.compareAndSet(null, ConsentResult.CANCELLED);
                    prompt.swingDone.countDown();
                    return;
                }

                JFrame frame = new JFrame("IT Remote Support - Consent Request");
                prompt.frame = frame;
                frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
                frame.setAlwaysOnTop(true);
                frame.setAutoRequestFocus(true);
                frame.setResizable(false);

                JPanel root = new JPanel(new BorderLayout(12, 12));
                root.setBorder(new EmptyBorder(18, 22, 18, 22));
                root.setBackground(Color.WHITE);

                JLabel title = new JLabel("Remote Desktop Access Request");
                title.setFont(new Font("Segoe UI", Font.BOLD, 16));
                root.add(title, BorderLayout.NORTH);

                JTextArea body = new JTextArea(
                        "Administrator: " + admin + "\nEmail: " + email + "\nDevice: " + device + "\n\n"
                                + "If you allow this, the administrator can see everything on all of your screens and use "
                                + "your mouse and keyboard. A red bar at the top of your screen shows while sharing is "
                                + "active; click Stop Sharing there at any time.");
                body.setEditable(false);
                body.setLineWrap(true);
                body.setWrapStyleWord(true);
                body.setFont(new Font("Segoe UI", Font.PLAIN, 12));
                body.setBackground(new Color(248, 250, 252));
                body.setBorder(new EmptyBorder(10, 12, 10, 12));
                body.setPreferredSize(new Dimension(440, 150));
                root.add(body, BorderLayout.CENTER);

                JLabel timer = new JLabel("Auto-declining in " + CONSENT_TIMEOUT_SECONDS + "s...");
                timer.setFont(new Font("Segoe UI", Font.PLAIN, 11));
                JButton deny = new JButton("Deny");
                JButton allow = new JButton("Allow Access");
                allow.setBackground(new Color(37, 99, 235));
                allow.setForeground(Color.WHITE);
                JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
                buttons.setBackground(Color.WHITE);
                buttons.add(deny);
                buttons.add(allow);
                JPanel bottom = new JPanel(new BorderLayout());
                bottom.setBackground(Color.WHITE);
                bottom.add(timer, BorderLayout.WEST);
                bottom.add(buttons, BorderLayout.EAST);
                root.add(bottom, BorderLayout.SOUTH);

                deny.addActionListener(e -> { result.compareAndSet(null, ConsentResult.DENIED); frame.dispose(); });
                allow.addActionListener(e -> { result.compareAndSet(null, ConsentResult.APPROVED); frame.dispose(); });

                final int[] remaining = {CONSENT_TIMEOUT_SECONDS};
                javax.swing.Timer countdown = new javax.swing.Timer(1000, null);
                countdown.addActionListener(e -> {
                    if (--remaining[0] <= 0) {
                        result.compareAndSet(null, ConsentResult.EXPIRED);
                        frame.dispose();
                    } else {
                        timer.setText("Auto-declining in " + remaining[0] + "s...");
                    }
                });
                frame.addWindowListener(new WindowAdapter() {
                    @Override
                    public void windowClosed(WindowEvent e) {
                        countdown.stop();
                        // Closed with the X / by cancel(): not an approval
                        result.compareAndSet(null, prompt.cancelled ? ConsentResult.CANCELLED : ConsentResult.DENIED);
                        prompt.swingDone.countDown();
                    }
                });

                frame.setContentPane(root);
                frame.pack();
                frame.setLocationRelativeTo(null);
                frame.getRootPane().setDefaultButton(deny);
                frame.setVisible(true);
                frame.toFront();
                countdown.start();
                Toolkit.getDefaultToolkit().beep();
                shownLatch.countDown();
            } catch (Throwable t) {
                error.set(t.toString());
                shownLatch.countDown();
                prompt.swingDone.countDown();
            }
        });

        try {
            if (!shownLatch.await(10, TimeUnit.SECONDS) || error.get() != null) {
                return new Outcome(ConsentResult.FAILED, error.get() != null ? error.get() : "Swing dialog did not appear");
            }
            if (result.get() == null) {
                displayed.run();
                prompt.swingDone.await(CONSENT_TIMEOUT_SECONDS + 15L, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Outcome(ConsentResult.CANCELLED, "interrupted");
        }
        ConsentResult r = result.get();
        if (r == null) {
            return new Outcome(ConsentResult.EXPIRED, "no answer");
        }
        return new Outcome(r, "swing dialog result");
    }

    // ---------------------------------------------------------------------------------------------
    // 3. Win32 MessageBox (last resort)
    // ---------------------------------------------------------------------------------------------

    private static Outcome viaMessageBox(Prompt prompt, String admin, String email, Runnable displayed) {
        try {
            String who = admin + (email.equals("N/A") ? "" : " (" + email + ")");
            String message = ("Administrator " + who + " is asking to view and control your computer. "
                    + "Allow remote access?").replace("'", "''");
            String script = "Add-Type -AssemblyName System.Windows.Forms; "
                    + "$r = [System.Windows.Forms.MessageBox]::Show('" + message + "', 'IT Remote Support', "
                    + "[System.Windows.Forms.MessageBoxButtons]::YesNo, [System.Windows.Forms.MessageBoxIcon]::Question, "
                    + "[System.Windows.Forms.MessageBoxDefaultButton]::Button2); "
                    + "if ($r -eq [System.Windows.Forms.DialogResult]::Yes) { exit " + EXIT_ALLOW + " } else { exit " + EXIT_DENY + " }";
            ProcessBuilder pb = new ProcessBuilder("powershell.exe", "-NoProfile", "-WindowStyle", "Hidden", "-STA", "-Command", script);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            prompt.process = p;
            displayed.run();
            boolean finished = p.waitFor(CONSENT_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!finished) {
                p.destroyForcibly();
                return new Outcome(prompt.cancelled ? ConsentResult.CANCELLED : ConsentResult.EXPIRED, "no answer");
            }
            if (prompt.cancelled) return new Outcome(ConsentResult.CANCELLED, "cancelled");
            int exit = p.exitValue();
            if (exit == EXIT_ALLOW) return new Outcome(ConsentResult.APPROVED, "employee allowed");
            if (exit == EXIT_DENY) return new Outcome(ConsentResult.DENIED, "employee denied");
            return new Outcome(ConsentResult.FAILED, "message box exit code " + exit);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Outcome(ConsentResult.CANCELLED, "interrupted");
        } catch (Exception e) {
            return new Outcome(ConsentResult.FAILED, e.toString());
        } finally {
            prompt.process = null;
        }
    }
}
