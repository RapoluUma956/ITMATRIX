package com.assetmanagement.backend.websocket;

import jakarta.websocket.server.ServerContainer;
import org.springframework.boot.web.servlet.ServletContextInitializer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final AdminTerminalWebSocketHandler adminHandler;
    private final AgentTerminalWebSocketHandler agentHandler;
    private final AdminRemoteDesktopWebSocketHandler adminDesktopHandler;
    private final AgentRemoteDesktopWebSocketHandler agentDesktopHandler;

    public WebSocketConfig(
            AdminTerminalWebSocketHandler adminHandler,
            AgentTerminalWebSocketHandler agentHandler,
            AdminRemoteDesktopWebSocketHandler adminDesktopHandler,
            AgentRemoteDesktopWebSocketHandler agentDesktopHandler) {
        this.adminHandler = adminHandler;
        this.agentHandler = agentHandler;
        this.adminDesktopHandler = adminDesktopHandler;
        this.agentDesktopHandler = agentDesktopHandler;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        // Terminal WebSocket Endpoints
        registry.addHandler(adminHandler, "/ws/terminal/admin")
                .setAllowedOriginPatterns("*");

        registry.addHandler(agentHandler, "/ws/terminal/agent")
                .setAllowedOriginPatterns("*");

        // Remote Desktop WebSocket Endpoints (AnyDesk-like live stream & control)
        registry.addHandler(adminDesktopHandler, "/ws/remote-desktop/admin")
                .setAllowedOriginPatterns("*");

        registry.addHandler(agentDesktopHandler, "/ws/remote-desktop/agent")
                .setAllowedOriginPatterns("*");
    }

    /**
     * Configure WebSocket container buffer sizes to permanently prevent
     * RFC 6455 Error 1009 ("The decoded text message was too big for the output buffer").
     * Max buffer size set to 10MB for high-res screen frames.
     */
    @Bean
    public ServletContextInitializer configureWebSocketContainer() {
        return servletContext -> {
            Object attr = servletContext.getAttribute("jakarta.websocket.server.ServerContainer");
            if (attr instanceof ServerContainer container) {
                container.setDefaultMaxTextMessageBufferSize(10 * 1024 * 1024); // 10 MB
                container.setDefaultMaxBinaryMessageBufferSize(10 * 1024 * 1024); // 10 MB
                container.setDefaultMaxSessionIdleTimeout(0L); // 0 = Infinite keep-alive; sessions not terminated by idle timeout
                container.setAsyncSendTimeout(30000L);
            }
        };
    }
}
