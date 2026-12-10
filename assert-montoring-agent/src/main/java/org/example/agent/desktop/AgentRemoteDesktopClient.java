package org.example.agent.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.agent.config.AgentConfig;
import org.example.agent.util.SerializedSender;
import org.example.agent.util.WindowsSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.AWTException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Outbound WebSocket client for the remote desktop relay (/ws/remote-desktop/agent).
 *
 * <p>The agent keeps one client per relay (local + cloud), but there is only one employee screen, one
 * consent prompt and one sharing banner. Session state is therefore process-wide ({@link #CURRENT}) and every
 * operation is keyed by session id, so:
 * <ul>
 *   <li>a reconnect of one relay never tears down a session that belongs to another relay,</li>
 *   <li>a stale DISCONNECT for an old request never cancels a newer request,</li>
 *   <li>mouse/keyboard/clipboard/file messages are honoured only while the employee's consent is active
 *       (consent revocation takes effect immediately).</li>
 * </ul>
 */
public class AgentRemoteDesktopClient implements WebSocket.Listener {

    private static final Logger logger = LoggerFactory.getLogger(AgentRemoteDesktopClient.class);

    /** One remote desktop session on this machine. */
    private static final class Session {
        final String sessionId;
        final AgentRemoteDesktopClient owner;
        final String adminName;
        volatile boolean active;   // employee consented and streaming is running
        volatile boolean ended;
        ScreenCaptureService capture;
        RemoteInputService input;

        Session(String sessionId, AgentRemoteDesktopClient owner, String adminName) {
            this.sessionId = sessionId;
            this.owner = owner;
            this.adminName = adminName;
        }
    }

    private static final Object SESSION_LOCK = new Object();
    private static Session CURRENT;

    private final String serialNumber;
    private final String hostname;
    private final String targetWsUrl;
    private final String clientTag;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final SerializedSender sender;
    private final StringBuilder incomingText = new StringBuilder();

    private volatile WebSocket webSocket;
    private volatile long connectedAtMs;
    private volatile long lastInboundAtMs;
    private long heartbeatAckCount;
    private final AtomicBoolean shouldRun = new AtomicBoolean(true);

    public AgentRemoteDesktopClient(String serialNumber, String hostname, String targetWsUrl) {
        this.serialNumber = serialNumber;
        this.hostname = hostname;
        this.targetWsUrl = targetWsUrl;
        this.clientTag = AgentConfig.isLocalTargetUrl(targetWsUrl) ? "Local" : "Cloud";
        this.httpClient = AgentConfig.createHttpClient(Duration.ofSeconds(15));
        this.objectMapper = new ObjectMapper();
        this.sender = new SerializedSender("AgentDesktopClient-" + clientTag);
    }

    public AgentRemoteDesktopClient(String serialNumber, String hostname) {
        this(serialNumber, hostname, AgentConfig.getWebSocketUrl("/ws/remote-desktop/agent"));
    }

    public static void startInBackground(String serialNumber, String hostname) {
        logger.info("Windows session: {}", WindowsSession.describe());
        if (!WindowsSession.isInteractiveSession()) {
            logger.warn("Running in a non-interactive Windows session. Remote desktop requests will be refused because no prompt or screen capture is possible here.");
        }
        List<String> wsUrls = AgentConfig.getWebSocketTargetUrls("/ws/remote-desktop/agent");
        for (String wsUrl : wsUrls) {
            String tag = AgentConfig.isLocalTargetUrl(wsUrl) ? "Local" : "Cloud";
            Thread worker = new Thread(() -> new AgentRemoteDesktopClient(serialNumber, hostname, wsUrl).runLoop(),
                    "AgentRemoteDesktopClient-" + tag + "-Worker");
            worker.setDaemon(true);
            worker.start();
        }
    }

    private void log(String msg) {
        logger.info("[{}] {}", clientTag, msg);
    }

    private void logErr(String msg) {
        logger.error("[{}] {}", clientTag, msg);
    }

    // ------------------------------------------------------------------ connection loop

    public void runLoop() {
        log("Starting remote desktop client for " + targetWsUrl);
        int backoffSeconds = 5;

        while (shouldRun.get()) {
            try {
                log("Connecting outbound to: " + targetWsUrl);
                CompletableFuture<WebSocket> wsFuture = httpClient.newWebSocketBuilder()
                        .connectTimeout(Duration.ofSeconds(15))
                        .buildAsync(URI.create(targetWsUrl), this);

                this.webSocket = wsFuture.get(20, TimeUnit.SECONDS);
                this.connectedAtMs = System.currentTimeMillis();
                this.lastInboundAtMs = this.connectedAtMs;
                this.heartbeatAckCount = 0;
                sender.setSocket(this.webSocket);
                log("WebSocket connected successfully to " + targetWsUrl);
                backoffSeconds = 5;
                sendRegisterMessage();

                synchronized (this) {
                    while (this.webSocket != null && sender.isConnected() && shouldRun.get()) {
                        this.wait(15_000);
                        if (this.webSocket == null || !sender.isConnected() || !shouldRun.get()) {
                            break;
                        }
                        long silentMs = System.currentTimeMillis() - this.lastInboundAtMs;
                        if (silentMs > 60_000L) {
                            logErr("No inbound relay ACK/message for " + silentMs + "ms; forcing WebSocket reconnect");
                            cleanupWebSocket();
                            break;
                        }
                        sendHeartbeat();
                    }
                }
            } catch (Exception e) {
                Throwable cause = e.getCause() != null ? e.getCause() : e;
                if (cause instanceof java.net.http.WebSocketHandshakeException wse && wse.getResponse() != null) {
                    logErr("WebSocket handshake rejected by " + targetWsUrl
                            + " (HTTP " + wse.getResponse().statusCode() + ")");
                } else {
                    logErr("Connection failed to " + targetWsUrl + ": " + cause.getMessage());
                }
            } finally {
                // Only a session that arrived through THIS relay is affected by THIS relay going away.
                endSessionsOwnedBy(this, "Disconnected from relay " + clientTag);
                cleanupWebSocket();
            }

            if (shouldRun.get()) {
                try {
                    log("Reconnecting in " + backoffSeconds + "s...");
                    Thread.sleep(backoffSeconds * 1000L);
                    backoffSeconds = Math.min(backoffSeconds * 2, 60);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
    }

    private void sendRegisterMessage() {
        Map<String, Object> reg = new HashMap<>();
        reg.put("messageType", "REGISTER");
        reg.put("serialNumber", serialNumber);
        reg.put("payload", hostname);
        reg.put("timestamp", System.currentTimeMillis());
        sendJson(reg);
        log("Sent REGISTER for serial=" + serialNumber);
    }

    private void sendHeartbeat() {
        sender.sendPing();
        sendJson(Map.of(
                "messageType", "HEARTBEAT",
                "serialNumber", serialNumber != null ? serialNumber : "",
                "timestamp", System.currentTimeMillis()));
    }

    private void sendJson(Map<String, Object> map) {
        try {
            sender.sendText(objectMapper.writeValueAsString(map));
        } catch (Exception e) {
            logErr("Failed to serialise message: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ inbound messages

    @Override
    public void onOpen(WebSocket ws) {
        synchronized (incomingText) {
            incomingText.setLength(0);
        }
        ws.request(1);
    }

    @Override
    public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
        String complete = null;
        synchronized (incomingText) {
            incomingText.append(data);
            if (last) {
                complete = incomingText.toString();
                incomingText.setLength(0);
            }
        }
        if (complete != null) {
            this.lastInboundAtMs = System.currentTimeMillis();
            try {
                dispatch(objectMapper.readTree(complete));
            } catch (Exception e) {
                logErr("Error processing message: " + e);
            }
        }
        ws.request(1);
        return null;
    }

    private void dispatch(JsonNode root) {
        String type = root.path("messageType").asText(null);
        if (type == null) return;
        String sessionId = root.path("sessionId").asText("");

        switch (type) {
            case "REMOTE_ACCESS_REQUEST" -> handleRemoteAccessRequest(root);
            case "INPUT" -> withActiveSession(sessionId, "INPUT", s -> handleInputMessage(s, root));
            case "CLIPBOARD" -> withActiveSession(sessionId, "CLIPBOARD",
                    s -> s.input.setClipboardText(root.path("payload").asText("")));
            case "FILE_TRANSFER_META" -> withActiveSession(sessionId, "FILE_TRANSFER_META",
                    s -> s.input.handleFileTransferMeta(root.path("fileName").asText(), root.path("fileSize").asLong(0)));
            case "FILE_TRANSFER_CHUNK" -> withActiveSession(sessionId, "FILE_TRANSFER_CHUNK", s -> {
                int idx = root.path("chunkIndex").asInt(0);
                int total = root.path("totalChunks").asInt(1);
                s.input.handleFileTransferChunk(root.path("fileName").asText(), root.path("payload").asText(), idx + 1 >= total);
            });
            case "DISCONNECT" -> handleDisconnect(sessionId, root.path("payload").asText("Admin ended session"));
            case "REGISTER_ACK" -> log("Registered with relay (deviceId=" + root.path("deviceId").asText("?") + "): " + root.path("payload").asText());
            case "HEARTBEAT_ACK" -> {
                heartbeatAckCount++;
                if (heartbeatAckCount == 1 || heartbeatAckCount % 4 == 0) {
                    log("Received HEARTBEAT_ACK #" + heartbeatAckCount
                            + " (connectedMs=" + (System.currentTimeMillis() - connectedAtMs) + ")");
                }
            }
            default -> log("Received unhandled messageType: " + type);
        }
    }

    /** Runs {@code action} only if the employee's consent for this exact session is currently active. */
    private void withActiveSession(String sessionId, String what, java.util.function.Consumer<Session> action) {
        Session s;
        synchronized (SESSION_LOCK) {
            s = CURRENT;
        }
        if (s == null || s.owner != this || !s.active || s.ended || s.input == null
                || (!sessionId.isEmpty() && !sessionId.equals(s.sessionId))) {
            return; // no consent (any more) -> silently ignore; never act on stray input
        }
        action.accept(s);
    }

    private void handleInputMessage(Session s, JsonNode root) {
        String inputType = root.path("inputType").asText(null);
        Double x = root.has("x") ? root.path("x").asDouble() : null;
        Double y = root.has("y") ? root.path("y").asDouble() : null;
        Integer button = root.has("button") ? root.path("button").asInt() : null;
        Integer deltaY = root.has("deltaY") ? root.path("deltaY").asInt() : null;
        Integer keyCode = root.has("keyCode") ? root.path("keyCode").asInt() : null;
        String key = root.path("key").asText(null);
        s.input.handleInput(inputType, x, y, button, deltaY, keyCode, key);
    }

    // ------------------------------------------------------------------ session lifecycle

    private void handleRemoteAccessRequest(JsonNode root) {
        final String sessionId = root.path("sessionId").asText();
        final String adminName = root.path("adminName").asText("IT Administrator");
        final String adminEmail = root.path("adminEmail").asText("");

        if (sessionId.isEmpty()) {
            logErr("Ignoring REMOTE_ACCESS_REQUEST without sessionId");
            return;
        }

        final Session session;
        synchronized (SESSION_LOCK) {
            if (CURRENT != null && CURRENT.sessionId.equals(sessionId)) {
                log("[sessionId=" + sessionId + "] Duplicate REMOTE_ACCESS_REQUEST ignored.");
                return;
            }
            if (CURRENT != null && !CURRENT.ended) {
                log("[sessionId=" + sessionId + "] Busy with session " + CURRENT.sessionId + "; rejecting new request.");
                sendApprovalResponse(sessionId, "BUSY", 0, 0, "Another remote session is already in progress on this computer.");
                return;
            }
            session = new Session(sessionId, this, adminName);
            CURRENT = session;
        }

        if (!WindowsSession.isInteractiveSession()) {
            String why = "The agent is running in Windows session " + WindowsSession.currentSessionId()
                    + " (service / non-interactive), so it cannot show a prompt or capture the employee's desktop. "
                    + "Start the agent from the employee's own logon.";
            sendApprovalResponse(sessionId, "FAILED", 0, 0, why);
            endSession(session, "non-interactive session", false);
            return;
        }

        // Consent prompt blocks until the employee answers: never on the WebSocket thread.
        Thread t = new Thread(() -> runConsent(session, adminName, adminEmail), "RemoteDesktop-Consent-" + sessionId);
        t.setDaemon(true);
        t.start();
    }

    private void runConsent(Session session, String adminName, String adminEmail) {
        final String sid = session.sessionId;
        String device = (hostname != null && !hostname.isBlank()) ? hostname : serialNumber;
        log("[sessionId=" + sid + "] Prompting employee for approval from " + adminName + " (" + adminEmail + ")...");

        EmployeeApprovalDialog.Outcome outcome = EmployeeApprovalDialog.request(sid, adminName, adminEmail, device,
                () -> {
                    if (!session.ended) sendConsentDisplayed(sid);
                });

        if (session.ended) {
            log("[sessionId=" + sid + "] Session ended while the prompt was open (" + outcome.result() + "); no response sent.");
            return;
        }

        switch (outcome.result()) {
            case APPROVED -> {
                log("[sessionId=" + sid + "] Employee APPROVED remote desktop request.");
                startActiveSession(session);
            }
            case EXPIRED -> {
                log("[sessionId=" + sid + "] Consent request EXPIRED.");
                sendApprovalResponse(sid, "EXPIRED", 0, 0, null);
                endSession(session, "consent expired", false);
            }
            case CANCELLED -> {
                log("[sessionId=" + sid + "] Consent request CANCELLED.");
                sendApprovalResponse(sid, "CANCELLED", 0, 0, null);
                endSession(session, "consent cancelled", false);
            }
            case FAILED -> {
                logErr("[sessionId=" + sid + "] Consent prompt could not be shown: " + outcome.detail());
                sendApprovalResponse(sid, "FAILED", 0, 0, outcome.detail());
                endSession(session, "consent prompt failed", false);
            }
            default -> {
                log("[sessionId=" + sid + "] Employee DENIED remote desktop request.");
                sendApprovalResponse(sid, "DENIED", 0, 0, null);
                endSession(session, "employee denied", false);
            }
        }
    }

    private void sendConsentDisplayed(String sessionId) {
        Map<String, Object> msg = new HashMap<>();
        msg.put("messageType", "CONSENT_DISPLAYED");
        msg.put("sessionId", sessionId);
        msg.put("payload", "Consent dialog displayed on employee desktop");
        msg.put("timestamp", System.currentTimeMillis());
        sendJson(msg);
        log("Sent CONSENT_DISPLAYED for session=" + sessionId);
    }

    private void startActiveSession(Session session) {
        final String sid = session.sessionId;
        try {
            boolean wanOptimized = !AgentConfig.isLocalTargetUrl(targetWsUrl);
            ScreenCaptureService capture = new ScreenCaptureService(wanOptimized);
            RemoteInputService input = new RemoteInputService(capture::getBounds);
            synchronized (SESSION_LOCK) {
                if (session.ended) {
                    input.close();
                    return;
                }
                session.capture = capture;
                session.input = input;
            }

            // The employee must have a visible indicator and a way to stop BEFORE any frame leaves the machine.
            boolean overlayShown = ActiveSessionOverlay.show(sid, session.adminName, () -> {
                log("[sessionId=" + sid + "] Employee clicked Stop Sharing.");
                endSession(session, "Employee stopped sharing", true);
            });
            if (!overlayShown) {
                sendApprovalResponse(sid, "FAILED", 0, 0, "Could not display the on-screen sharing indicator on the employee's desktop.");
                endSession(session, "overlay failed", false);
                return;
            }

            session.active = true;
            sendApprovalResponse(sid, "APPROVED", capture.getScreenWidth(), capture.getScreenHeight(), null);

            capture.start(
                    frame -> session.active && !session.ended && sender.trySendBinary(frame),
                    bounds -> {
                        log("[sessionId=" + sid + "] Desktop resolution changed to " + bounds.width + "x" + bounds.height);
                        Map<String, Object> res = new HashMap<>();
                        res.put("messageType", "RESOLUTION");
                        res.put("sessionId", sid);
                        res.put("screenWidth", bounds.width);
                        res.put("screenHeight", bounds.height);
                        res.put("timestamp", System.currentTimeMillis());
                        sendJson(res);
                    },
                    reason -> {
                        logErr("[sessionId=" + sid + "] " + reason);
                        Map<String, Object> warn = new HashMap<>();
                        warn.put("messageType", "STREAM_WARNING");
                        warn.put("sessionId", sid);
                        warn.put("payload", reason);
                        warn.put("timestamp", System.currentTimeMillis());
                        sendJson(warn);
                    });
            log("[sessionId=" + sid + "] Streaming started (" + capture.getScreenWidth() + "x" + capture.getScreenHeight() + ").");
        } catch (AWTException | RuntimeException e) {
            logErr("[sessionId=" + sid + "] Could not start desktop services: " + e);
            sendApprovalResponse(sid, "FAILED", 0, 0, "Screen capture could not be started: " + e.getMessage());
            endSession(session, "capture init failed", false);
        }
    }

    private void handleDisconnect(String sessionId, String reason) {
        Session s;
        synchronized (SESSION_LOCK) {
            s = CURRENT;
        }
        if (s == null || s.owner != this) {
            log("DISCONNECT for session '" + sessionId + "' ignored (no matching session on this relay).");
            return;
        }
        if (!sessionId.isEmpty() && !sessionId.equals(s.sessionId)) {
            log("Ignoring stale DISCONNECT for session " + sessionId + " (current: " + s.sessionId + ")");
            return;
        }
        endSession(s, reason, false);
    }

    private static void endSessionsOwnedBy(AgentRemoteDesktopClient owner, String reason) {
        Session s;
        synchronized (SESSION_LOCK) {
            s = CURRENT;
        }
        if (s != null && s.owner == owner) {
            owner.endSession(s, reason, false);
        }
    }

    /** Idempotent teardown of one session: stream, input, banner and any open prompt. */
    private void endSession(Session s, String reason, boolean notifyRelay) {
        synchronized (SESSION_LOCK) {
            if (s.ended) return;
            s.ended = true;
            s.active = false;
            if (CURRENT == s) CURRENT = null;
        }
        if (notifyRelay) {
            Map<String, Object> term = new HashMap<>();
            term.put("messageType", "SESSION_TERMINATED");
            term.put("sessionId", s.sessionId);
            term.put("payload", reason);
            term.put("timestamp", System.currentTimeMillis());
            sendJson(term);
        }
        if (s.capture != null) s.capture.stop();
        if (s.input != null) s.input.close();
        ActiveSessionOverlay.hide(s.sessionId);
        EmployeeApprovalDialog.cancel(s.sessionId);
        log("[sessionId=" + s.sessionId + "] Desktop session ended: " + reason);
    }

    private void sendApprovalResponse(String sessionId, String status, int width, int height, String detail) {
        Map<String, Object> resp = new HashMap<>();
        resp.put("messageType", "APPROVAL_RESPONSE");
        resp.put("sessionId", sessionId);
        resp.put("payload", status);
        resp.put("screenWidth", width);
        resp.put("screenHeight", height);
        if (detail != null) resp.put("detail", detail);
        resp.put("timestamp", System.currentTimeMillis());
        sendJson(resp);
        log("[sessionId=" + sessionId + "] Sent APPROVAL_RESPONSE: " + status + (detail != null ? " (" + detail + ")" : ""));
    }

    // ------------------------------------------------------------------ socket events

    @Override
    public CompletionStage<?> onClose(WebSocket ws, int statusCode, String reason) {
        long durationMs = connectedAtMs > 0 ? (System.currentTimeMillis() - connectedAtMs) : -1;
        log("WebSocket closed: " + statusCode + " - " + reason + " (connectedMs=" + durationMs + ")");
        cleanupWebSocket();
        return null;
    }

    @Override
    public void onError(WebSocket ws, Throwable error) {
        long durationMs = connectedAtMs > 0 ? (System.currentTimeMillis() - connectedAtMs) : -1;
        logErr("WebSocket error after " + durationMs + "ms: " + error.getMessage());
        cleanupWebSocket();
    }

    private synchronized void cleanupWebSocket() {
        sender.setSocket(null);
        if (webSocket != null) {
            try {
                webSocket.abort();
            } catch (Exception ignored) {
            }
            webSocket = null;
        }
        notifyAll();
    }
}
