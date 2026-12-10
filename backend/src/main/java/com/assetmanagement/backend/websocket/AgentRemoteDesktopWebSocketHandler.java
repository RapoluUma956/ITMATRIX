package com.assetmanagement.backend.websocket;

import com.assetmanagement.backend.entity.Device;
import com.assetmanagement.backend.entity.RemoteAccessAudit;
import com.assetmanagement.backend.repository.DeviceRepository;
import com.assetmanagement.backend.repository.RemoteAccessAuditRepository;
import com.assetmanagement.backend.repository.RemoteAccessSessionRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Employee-agent side of the remote desktop relay. See {@link AdminRemoteDesktopWebSocketHandler} for the lifecycle. */
@Component
public class AgentRemoteDesktopWebSocketHandler extends AbstractWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(AgentRemoteDesktopWebSocketHandler.class);
    private static final int BUFFER_LIMIT = 4 * 1024 * 1024; // 4MB keeps large frames safe without starving cloud RAM
    private static final AtomicInteger RELAY_THREAD_SEQ = new AtomicInteger(1);

    private final RemoteDesktopRegistry registry;
    private final DeviceRepository deviceRepository;
    private final RemoteAccessSessionRepository sessionRepository;
    private final RemoteAccessAuditRepository auditRepository;
    private final AdminRemoteDesktopWebSocketHandler adminHandler;
    private final WebSocketDiagnostics diagnostics;
    private final ObjectMapper objectMapper;
    private final ExecutorService frameRelayExecutor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "DesktopFrameRelay-" + RELAY_THREAD_SEQ.getAndIncrement());
        t.setDaemon(true);
        return t;
    });

    @PreDestroy
    void shutdown() {
        frameRelayExecutor.shutdownNow();
    }

    public AgentRemoteDesktopWebSocketHandler(
            RemoteDesktopRegistry registry,
            DeviceRepository deviceRepository,
            RemoteAccessSessionRepository sessionRepository,
            RemoteAccessAuditRepository auditRepository,
            AdminRemoteDesktopWebSocketHandler adminHandler,
            WebSocketDiagnostics diagnostics,
            ObjectMapper objectMapper) {
        this.registry = registry;
        this.deviceRepository = deviceRepository;
        this.sessionRepository = sessionRepository;
        this.auditRepository = auditRepository;
        this.adminHandler = adminHandler;
        this.diagnostics = diagnostics;
        this.objectMapper = objectMapper;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        session.setTextMessageSizeLimit(BUFFER_LIMIT);
        session.setBinaryMessageSizeLimit(BUFFER_LIMIT);
        diagnostics.onDesktopAgentOpen();
        log.info("[AgentDesktopWS] Agent connected from {} (wsId: {})", session.getRemoteAddress(), session.getId());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        try {
            RemoteDesktopMessage msg = objectMapper.readValue(message.getPayload(), RemoteDesktopMessage.class);
            if (msg.getMessageType() == null) return;

            switch (msg.getMessageType()) {
                case "REGISTER" -> handleRegister(session, msg);
                case "HEARTBEAT" -> safeSend(session, new TextMessage(objectMapper.writeValueAsString(
                        RemoteDesktopMessage.builder().messageType("HEARTBEAT_ACK").timestamp(System.currentTimeMillis()).build())));
                case "APPROVAL_RESPONSE" -> handleApprovalResponse(session, msg);
                case "CONSENT_DISPLAYED" -> handleConsentDisplayed(session, msg);
                case "SESSION_TERMINATED", "DISCONNECT" -> handleAgentEnded(session, msg);
                default -> forwardToAdmin(session, msg, message);
            }
        } catch (Exception e) {
            diagnostics.onError("AgentDesktopWS", e.getClass().getSimpleName() + ": " + e.getMessage());
            log.error("[AgentDesktopWS] Error handling text message from wsId={}: {}", session.getId(), e.getMessage());
        }
    }

    @Override
    protected void handleBinaryMessage(WebSocketSession session, BinaryMessage message) {
        // Fast path: forward binary screen frames without blocking Tomcat's WebSocket read thread
        // or piling frames up behind a slower WAN admin connection.
        RemoteDesktopRegistry.DesktopSessionPair pair = registry.getByAgentWs(session);
        if (pair == null || !pair.approved || pair.adminSession == null || !pair.adminSession.isOpen()) {
            return;
        }
        if (!pair.streamingStarted) {
            pair.streamingStarted = true;
            final String sid = pair.sessionId;
            CompletableFuture.runAsync(() -> {
                try {
                    sessionRepository.findBySessionId(sid).ifPresent(db -> {
                        db.setStatus("STREAMING");
                        sessionRepository.save(db);
                    });
                } catch (Exception e) {
                    log.warn("[AgentDesktopWS] [sessionId={}] Failed to mark STREAMING status: {}", sid, e.getMessage());
                }
            }, frameRelayExecutor);
            log.info("[AgentDesktopWS] [sessionId={}] Screen frame streaming active.", sid);
        }

        if (!pair.frameSendInFlight.compareAndSet(false, true)) {
            return; // drop stale video frame while previous frame is still being written to admin
        }
        ByteBuffer payload = message.getPayload();
        byte[] frameCopy = new byte[payload.remaining()];
        payload.duplicate().get(frameCopy);
        BinaryMessage outbound = new BinaryMessage(frameCopy);

        CompletableFuture.runAsync(() -> {
            try {
                if (pair.approved && pair.adminSession != null && pair.adminSession.isOpen()) {
                    safeSend(pair.adminSession, outbound);
                }
            } finally {
                pair.frameSendInFlight.set(false);
            }
        }, frameRelayExecutor);
    }

    private void handleRegister(WebSocketSession session, RemoteDesktopMessage msg) throws IOException {
        String serial = (msg.getSerialNumber() != null) ? msg.getSerialNumber().trim() : null;
        Long deviceId = msg.getDeviceId();
        String hostname = msg.getPayload();

        long dbStart = System.currentTimeMillis();
        if ((deviceId == null || deviceId <= 0) && serial != null && !serial.isBlank()) {
            Optional<Device> devOpt = deviceRepository.findBySerialNumberIgnoreCase(serial);
            if (devOpt.isPresent()) {
                deviceId = devOpt.get().getDeviceId();
            }
        }
        long dbMs = System.currentTimeMillis() - dbStart;

        registry.registerAgent(session, deviceId, serial, hostname);

        safeSend(session, new TextMessage(objectMapper.writeValueAsString(RemoteDesktopMessage.builder()
                .messageType("REGISTER_ACK")
                .deviceId(deviceId)
                .serialNumber(serial)
                .payload("Registered for remote desktop relay successfully")
                .timestamp(System.currentTimeMillis())
                .build())));
        diagnostics.onDesktopAgentRegisterOk(dbMs);
        log.info("[AgentDesktopWS] Sent REGISTER_ACK for device serial='{}', id={}, dbLookupMs={}, wsId={}",
                serial, deviceId, dbMs, session.getId());
    }

    /** Session bound to this agent connection that matches the id in the message (null if none / stale). */
    private RemoteDesktopRegistry.DesktopSessionPair sessionFor(WebSocketSession agentWs, String sessionId) {
        RemoteDesktopRegistry.DesktopSessionPair pair = registry.getByAgentWs(agentWs);
        if (pair == null) {
            log.warn("[AgentDesktopWS] Message for session '{}' from agent {} that has no live session (stale).", sessionId, agentWs.getId());
            return null;
        }
        if (sessionId != null && !sessionId.isBlank() && !sessionId.equals(pair.sessionId)) {
            log.warn("[AgentDesktopWS] Ignoring message for session '{}': this agent's current session is '{}'.", sessionId, pair.sessionId);
            return null;
        }
        return pair;
    }

    private void handleApprovalResponse(WebSocketSession session, RemoteDesktopMessage msg) {
        RemoteDesktopRegistry.DesktopSessionPair pair = sessionFor(session, msg.getSessionId());
        if (pair == null) return;
        String sessionId = pair.sessionId;

        String status = msg.getPayload() != null ? msg.getPayload().trim().toUpperCase() : "DENIED";
        String detail = msg.getDetail();

        if ("APPROVED".equals(status)) {
            pair.approved = true;
            sessionRepository.findBySessionId(sessionId).ifPresent(db -> {
                db.setStatus("ACTIVE");
                db.setStartedAt(LocalDateTime.now());
                sessionRepository.save(db);
            });
            recordAudit(sessionId, pair.deviceId, pair.adminUserId, "APPROVED", "Employee consented to remote desktop access.");

            safeSend(pair.adminSession, json(RemoteDesktopMessage.builder()
                    .messageType("APPROVED").sessionId(sessionId)
                    .payload("Employee approved remote desktop connection.")
                    .screenWidth(msg.getScreenWidth()).screenHeight(msg.getScreenHeight())
                    .timestamp(System.currentTimeMillis()).build()));
            log.info("[AgentDesktopWS] [sessionId={}] Session APPROVED by employee ({}x{}).", sessionId, msg.getScreenWidth(), msg.getScreenHeight());
            return;
        }

        // Every other answer ends the request before any frame is streamed
        String adminType;
        String adminText;
        String dbStatus;
        switch (status) {
            case "EXPIRED" -> { adminType = "EXPIRED"; dbStatus = "EXPIRED";
                adminText = "Consent request expired after 60 seconds without employee response."; }
            case "CANCELLED" -> { adminType = "CANCELLED"; dbStatus = "CANCELLED"; adminText = "The request was cancelled."; }
            case "BUSY" -> { adminType = "FAILED"; dbStatus = "FAILED";
                adminText = detail != null ? detail : "Another remote session is already in progress on this computer."; }
            case "FAILED" -> { adminType = "FAILED"; dbStatus = "FAILED";
                adminText = detail != null ? detail : "The consent prompt could not be shown on the employee's computer."; }
            default -> { adminType = "DENIED"; dbStatus = "DENIED"; adminText = "Employee denied the remote desktop request."; }
        }
        recordAudit(sessionId, pair.deviceId, pair.adminUserId, dbStatus, adminText);
        safeSend(pair.adminSession, json(RemoteDesktopMessage.builder()
                .messageType(adminType).sessionId(sessionId).payload(adminText)
                .timestamp(System.currentTimeMillis()).build()));
        adminHandler.endSession(pair, dbStatus, adminText, false, false);
        log.info("[AgentDesktopWS] [sessionId={}] Session ended before streaming: {} ({})", sessionId, dbStatus, adminText);
    }

    private void handleConsentDisplayed(WebSocketSession session, RemoteDesktopMessage msg) {
        RemoteDesktopRegistry.DesktopSessionPair pair = sessionFor(session, msg.getSessionId());
        if (pair == null) return;

        sessionRepository.findBySessionId(pair.sessionId).ifPresent(db -> {
            if ("REQUESTED".equals(db.getStatus())) {
                db.setStatus("AWAITING_CONSENT");
                sessionRepository.save(db);
            }
        });
        recordAudit(pair.sessionId, pair.deviceId, pair.adminUserId, "AWAITING_CONSENT",
                "Consent dialog displayed on employee desktop. Awaiting employee decision.");

        safeSend(pair.adminSession, json(RemoteDesktopMessage.builder()
                .messageType("CONSENT_DISPLAYED").sessionId(pair.sessionId)
                .deviceId(pair.deviceId).serialNumber(pair.serialNumber)
                .payload("Consent dialog is displayed on employee desktop. Waiting for employee approval...")
                .timestamp(System.currentTimeMillis()).build()));
        log.info("[AgentDesktopWS] [sessionId={}] Consent dialog displayed on employee desktop.", pair.sessionId);
    }

    private void forwardToAdmin(WebSocketSession agentSession, RemoteDesktopMessage msg, TextMessage raw) {
        RemoteDesktopRegistry.DesktopSessionPair pair = sessionFor(agentSession, msg.getSessionId());
        if (pair != null && pair.adminSession != null && pair.adminSession.isOpen()) {
            safeSend(pair.adminSession, raw);
        }
    }

    /** Employee clicked "Stop Sharing" (consent revoked) or the agent ended the session itself. */
    private void handleAgentEnded(WebSocketSession session, RemoteDesktopMessage msg) {
        RemoteDesktopRegistry.DesktopSessionPair pair = sessionFor(session, msg.getSessionId());
        if (pair == null) return;
        String reason = msg.getPayload() != null ? msg.getPayload() : "Employee ended remote access session";
        recordAudit(pair.sessionId, pair.deviceId, pair.adminUserId, "REVOKED", reason);
        adminHandler.endSession(pair, "CLOSED", reason, false, true);
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        diagnostics.onError("AgentDesktopWS", exception != null
                ? exception.getClass().getSimpleName() + ": " + exception.getMessage()
                : "transport error");
        log.warn("[AgentDesktopWS] Transport error on wsId={}: {}",
                session != null ? session.getId() : "null",
                exception != null ? exception.getMessage() : "unknown");
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        diagnostics.record("AgentDesktopWS", "CLOSED code=" + (status != null ? status.getCode() : "null"));
        log.info("[AgentDesktopWS] Agent connection closed: wsId={}, status={}", session.getId(), status);
        RemoteDesktopRegistry.DesktopSessionPair pair = registry.findSessionForAgent(session);
        if (pair != null) {
            adminHandler.endSession(pair, "CLOSED", "Employee device disconnected", false, true);
        }
        registry.unregisterAgent(session);
    }

    private String jsonSafe(RemoteDesktopMessage m) {
        try {
            return objectMapper.writeValueAsString(m);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private TextMessage json(RemoteDesktopMessage m) {
        return new TextMessage(jsonSafe(m));
    }

    private void recordAudit(String sessionId, Long deviceId, Long adminUserId, String action, String details) {
        try {
            RemoteAccessAudit audit = new RemoteAccessAudit();
            audit.setSessionId(sessionId);
            audit.setDeviceId(deviceId);
            audit.setAdminUserId(adminUserId);
            audit.setAction(action);
            audit.setDetails(details != null && details.length() > 480 ? details.substring(0, 480) : details);
            audit.setRecordedAt(LocalDateTime.now());
            auditRepository.save(audit);
        } catch (Exception e) {
            log.warn("[AgentDesktopWS] Failed to save audit record: {}", e.getMessage());
        }
    }

    private void safeSend(WebSocketSession session, org.springframework.web.socket.WebSocketMessage<?> message) {
        if (session != null && session.isOpen()) {
            synchronized (session) {
                try {
                    session.sendMessage(message);
                } catch (IOException | IllegalStateException e) {
                    log.error("[AgentDesktopWS] Error sending message to wsId={}: {}", session.getId(), e.getMessage());
                }
            }
        }
    }
}
