package org.example.agent.desktop;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Always-on-top banner shown on the employee's screen for as long as a remote desktop session is active.
 * It tells the employee their screen is being shared and lets them stop it with one click.
 *
 * <p>The banner is owned by a session id: {@link #hide(String)} only removes the banner of that session.
 * (It used to be a process-wide singleton hidden by any client's reconnect, which made the "sharing
 * active / Stop" indicator vanish while the stream was still running.)
 */
public final class ActiveSessionOverlay {

    private static final Logger log = LoggerFactory.getLogger(ActiveSessionOverlay.class);
    private static final Object LOCK = new Object();
    private static JWindow window;
    private static javax.swing.Timer keepOnTop;
    private static String ownerSessionId;

    private ActiveSessionOverlay() {}

    /**
     * Shows the banner and waits until it is actually visible.
     *
     * @return false if the banner could not be displayed - the caller must then NOT start streaming,
     *         because the employee would have no indicator and no way to stop the session.
     */
    public static boolean show(String sessionId, String adminName, Runnable onStop) {
        if (GraphicsEnvironment.isHeadless()) {
            log.error("Headless environment; cannot show sharing indicator.");
            return false;
        }
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicBoolean ok = new AtomicBoolean(false);

        SwingUtilities.invokeLater(() -> {
            try {
                synchronized (LOCK) {
                    disposeLocked();
                    ownerSessionId = sessionId;

                    JWindow w = new JWindow();
                    w.setAlwaysOnTop(true);
                    w.setFocusableWindowState(false); // never steal keyboard focus from what the employee is typing

                    JPanel panel = new JPanel(new FlowLayout(FlowLayout.CENTER, 14, 6));
                    panel.setBackground(new Color(127, 29, 29));
                    panel.setBorder(BorderFactory.createCompoundBorder(
                            BorderFactory.createLineBorder(new Color(239, 68, 68), 2),
                            new EmptyBorder(2, 10, 2, 8)));

                    JLabel dot = new JLabel("●");
                    dot.setForeground(new Color(252, 165, 165));
                    dot.setFont(new Font("Segoe UI", Font.BOLD, 14));

                    String name = (adminName != null && !adminName.isBlank()) ? adminName : "IT Admin";
                    JLabel text = new JLabel("Your screen is being shared with " + name + " (view + control)");
                    text.setFont(new Font("Segoe UI", Font.BOLD, 12));
                    text.setForeground(Color.WHITE);

                    JButton stop = new JButton("Stop Sharing");
                    stop.setFont(new Font("Segoe UI", Font.BOLD, 11));
                    stop.setBackground(new Color(255, 255, 255));
                    stop.setForeground(new Color(153, 27, 27));
                    stop.setFocusPainted(false);
                    stop.setCursor(new Cursor(Cursor.HAND_CURSOR));
                    stop.addActionListener(e -> {
                        stop.setEnabled(false);
                        if (onStop != null) {
                            // Off the EDT: the callback talks to the network
                            Thread t = new Thread(onStop, "SessionOverlay-Stop");
                            t.setDaemon(true);
                            t.start();
                        }
                    });

                    panel.add(dot);
                    panel.add(text);
                    panel.add(stop);
                    w.setContentPane(panel);
                    w.pack();

                    Rectangle primary = GraphicsEnvironment.getLocalGraphicsEnvironment()
                            .getDefaultScreenDevice().getDefaultConfiguration().getBounds();
                    w.setLocation(primary.x + (primary.width - w.getWidth()) / 2, primary.y + 8);
                    w.setVisible(true);
                    w.toFront();
                    window = w;

                    // Other topmost windows (full-screen apps, the consent dialog) can cover the banner; reassert it.
                    keepOnTop = new javax.swing.Timer(1500, ev -> {
                        JWindow current = window;
                        if (current != null && current.isShowing()) {
                            current.setAlwaysOnTop(false);
                            current.setAlwaysOnTop(true);
                            current.toFront();
                        }
                    });
                    keepOnTop.start();
                    ok.set(w.isShowing());
                }
            } catch (Throwable t) {
                log.error("Failed to display active session overlay", t);
            } finally {
                done.countDown();
            }
        });

        try {
            if (!done.await(10, TimeUnit.SECONDS)) {
                log.error("Timed out waiting for active session overlay to appear.");
                return false;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
        return ok.get();
    }

    /** Removes the banner if (and only if) it belongs to {@code sessionId}. */
    public static void hide(String sessionId) {
        synchronized (LOCK) {
            if (window == null || sessionId == null || !sessionId.equals(ownerSessionId)) {
                return;
            }
        }
        SwingUtilities.invokeLater(() -> {
            synchronized (LOCK) {
                if (sessionId.equals(ownerSessionId)) {
                    disposeLocked();
                }
            }
        });
    }

    public static boolean isShowing(String sessionId) {
        synchronized (LOCK) {
            return window != null && sessionId != null && sessionId.equals(ownerSessionId) && window.isShowing();
        }
    }

    private static void disposeLocked() {
        if (keepOnTop != null) {
            keepOnTop.stop();
            keepOnTop = null;
        }
        if (window != null) {
            try {
                window.setVisible(false);
                window.dispose();
            } catch (Exception ignored) {
            }
            window = null;
        }
        ownerSessionId = null;
    }
}
