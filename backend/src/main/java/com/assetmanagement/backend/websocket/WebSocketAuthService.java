package com.assetmanagement.backend.websocket;

import com.assetmanagement.backend.entity.Device;
import com.assetmanagement.backend.entity.User;
import com.assetmanagement.backend.repository.UserRepository;
import com.assetmanagement.backend.security.AuthorizationService;
import com.assetmanagement.backend.security.AuthorizedScope;
import com.assetmanagement.backend.security.JwtClaims;
import com.assetmanagement.backend.security.JwtService;
import com.assetmanagement.backend.service.RbacService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Authenticates and authorises admin-side WebSocket connections (remote desktop and remote terminal).
 *
 * <p>Both endpoints give the caller control of an employee's computer, so the checks mirror (and are at least as
 * strict as) the REST {@code SecurityInterceptor}: a valid, unexpired access token, an ACTIVE account, no pending
 * forced password reset, WRITE access to the Employees &amp; Devices module, and the target device inside the
 * caller's data scope. There is deliberately no "fall back to the first active user" path.
 */
@Component
public class WebSocketAuthService {

    private static final Logger log = LoggerFactory.getLogger(WebSocketAuthService.class);

    public static final String MODULE = "EMPLOYEES_DEVICES";

    /** Failure that is safe to show to the admin UI. */
    public static class AuthFailure extends Exception {
        public final int closeCode;

        public AuthFailure(int closeCode, String message) {
            super(message);
            this.closeCode = closeCode;
        }
    }

    private final JwtService jwtService;
    private final UserRepository userRepository;
    private final RbacService rbacService;
    private final AuthorizationService authorizationService;

    public WebSocketAuthService(JwtService jwtService, UserRepository userRepository, RbacService rbacService,
                                AuthorizationService authorizationService) {
        this.jwtService = jwtService;
        this.userRepository = userRepository;
        this.rbacService = rbacService;
        this.authorizationService = authorizationService;
    }

    public User authenticate(WebSocketSession session, Map<String, String> params) throws AuthFailure {
        String token = params.get("token");
        if (token == null || token.isBlank()) {
            String authHeader = session.getHandshakeHeaders().getFirst("Authorization");
            if (authHeader != null && authHeader.startsWith("Bearer ")) {
                token = authHeader.substring(7).trim();
            }
        }
        if (token == null || token.isBlank()) {
            log.warn("WebSocket auth rejected on {}: missing session token", safePath(session));
            throw new AuthFailure(4001, "Authentication required: your session token is missing. Please sign in again.");
        }

        JwtClaims claims;
        try {
            claims = jwtService.validateAndParse(token);
        } catch (Exception e) {
            log.warn("WebSocket auth rejected on {}: invalid/expired JWT ({})", safePath(session), e.getMessage());
            throw new AuthFailure(4001, "Authentication failed: your session has expired. Please sign in again.");
        }
        if (claims.passwordChangeRequired()) {
            log.warn("WebSocket auth rejected for userId={}: password change required", claims.userId());
            throw new AuthFailure(4003, "Password reset required before using remote access.");
        }
        User user = userRepository.findById(claims.userId())
                .filter(u -> "ACTIVE".equalsIgnoreCase(u.getAccountStatus()))
                .orElseThrow(() -> {
                    log.warn("WebSocket auth rejected for userId={}: inactive or missing user", claims.userId());
                    return new AuthFailure(4003, "Unauthorized: user account is inactive or not found.");
                });

        Object level = rbacService.getEffectivePermissions(user).getOrDefault(MODULE, "HIDE");
        if (!"WRITE".equalsIgnoreCase(String.valueOf(level))) {
            log.warn("WebSocket auth denied for user={} (level={} on {})", user.getEmail(), level, MODULE);
            throw new AuthFailure(4003, "Access denied: remote access requires write permission on Employees & Devices.");
        }
        log.debug("WebSocket authenticated admin={} for {}", user.getEmail(), safePath(session));
        return user;
    }

    private static String safePath(WebSocketSession session) {
        return (session != null && session.getUri() != null) ? session.getUri().getPath() : "<unknown>";
    }

    /** Ensures the device is within the user's data scope (ALL, or assigned/own employees' devices). */
    public void authorizeDevice(User user, Device device) throws AuthFailure {
        AuthorizedScope scope = authorizationService.getAuthorizedScope(user, MODULE);
        if (scope.isAll()) return;
        Set<Long> allowed = authorizationService.resolveAuthorizedDeviceIds(scope);
        if (allowed == null || !allowed.contains(device.getDeviceId())) {
            log.warn("WebSocket device access denied: user={} deviceId={}", user.getEmail(), device.getDeviceId());
            throw new AuthFailure(4003, "Access denied: this device is outside your authorised scope.");
        }
    }

    public static Map<String, String> parseQueryParams(URI uri) {
        Map<String, String> map = new HashMap<>();
        if (uri == null || uri.getRawQuery() == null) return map;
        for (String pair : uri.getRawQuery().split("&")) {
            int idx = pair.indexOf('=');
            if (idx > 0) {
                map.put(pair.substring(0, idx), URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8));
            }
        }
        return map;
    }
}
