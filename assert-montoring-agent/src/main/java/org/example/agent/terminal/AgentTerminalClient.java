package org.example.agent.terminal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.agent.config.AgentConfig;
import org.example.agent.util.SerializedSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Maintains an outbound WebSocket connection from the employee laptop to the central
 * Spring Boot terminal relay. Works behind NAT, firewalls, and across different Wi-Fi networks.
 * Connects to both Local (http://localhost:8080) and Cloud (Render).
 */
public class AgentTerminalClient implements WebSocket.Listener {

    private static final Logger log = LoggerFactory.getLogger(AgentTerminalClient.class);

    private final String serialNumber;
    private final String hostname;
    private final String targetWsUrl;
    private final String clientTag;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    private volatile WebSocket webSocket;
    private volatile long connectedAtMs;
    private volatile long lastInboundAtMs;
    private long heartbeatAckCount;
    private final SerializedSender sender;
    private volatile TerminalManager activeTerminalManager;
    private volatile String currentSessionId;
    private final StringBuilder incomingTextBuffer = new StringBuilder();

    private final AtomicBoolean shouldRun = new AtomicBoolean(true);
    private final ScheduledExecutorService heartbeatExecutor;

    public AgentTerminalClient(String serialNumber, String hostname, String targetWsUrl) {
        this.serialNumber = serialNumber;
        this.hostname = hostname;
        this.targetWsUrl = targetWsUrl;
        this.clientTag = targetWsUrl != null && targetWsUrl.contains("localhost") ? "Local" : "Cloud";
        this.httpClient = AgentConfig.createHttpClient(Duration.ofSeconds(15));
        this.objectMapper = new ObjectMapper();
        this.sender = new SerializedSender("AgentTerminalClient-" + this.clientTag);
        this.heartbeatExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "AgentTerminal-Heartbeat-" + clientTag);
            t.setDaemon(true);
            return t;
        });
    }

    public AgentTerminalClient(String serialNumber, String hostname) {
        this(serialNumber, hostname, AgentConfig.getWebSocketUrl("/ws/terminal/agent"));
    }

    public static void startInBackground(String serialNumber, String hostname) {
        List<String> wsUrls = AgentConfig.getWebSocketTargetUrls("/ws/terminal/agent");
        for (String wsUrl : wsUrls) {
            String tag = wsUrl.contains("localhost") ? "Local" : "Cloud";
            Thread worker = new Thread(() -> {
                AgentTerminalClient client = new AgentTerminalClient(serialNumber, hostname, wsUrl);
                client.runLoop();
            }, "AgentTerminalClient-" + tag + "-Worker");
            worker.setDaemon(true);
            worker.start();
        }
    }

    public void runLoop() {
        log.info("[{}] Starting terminal relay client for {}", clientTag, targetWsUrl);

        int backoffSeconds = 5;

        while (shouldRun.get()) {
            try {
                log.info("[{}] Connecting outbound to: {}", clientTag, targetWsUrl);

                CompletableFuture<WebSocket> wsFuture = httpClient.newWebSocketBuilder()
                        .connectTimeout(Duration.ofSeconds(15))
                        .buildAsync(URI.create(targetWsUrl), this);

                this.webSocket = wsFuture.get(20, TimeUnit.SECONDS);
                this.connectedAtMs = System.currentTimeMillis();
                this.lastInboundAtMs = this.connectedAtMs;
                this.heartbeatAckCount = 0;
                sender.setSocket(this.webSocket);
                log.info("[{}] WebSocket connected successfully to {}", clientTag, targetWsUrl);

                // Connection established -> reset backoff
                backoffSeconds = 5;

                // Send initial registration handshake
                sendRegisterMessage();

                // Wait until disconnected
                synchronized (this) {
                    while (this.webSocket != null && sender.isConnected() && shouldRun.get()) {
                        this.wait(15_000);
                        if (this.webSocket == null || !sender.isConnected() || !shouldRun.get()) {
                            break;
                        }
                        long silentMs = System.currentTimeMillis() - this.lastInboundAtMs;
                        if (silentMs > 60_000L) {
                            log.warn("[{}] No inbound relay ACK/message for {}ms; forcing WebSocket reconnect",
                                    clientTag, silentMs);
                            WebSocket stale = this.webSocket;
                            this.webSocket = null;
                            sender.setSocket(null);
                            try {
                                stale.abort();
                            } catch (Exception ignored) {
                            }
                            break;
                        }
                        // Send periodic heartbeat to keep the TCP socket open through proxies
                        sendHeartbeat();
                    }
                }

            } catch (Exception e) {
                Throwable cause = e.getCause() != null ? e.getCause() : e;
                if (cause instanceof java.net.http.WebSocketHandshakeException wse && wse.getResponse() != null) {
                    log.warn("[{}] WebSocket handshake rejected by {} (HTTP {})",
                            clientTag, targetWsUrl, wse.getResponse().statusCode());
                } else {
                    log.warn("[{}] Connection attempt failed to {}: {}", clientTag, targetWsUrl, cause.getMessage());
                }
            }

            // Clean up any stale terminal if connection dropped
            closeCurrentTerminal();

            if (shouldRun.get()) {
                log.info("[{}] Will retry connection in {} seconds...", clientTag, backoffSeconds);
                try {
                    Thread.sleep(backoffSeconds * 1000L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
                // Exponential backoff up to 30s
                backoffSeconds = Math.min(backoffSeconds * 2, 30);
            }
        }
    }

    @Override
    public void onOpen(WebSocket webSocket) {
        this.webSocket = webSocket;
        sender.setSocket(webSocket);
        synchronized (incomingTextBuffer) {
            incomingTextBuffer.setLength(0);
        }
        webSocket.request(1);
    }

    @Override
    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
        String completeJson = null;
        synchronized (incomingTextBuffer) {
            incomingTextBuffer.append(data);
            if (last) {
                completeJson = incomingTextBuffer.toString();
                incomingTextBuffer.setLength(0);
            }
        }

        if (completeJson == null) {
            webSocket.request(1);
            return null;
        }
        this.lastInboundAtMs = System.currentTimeMillis();

        try {
            JsonNode root = objectMapper.readTree(completeJson);
            String messageType = root.path("messageType").asText("");
            String sessionId = root.path("sessionId").asText("");

            switch (messageType) {
                case "REGISTER_OK":
                    log.info("[{}] Registered with relay. Device ID acknowledged: {}",
                            clientTag, root.path("deviceId").asText());
                    break;

                case "HEARTBEAT_ACK":
                    heartbeatAckCount++;
                    if (heartbeatAckCount == 1 || heartbeatAckCount % 4 == 0) {
                        log.info("[{}] Received HEARTBEAT_ACK #{} (connectedMs={})",
                                clientTag, heartbeatAckCount, System.currentTimeMillis() - connectedAtMs);
                    }
                    break;

                case "TERMINAL_REQUEST":
                    handleTerminalRequest(sessionId, root.path("payload").asText("powershell"));
                    break;

                case "TERMINAL_INPUT":
                    if (activeTerminalManager != null && activeTerminalManager.isRunning()
                            && (sessionId.isEmpty() || sessionId.equals(this.currentSessionId))) {
                        activeTerminalManager.writeInput(root.path("payload").asText(""));
                    }
                    break;

                case "TERMINAL_DISCONNECT":
                    log.info("[{}] Received TERMINAL_DISCONNECT for session: {}", clientTag, sessionId);
                    if (sessionId.isEmpty() || sessionId.equals(this.currentSessionId)) {
                        closeCurrentTerminal();
                    } else {
                        log.debug("[{}] Ignoring stale TERMINAL_DISCONNECT for session {} (active: {})",
                                clientTag, sessionId, this.currentSessionId);
                    }
                    sendJson(Map.of(
                            "messageType", "TERMINAL_CLOSED",
                            "sessionId", sessionId,
                            "timestamp", System.currentTimeMillis()
                    ));
                    break;

                default:
                    log.debug("[{}] Received message: {}", clientTag, messageType);
            }
        } catch (Exception e) {
            log.error("[{}] Error processing incoming WebSocket message: {}", clientTag, e.getMessage());
        }

        webSocket.request(1);
        return null;
    }

    @Override
    public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
        long durationMs = connectedAtMs > 0 ? (System.currentTimeMillis() - connectedAtMs) : -1;
        log.info("[{}] WebSocket closed: {} - {} (connectedMs={})", clientTag, statusCode, reason, durationMs);
        closeCurrentTerminal();
        sender.setSocket(null);
        synchronized (this) {
            this.webSocket = null;
            this.notifyAll();
        }
        return null;
    }

    @Override
    public void onError(WebSocket webSocket, Throwable error) {
        long durationMs = connectedAtMs > 0 ? (System.currentTimeMillis() - connectedAtMs) : -1;
        log.error("[{}] WebSocket error after {}ms: {}", clientTag, durationMs, error.getMessage());
        closeCurrentTerminal();
        sender.setSocket(null);
        synchronized (this) {
            this.webSocket = null;
            this.notifyAll();
        }
    }

    private void handleTerminalRequest(String sessionId, String shellType) {
        log.info("[{}] Handling TERMINAL_REQUEST (shell={}, session={})", clientTag, shellType, sessionId);

        // Terminate any previous session
        closeCurrentTerminal();

        this.currentSessionId = sessionId;

        TerminalManager manager = new TerminalManager(shellType, output -> {
            sendJson(Map.of(
                    "messageType", "TERMINAL_OUTPUT",
                    "sessionId", sessionId,
                    "payload", output,
                    "timestamp", System.currentTimeMillis()
            ));
        }, () -> {
            sendJson(Map.of(
                    "messageType", "TERMINAL_CLOSED",
                    "sessionId", sessionId,
                    "timestamp", System.currentTimeMillis()
            ));
        });

        boolean started = manager.start();

        if (started) {
            this.activeTerminalManager = manager;
            // Send both TERMINAL_ACCEPTED (standard) and TERMINAL_OPENED (legacy) for full compatibility
            sendJson(Map.of(
                    "messageType", "TERMINAL_ACCEPTED",
                    "sessionId", sessionId,
                    "payload", shellType,
                    "timestamp", System.currentTimeMillis()
            ));
            log.info("[{}] Terminal process started successfully.", clientTag);
        } else {
            sendJson(Map.of(
                    "messageType", "TERMINAL_ERROR",
                    "sessionId", sessionId,
                    "payload", "Failed to start " + shellType + " process on employee laptop",
                    "timestamp", System.currentTimeMillis()
            ));
            log.error("[{}] Failed to start terminal process.", clientTag);
        }
    }

    private synchronized void closeCurrentTerminal() {
        if (activeTerminalManager != null) {
            try {
                activeTerminalManager.close();
            } catch (Exception ignored) {
            }
            activeTerminalManager = null;
        }
        currentSessionId = null;
    }

    private void sendRegisterMessage() {
        sendJson(Map.of(
                "messageType", "REGISTER",
                "serialNumber", serialNumber,
                "payload", hostname != null ? hostname : "",
                "timestamp", System.currentTimeMillis()
        ));
        log.info("[{}] Sent REGISTER for serial={}", clientTag, serialNumber);
    }

    private void sendHeartbeat() {
        // Native RFC 6455 Ping frame prevents container idle timeouts
        sender.sendPing();

        sendJson(Map.of(
                "messageType", "HEARTBEAT",
                "serialNumber", serialNumber != null ? serialNumber : "",
                "timestamp", System.currentTimeMillis()
        ));
    }

    /** Queued behind earlier sends so output chunks are never dropped by "Send pending" rejections. */
    private void sendJson(Map<String, Object> map) {
        try {
            sender.sendText(objectMapper.writeValueAsString(map));
        } catch (Exception e) {
            log.error("[{}] Failed to send message: {}", clientTag, e.getMessage());
        }
    }

    public void shutdown() {
        shouldRun.set(false);
        closeCurrentTerminal();
        if (webSocket != null) {
            try {
                webSocket.sendClose(WebSocket.NORMAL_CLOSURE, "Agent shutting down");
            } catch (Exception ignored) {
            }
        }
        heartbeatExecutor.shutdownNow();
    }
}
