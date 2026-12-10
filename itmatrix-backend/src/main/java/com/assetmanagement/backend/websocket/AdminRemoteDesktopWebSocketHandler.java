package com.assetmanagement.backend.websocket;

import com.assetmanagement.backend.entity.Device;
import com.assetmanagement.backend.entity.RemoteAccessAudit;
import com.assetmanagement.backend.entity.RemoteAccessSession;
import com.assetmanagement.backend.entity.User;
import com.assetmanagement.backend.repository.DeviceRepository;
import com.assetmanagement.backend.repository.RemoteAccessAuditRepository;
import com.assetmanagement.backend.repository.RemoteAccessSessionRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Admin-browser side of the remote desktop relay.
 *
 * <p>Lifecycle of a session: REQUESTED -> AWAITING_CONSENT -> ACTIVE -> STREAMING -> (DISCONNECTED | CLOSED), or
 * a terminal DENIED / EXPIRED / CANCELLED / FAILED / BUSY before streaming starts. Exactly one party ends a session
 * ({@link #endSession}); every path (admin disconnect, agent disconnect, employee stop, timeout, replacement by a
 * newer request) funnels through the registry's atomic {@code removeSession}, so cleanup happens once.
 */
@Component
public class AdminRemoteDesktopWebSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(AdminRemoteDesktopWebSocketHandler.class);
    private static final int BUFFER_LIMIT = 4 * 1024 * 1024; // 4MB keeps control/file messages safe without starving cloud RAM
    /** Employee has 60s to answer; the relay gives the agent a little extra before declaring the request dead. */
    private static final long CONSENT_WATCHDOG_SECONDS = 90;

    private final RemoteDesktopRegistry registry;
    private final DeviceRepository deviceRepository;
    private final RemoteAccessSessionRepository sessionRepository;
    private final RemoteAccessAuditRepository auditRepository;
    private final WebSocketAuthService authService;
    private final WebSocketDiagnostics diagnostics;
    private final ObjectMapper objectMapper;
    private final ScheduledExecutorService watchdog = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "RemoteDesktop-ConsentWatchdog");
        t.setDaemon(true);
        return t;
    });

    public AdminRemoteDesktopWebSocketHandler(
            RemoteDesktopRegistry registry,
            DeviceRepository deviceRepository,
            RemoteAccessSessionRepository sessionRepository,
            RemoteAccessAuditRepository auditRepository,
            WebSocketAuthService authService,
            WebSocketDiagnostics diagnostics,
            ObjectMapper objectMapper) {
        this.registry = registry;
        this.deviceRepository = deviceRepository;
        this.sessionRepository = sessionRepository;
        this.auditRepository = auditRepository;
        this.authService = authService;
        this.diagnostics = diagnostics;
        this.objectMapper = objectMapper;
    }

    @PreDestroy
    void shutdown() {
        watchdog.shutdownNow();
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        session.setTextMessageSizeLimit(BUFFER_LIMIT);
        session.setBinaryMessageSizeLimit(BUFFER_LIMIT);
        diagnostics.onDesktopAdminOpen();

        log.info("[AdminDesktopWS] Admin connected from {} (wsId: {})", session.getRemoteAddress(), session.getId());

        try {
            Map<String, String> params = WebSocketAuthService.parseQueryParams(session.getUri());

            // 1. Authenticate + authorise (no anonymous / "first user" fallback)
            User adminUser = authService.authenticate(session, params);

            // 2. Resolve target device (must exist so the data-scope check is meaningful)
            Long deviceId = null;
            String deviceIdStr = params.get("deviceId");
            if (deviceIdStr != null && !deviceIdStr.isBlank()) {
                try {
                    deviceId = Long.parseLong(deviceIdStr.trim());
                } catch (NumberFormatException ignored) {
                }
            }
            String serialNumber = params.get("serialNumber");

            Optional<Device> devOpt = Optional.empty();
            if (deviceId != null && deviceId > 0) {
                devOpt = deviceRepository.findById(deviceId);
            }
            if (devOpt.isEmpty() && serialNumber != null && !serialNumber.isBlank()) {
                devOpt = deviceRepository.findBySerialNumberIgnoreCase(serialNumber.trim());
            }
            if (devOpt.isEmpty()) {
                sendErrorAndClose(session, null, "Target device not found in system records", 4004);
                return;
            }
            Device device = devOpt.get();
            authService.authorizeDevice(adminUser, device);
            deviceId = device.getDeviceId();
            serialNumber = device.getSerialNumber();

            // 3. Locate the agent connection that belongs to exactly this device
            WebSocketSession agentSession = registry.getAgentSession(deviceId, serialNumber);
            if (agentSession == null || !agentSession.isOpen()) {
                sendErrorAndClose(session, null,
                        "The monitoring agent for device " + serialNumber + " is not currently connected for remote desktop. "
                                + "Please ensure the agent is running on the employee laptop.", 4004);
                return;
            }

            // 4. One session per laptop. The same admin re-requesting (retry, double click, React remount)
            //    supersedes the older request; a different admin is told the laptop is busy.
            RemoteDesktopRegistry.DesktopSessionPair existing = registry.findSessionForAgent(agentSession);
            if (existing != null) {
                if (existing.adminUserId != null && existing.adminUserId.equals(adminUser.getUserId())) {
                    log.info("[AdminDesktopWS] Superseding earlier session '{}' with a new request from the same admin.", existing.sessionId);
                    endSession(existing, "SUPERSEDED", "Superseded by a newer request from the same administrator", true, true);
                } else {
                    sendErrorAndClose(session, null,
                            "Another administrator already has a remote desktop request or session open on this laptop.", 4009);
                    return;
                }
            }

            // 5. Persist + audit
            String sessionId = UUID.randomUUID().toString();
            RemoteAccessSession dbSession = new RemoteAccessSession();
            dbSession.setSessionId(sessionId);
            dbSession.setDeviceId(deviceId);
            dbSession.setSerialNumber(serialNumber);
            dbSession.setAdminUserId(adminUser.getUserId());
            dbSession.setAdminEmail(adminUser.getEmail());
            String adminDisplayName = (adminUser.getFirstName() != null && !adminUser.getFirstName().isBlank())
                    ? adminUser.getFirstName() + (adminUser.getLastName() != null && !adminUser.getLastName().isBlank() ? " " + adminUser.getLastName() : "")
                    : adminUser.getEmail();
            dbSession.setAdminName(adminDisplayName);
            dbSession.setStatus("REQUESTED");
            dbSession.setRequestedAt(LocalDateTime.now());
            dbSession.setConnectionType("WEBSOCKET_STREAM");
            sessionRepository.save(dbSession);
            recordAudit(sessionId, deviceId, adminUser.getUserId(), "SESSION_REQUESTED",
                    "Admin requested remote desktop access. Awaiting employee consent.");

            RemoteDesktopRegistry.DesktopSessionPair pair = new RemoteDesktopRegistry.DesktopSessionPair(
                    sessionId, session, agentSession, deviceId, serialNumber,
                    adminUser.getUserId(), adminUser.getEmail(), adminDisplayName);
            registry.registerSession(pair);

            // 6. Ask the employee's agent for consent
            safeSend(agentSession, new TextMessage(objectMapper.writeValueAsString(RemoteDesktopMessage.builder()
                    .messageType("REMOTE_ACCESS_REQUEST")
                    .sessionId(sessionId)
                    .deviceId(deviceId)
                    .serialNumber(serialNumber)
                    .adminName(adminDisplayName)
                    .adminEmail(adminUser.getEmail())
                    .timestamp(System.currentTimeMillis())
                    .build())));

            safeSend(session, new TextMessage(objectMapper.writeValueAsString(RemoteDesktopMessage.builder()
                    .messageType("REQUEST_PENDING")
                    .sessionId(sessionId)
                    .deviceId(deviceId)
                    .serialNumber(serialNumber)
                    .adminName(adminDisplayName)
                    .payload("Remote desktop request sent to employee. Awaiting approval on target device...")
                    .timestamp(System.currentTimeMillis())
                    .build())));

            // 7. If the agent never answers (hung, crashed, prompt blocked) the admin must not wait forever
            watchdog.schedule(() -> onConsentTimeout(sessionId), CONSENT_WATCHDOG_SECONDS, TimeUnit.SECONDS);

            log.info("[AdminDesktopWS] [sessionId={}] Remote desktop request sent for device '{}' by admin '{}'",
                    sessionId, serialNumber, adminUser.getEmail());

        } catch (WebSocketAuthService.AuthFailure af) {
            diagnostics.record("AdminDesktopWS", "AUTH_FAIL code=" + af.closeCode);
            log.warn("[AdminDesktopWS] Rejected connection {}: {}", session.getId(), af.getMessage());
            sendErrorAndClose(session, null, af.getMessage(), af.closeCode);
        } catch (Exception e) {
            diagnostics.onError("AdminDesktopWS", e.getClass().getSimpleName() + ": " + e.getMessage());
            log.error("[AdminDesktopWS] Error during connection establishment: {}", e.getMessage(), e);
            sendErrorAndClose(session, null, "Failed to initialize remote desktop: " + e.getMessage(), 1011);
        }
    }

    private void onConsentTimeout(String sessionId) {
        RemoteDesktopRegistry.DesktopSessionPair pair = registry.getSession(sessionId);
        if (pair != null && !pair.approved) {
            log.warn("[AdminDesktopWS] [sessionId={}] No consent response from agent within {}s; expiring.",
                    sessionId, CONSENT_WATCHDOG_SECONDS);
            endSession(pair, "EXPIRED", "No response from the employee's agent within " + CONSENT_WATCHDOG_SECONDS + " seconds", true, true);
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        try {
            RemoteDesktopMessage msg = objectMapper.readValue(message.getPayload(), RemoteDesktopMessage.class);
            if (msg.getMessageType() == null) return;

            RemoteDesktopRegistry.DesktopSessionPair pair = registry.getByAdminWs(session);
            if (pair == null) {
                log.debug("[AdminDesktopWS] Message '{}' from admin session {} with no live remote session", msg.getMessageType(), session.getId());
                return;
            }

            switch (msg.getMessageType()) {
                case "INPUT", "CLIPBOARD", "FILE_TRANSFER_META", "FILE_TRANSFER_CHUNK" -> {
                    // Only after the employee approved. The session id is stamped by the relay, never trusted
                    // from the browser, so the agent can tie every input to the consented session.
                    if (pair.approved && pair.agentSession != null && pair.agentSession.isOpen()) {
                        msg.setSessionId(pair.sessionId);
                        safeSend(pair.agentSession, new TextMessage(objectMapper.writeValueAsString(msg)));
                        if ("CLIPBOARD".equals(msg.getMessageType())) {
                            recordAudit(pair.sessionId, pair.deviceId, pair.adminUserId, "CLIPBOARD_SHARED", "Clipboard text synced to remote device");
                        } else if ("FILE_TRANSFER_META".equals(msg.getMessageType())) {
                            recordAudit(pair.sessionId, pair.deviceId, pair.adminUserId, "FILE_TRANSFERRED",
                                    "File send initiated: " + msg.getFileName() + " (" + msg.getFileSize() + " bytes)");
                        }
                    }
                }
                case "DISCONNECT" -> endSession(pair, "CLOSED", "Admin clicked disconnect", true, false);
                case "PING" -> safeSend(session, new TextMessage(objectMapper.writeValueAsString(
                        RemoteDesktopMessage.builder().messageType("PONG").timestamp(System.currentTimeMillis()).build())));
                default -> log.debug("[AdminDesktopWS] Ignoring admin messageType '{}'", msg.getMessageType());
            }
        } catch (Exception e) {
            log.error("[AdminDesktopWS] Error handling message from admin {}: {}", session.getId(), e.getMessage());
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        log.info("[AdminDesktopWS] Admin connection closed: wsId={}, status={}", session.getId(), status);
        RemoteDesktopRegistry.DesktopSessionPair pair = registry.getByAdminWs(session);
        if (pair != null) {
            endSession(pair, "CLOSED", "Admin closed connection (" + (status.getReason() != null ? status.getReason() : status.getCode()) + ")", true, false);
        }
    }

    /**
     * Ends a session exactly once.
     *
     * @param dbStatus       final status for pre-stream sessions (ignored for streaming ones, which become DISCONNECTED)
     * @param notifyAgent    tell the agent to drop the prompt / stop streaming (consent revoked)
     * @param notifyAdmin    tell the admin browser (false when the admin is the one who ended it)
     */
    void endSession(RemoteDesktopRegistry.DesktopSessionPair pair, String dbStatus, String reason,
                    boolean notifyAgent, boolean notifyAdmin) {
        if (registry.removeSession(pair.sessionId) == null) {
            return; // someone else already ended it
        }
        try {
            if (notifyAgent && pair.agentSession != null && pair.agentSession.isOpen()) {
                safeSend(pair.agentSession, new TextMessage(objectMapper.writeValueAsString(RemoteDesktopMessage.builder()
                        .messageType("DISCONNECT").sessionId(pair.sessionId).payload(reason)
                        .timestamp(System.currentTimeMillis()).build())));
            }
            if (notifyAdmin && pair.adminSession != null && pair.adminSession.isOpen()) {
                String type = switch (dbStatus) {
                    case "EXPIRED" -> "EXPIRED";
                    case "SUPERSEDED" -> "CANCELLED";
                    default -> "DISCONNECTED";
                };
                safeSend(pair.adminSession, new TextMessage(objectMapper.writeValueAsString(RemoteDesktopMessage.builder()
                        .messageType(type).sessionId(pair.sessionId).payload(reason)
                        .timestamp(System.currentTimeMillis()).build())));
            }

            sessionRepository.findBySessionId(pair.sessionId).ifPresent(db -> {
                String current = db.getStatus();
                boolean streamed = "ACTIVE".equals(current) || "APPROVED".equals(current) || "STREAMING".equals(current);
                db.setStatus(streamed ? "DISCONNECTED" : ("SUPERSEDED".equals(dbStatus) ? "CANCELLED" : ("CLOSED".equals(dbStatus) ? "CANCELLED" : dbStatus)));
                db.setEndedAt(LocalDateTime.now());
                db.setTerminationReason(reason != null && reason.length() > 250 ? reason.substring(0, 250) : reason);
                sessionRepository.save(db);
            });
            recordAudit(pair.sessionId, pair.deviceId, pair.adminUserId, "DISCONNECTED", reason);
            log.info("[AdminDesktopWS] [sessionId={}] Session ended: {}", pair.sessionId, reason);
        } catch (Exception e) {
            log.error("[AdminDesktopWS] Error closing session {}: {}", pair.sessionId, e.getMessage());
        }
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
            log.warn("[AdminDesktopWS] Failed to save audit record: {}", e.getMessage());
        }
    }

    private void safeSend(WebSocketSession session, org.springframework.web.socket.WebSocketMessage<?> message) {
        if (session != null && session.isOpen()) {
            synchronized (session) {
                try {
                    session.sendMessage(message);
                } catch (IOException | IllegalStateException e) {
                    log.error("[AdminDesktopWS] Failed to send message to session {}: {}", session.getId(), e.getMessage());
                }
            }
        }
    }

    private void sendErrorAndClose(WebSocketSession session, String sessionId, String errorMsg, int closeCode) {
        try {
            if (session.isOpen()) {
                RemoteDesktopMessage err = RemoteDesktopMessage.error(sessionId, errorMsg);
                safeSend(session, new TextMessage(objectMapper.writeValueAsString(err)));
                session.close(new CloseStatus(closeCode, errorMsg.length() > 100 ? errorMsg.substring(0, 100) : errorMsg));
                diagnostics.record("AdminDesktopWS", "ERROR_CLOSED code=" + closeCode);
                log.debug("[AdminDesktopWS] Sent ERROR and closed wsId={} with code={}", session.getId(), closeCode);
            }
        } catch (Exception e) {
            diagnostics.onError("AdminDesktopWS", "closeFail code=" + closeCode + ": " + e.getMessage());
            log.warn("[AdminDesktopWS] Failed to send error/close for wsId={} (code={}): {}", session.getId(), closeCode, e.getMessage());
        }
    }
}
