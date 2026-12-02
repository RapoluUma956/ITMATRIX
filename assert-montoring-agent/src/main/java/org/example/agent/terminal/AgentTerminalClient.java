package org.example.agent.terminal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.agent.config.AgentConfig;
import org.example.agent.util.SerializedSender;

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

    private final String serialNumber;
    private final String hostname;
    private final String targetWsUrl;
    private final String clientTag;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    private volatile WebSocket webSocket;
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
        System.out.println("[AgentTerminalClient-" + clientTag + "] Starting terminal relay client for " + targetWsUrl);

        int backoffSeconds = 5;

        while (shouldRun.get()) {
            try {
                System.out.println("[AgentTerminalClient-" + clientTag + "] Connecting outbound to: " + targetWsUrl);

                CompletableFuture<WebSocket> wsFuture = httpClient.newWebSocketBuilder()
                        .connectTimeout(Duration.ofSeconds(15))
                        .buildAsync(URI.create(targetWsUrl), this);

                this.webSocket = wsFuture.get(20, TimeUnit.SECONDS);
                sender.setSocket(this.webSocket);
                System.out.println("[AgentTerminalClient-" + clientTag + "] WebSocket connected successfully to " + targetWsUrl);

                // Connection established -> reset backoff
                backoffSeconds = 5;

                // Send initial registration handshake
                sendRegisterMessage();

                // Wait until disconnected
                synchronized (this) {
                    while (this.webSocket != null && shouldRun.get()) {
                        this.wait(15_000);
                        // Send periodic heartbeat to keep the TCP socket open through proxies
                        sendHeartbeat();
                    }
                }

            } catch (Exception e) {
                System.err.println("[AgentTerminalClient-" + clientTag + "] Connection attempt failed to " + targetWsUrl + ": " + e.getMessage());
            }

            // Clean up any stale terminal if connection dropped
            closeCurrentTerminal();

            if (shouldRun.get()) {
                System.out.println("[AgentTerminalClient-" + clientTag + "] Will retry connection in " + backoffSeconds + " seconds...");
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

        try {
            JsonNode root = objectMapper.readTree(completeJson);
            String messageType = root.path("messageType").asText("");
            String sessionId = root.path("sessionId").asText("");

            switch (messageType) {
                case "REGISTER_OK":
                    System.out.println("[AgentTerminalClient-" + clientTag + "] Registered with relay. Device ID acknowledged: "
                            + root.path("deviceId").asText());
                    break;

                case "HEARTBEAT_ACK":
                    // Normal keep-alive acknowledgment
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
                    System.out.println("[AgentTerminalClient-" + clientTag + "] Received TERMINAL_DISCONNECT for session: " + sessionId);
                    if (sessionId.isEmpty() || sessionId.equals(this.currentSessionId)) {
                        closeCurrentTerminal();
                    } else {
                        System.out.println("[AgentTerminalClient-" + clientTag + "] Ignoring stale TERMINAL_DISCONNECT for session " + sessionId + " (active: " + this.currentSessionId + ")");
                    }
                    sendJson(Map.of(
                            "messageType", "TERMINAL_CLOSED",
                            "sessionId", sessionId,
                            "timestamp", System.currentTimeMillis()
                    ));
                    break;

                default:
                    System.out.println("[AgentTerminalClient-" + clientTag + "] Received message: " + messageType);
            }
        } catch (Exception e) {
            System.err.println("[AgentTerminalClient-" + clientTag + "] Error processing incoming WebSocket message: " + e.getMessage());
        }

        webSocket.request(1);
        return null;
    }

    @Override
    public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
        System.out.println("[AgentTerminalClient-" + clientTag + "] WebSocket closed: " + statusCode + " - " + reason);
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
        System.err.println("[AgentTerminalClient-" + clientTag + "] WebSocket error: " + error.getMessage());
        closeCurrentTerminal();
        sender.setSocket(null);
        synchronized (this) {
            this.webSocket = null;
            this.notifyAll();
        }
    }

    private void handleTerminalRequest(String sessionId, String shellType) {
        System.out.println("[AgentTerminalClient-" + clientTag + "] Handling TERMINAL_REQUEST (shell=" + shellType + ", session=" + sessionId + ")");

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
            System.out.println("[AgentTerminalClient-" + clientTag + "] Terminal process started successfully.");
        } else {
            sendJson(Map.of(
                    "messageType", "TERMINAL_ERROR",
                    "sessionId", sessionId,
                    "payload", "Failed to start " + shellType + " process on employee laptop",
                    "timestamp", System.currentTimeMillis()
            ));
            System.err.println("[AgentTerminalClient-" + clientTag + "] Failed to start terminal process.");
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
            System.err.println("[AgentTerminalClient-" + clientTag + "] Failed to send message: " + e.getMessage());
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
