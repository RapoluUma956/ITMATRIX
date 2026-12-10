package com.assetmanagement.backend.websocket;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Lightweight, non-PII diagnostic tracker for WebSocket lifecycle events across
 * agent and admin handlers. Stores only event types, timings, and close codes
 * (never tokens, emails, IP addresses, or device identifiers).
 */
@Component
public class WebSocketDiagnostics {

    private static final int MAX_EVENTS = 30;

    private final long startedAtMs = System.currentTimeMillis();
    private final AtomicLong terminalAgentOpens = new AtomicLong();
    private final AtomicLong terminalAgentRegisters = new AtomicLong();
    private final AtomicLong desktopAgentOpens = new AtomicLong();
    private final AtomicLong desktopAgentRegisters = new AtomicLong();
    private final AtomicLong terminalAdminOpens = new AtomicLong();
    private final AtomicLong desktopAdminOpens = new AtomicLong();
    private final AtomicLong wsErrors = new AtomicLong();
    private final ConcurrentLinkedDeque<String> recentEvents = new ConcurrentLinkedDeque<>();

    public void record(String component, String event) {
        String entry = Instant.now() + " [" + component + "] " + event;
        recentEvents.addLast(entry);
        while (recentEvents.size() > MAX_EVENTS) {
            recentEvents.pollFirst();
        }
    }

    public void onTerminalAgentOpen() {
        terminalAgentOpens.incrementAndGet();
        record("AgentTerminalWS", "OPEN");
    }

    public void onTerminalAgentRegisterOk(long dbMs) {
        terminalAgentRegisters.incrementAndGet();
        record("AgentTerminalWS", "REGISTER_OK dbMs=" + dbMs);
    }

    public void onDesktopAgentOpen() {
        desktopAgentOpens.incrementAndGet();
        record("AgentDesktopWS", "OPEN");
    }

    public void onDesktopAgentRegisterOk(long dbMs) {
        desktopAgentRegisters.incrementAndGet();
        record("AgentDesktopWS", "REGISTER_ACK dbMs=" + dbMs);
    }

    public void onTerminalAdminOpen() {
        terminalAdminOpens.incrementAndGet();
        record("AdminTerminalWS", "OPEN");
    }

    public void onDesktopAdminOpen() {
        desktopAdminOpens.incrementAndGet();
        record("AdminDesktopWS", "OPEN");
    }

    public void onError(String component, String summary) {
        wsErrors.incrementAndGet();
        record(component, "ERR: " + summary);
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("uptimeSeconds", (System.currentTimeMillis() - startedAtMs) / 1000L);
        map.put("terminalAgentOpens", terminalAgentOpens.get());
        map.put("terminalAgentRegisters", terminalAgentRegisters.get());
        map.put("desktopAgentOpens", desktopAgentOpens.get());
        map.put("desktopAgentRegisters", desktopAgentRegisters.get());
        map.put("terminalAdminOpens", terminalAdminOpens.get());
        map.put("desktopAdminOpens", desktopAdminOpens.get());
        map.put("wsErrors", wsErrors.get());
        List<String> events = new ArrayList<>(recentEvents);
        map.put("recentEvents", events);
        return map;
    }
}
