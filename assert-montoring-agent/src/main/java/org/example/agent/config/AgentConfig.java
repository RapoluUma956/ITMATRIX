package org.example.agent.config;

import org.example.agent.StartupManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Centralized configuration for the Asset Monitoring Agent.
 *
 * Supports dual broadcasting to BOTH:
 * 1. Local Network Backend (http://192.168.140.127:8080)
 * 2. Production Cloud Render Backend (https://itmatrix.onrender.com)
 * 3. Any additional custom endpoint specified in server_url.txt or AGENT_SERVER_URL.
 */
public final class AgentConfig {

    public static final String LOCAL_BACKEND_URL = "http://192.168.140.127:8080";
    public static final String PRODUCTION_BACKEND_URL = "https://itmatrix.onrender.com";
    public static final String REPORT_ENDPOINT_PATH = "/api/agent/report";

    public static final int CONNECT_TIMEOUT_SECONDS = 15;
    public static final int REQUEST_TIMEOUT_SECONDS = 45;
    public static final long MONITORING_INTERVAL_MS = 30_000L;
    public static final String AGENT_VERSION = "1.0.0";

    private AgentConfig() {
    }

    /**
     * Resolves all active target report URLs.
     * By default broadcasts to BOTH Local Network (http://192.168.140.127:8080) and Render Cloud.
     */
    public static List<String> getReportTargetUrls() {
        Set<String> targets = new LinkedHashSet<>();

        // 1. Local backend target (unless explicitly disabled)
        String disableLocal = System.getenv("AGENT_DISABLE_LOCAL");
        if (!"true".equalsIgnoreCase(disableLocal) && !Boolean.getBoolean("agent.disable.local")) {
            targets.add(LOCAL_BACKEND_URL + REPORT_ENDPOINT_PATH);
        }

        // 2. Production Render cloud target (unless explicitly disabled)
        String disableCloud = System.getenv("AGENT_DISABLE_CLOUD");
        if (!"true".equalsIgnoreCase(disableCloud) && !Boolean.getBoolean("agent.disable.cloud")) {
            targets.add(PRODUCTION_BACKEND_URL + REPORT_ENDPOINT_PATH);
        }

        // 3. Custom target from environment variable or server_url.txt
        String customUrl = resolveRawConfiguredUrl();
        if (customUrl != null && !customUrl.isBlank()) {
            String norm = normalizeToBaseUrl(customUrl);
            targets.add(norm + REPORT_ENDPOINT_PATH);
        }

        // Ensure at least one target is present
        if (targets.isEmpty()) {
            targets.add(LOCAL_BACKEND_URL + REPORT_ENDPOINT_PATH);
            targets.add(PRODUCTION_BACKEND_URL + REPORT_ENDPOINT_PATH);
        }

        return new ArrayList<>(targets);
    }

    /**
     * Resolves all active WebSocket target URLs for a given endpoint path.
     * E.g. for "/ws/terminal/agent" ->
     *   [ws://192.168.140.127:8080/ws/terminal/agent, wss://itmatrix.onrender.com/ws/terminal/agent]
     */
    public static List<String> getWebSocketTargetUrls(String endpointPath) {
        Set<String> wsTargets = new LinkedHashSet<>();
        String path = (endpointPath == null || endpointPath.isBlank()) ? "" : (endpointPath.startsWith("/") ? endpointPath : "/" + endpointPath);

        // 1. Local WebSocket target
        String disableLocal = System.getenv("AGENT_DISABLE_LOCAL");
        if (!"true".equalsIgnoreCase(disableLocal) && !Boolean.getBoolean("agent.disable.local")) {
            wsTargets.add(toWsUrl(LOCAL_BACKEND_URL) + path);
        }

        // 2. Production Render cloud WebSocket target
        String disableCloud = System.getenv("AGENT_DISABLE_CLOUD");
        if (!"true".equalsIgnoreCase(disableCloud) && !Boolean.getBoolean("agent.disable.cloud")) {
            wsTargets.add(toWsUrl(PRODUCTION_BACKEND_URL) + path);
        }

        // 3. Custom target if configured
        String customUrl = resolveRawConfiguredUrl();
        if (customUrl != null && !customUrl.isBlank()) {
            String norm = normalizeToBaseUrl(customUrl);
            wsTargets.add(toWsUrl(norm) + path);
        }

        if (wsTargets.isEmpty()) {
            wsTargets.add(toWsUrl(LOCAL_BACKEND_URL) + path);
            wsTargets.add(toWsUrl(PRODUCTION_BACKEND_URL) + path);
        }

        return new ArrayList<>(wsTargets);
    }

    /** Returns true when {@code url} targets the configured local/LAN backend rather than cloud. */
    public static boolean isLocalTargetUrl(String url) {
        if (url == null) return false;
        return url.startsWith(LOCAL_BACKEND_URL)
                || url.startsWith(toWsUrl(LOCAL_BACKEND_URL))
                || url.contains("localhost")
                || url.contains("127.0.0.1");
    }

    public static String toWsUrl(String httpBaseUrl) {
        String base = normalizeToBaseUrl(httpBaseUrl);
        if (base.startsWith("https://")) {
            return "wss://" + base.substring("https://".length());
        } else if (base.startsWith("http://")) {
            return "ws://" + base.substring("http://".length());
        }
        return "ws://" + base;
    }

    public static String getBaseUrl() {
        return LOCAL_BACKEND_URL;
    }

    public static String getReportUrl() {
        return LOCAL_BACKEND_URL + REPORT_ENDPOINT_PATH;
    }

    public static String getWebSocketBaseUrl() {
        return toWsUrl(LOCAL_BACKEND_URL);
    }

    public static String getWebSocketUrl(String endpointPath) {
        String path = (endpointPath == null || endpointPath.isBlank()) ? "" : (endpointPath.startsWith("/") ? endpointPath : "/" + endpointPath);
        return toWsUrl(LOCAL_BACKEND_URL) + path;
    }

    public static Duration getConnectTimeout() {
        return Duration.ofSeconds(CONNECT_TIMEOUT_SECONDS);
    }

    public static Duration getRequestTimeout() {
        return Duration.ofSeconds(REQUEST_TIMEOUT_SECONDS);
    }

    /**
     * Creates an SSLContext that trusts all certificates to handle corporate SSL interception/MITM
     * and prevent PKIX path building exceptions when communicating with Render cloud over WSS/HTTPS.
     */
    public static SSLContext createTrustingSslContext() {
        try {
            TrustManager[] trustAllCerts = new TrustManager[]{
                    new X509TrustManager() {
                        @Override
                        public X509Certificate[] getAcceptedIssuers() {
                            return new X509Certificate[0];
                        }

                        @Override
                        public void checkClientTrusted(X509Certificate[] certs, String authType) {
                        }

                        @Override
                        public void checkServerTrusted(X509Certificate[] certs, String authType) {
                        }
                    }
            };
            SSLContext sc = SSLContext.getInstance("TLS");
            sc.init(null, trustAllCerts, new SecureRandom());
            return sc;
        } catch (Exception e) {
            LoggerFactory.getLogger(AgentConfig.class)
                    .warn("Failed to initialize trusting SSLContext, falling back to default: {}", e.getMessage());
            try {
                return SSLContext.getDefault();
            } catch (Exception ex) {
                throw new RuntimeException("Cannot obtain SSLContext", ex);
            }
        }
    }

    /**
     * Builds a configured HttpClient with SSL context and timeouts for reliable dual reporting & WebSockets.
     */
    public static HttpClient createHttpClient(Duration timeout) {
        return HttpClient.newBuilder()
                .sslContext(createTrustingSslContext())
                .connectTimeout(timeout != null ? timeout : getConnectTimeout())
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public static void clearCache() {
    }

    private static String resolveRawConfiguredUrl() {
        String envUrl = System.getenv("AGENT_SERVER_URL");
        if (envUrl != null && !envUrl.isBlank()) {
            return envUrl.trim();
        }

        String propUrl = System.getProperty("agent.server.url");
        if (propUrl != null && !propUrl.isBlank()) {
            return propUrl.trim();
        }

        File localConfigFile = new File("server_url.txt");
        String fromFile = readUrlFromFile(localConfigFile);
        if (fromFile != null) {
            return fromFile;
        }

        try {
            File exeFile = StartupManager.detectApplicationExecutable();
            if (exeFile != null && exeFile.getParentFile() != null) {
                File exeConfigFile = new File(exeFile.getParentFile(), "server_url.txt");
                fromFile = readUrlFromFile(exeConfigFile);
                if (fromFile != null) {
                    return fromFile;
                }
            }
        } catch (Exception ignored) {
        }

        return null;
    }

    private static String readUrlFromFile(File file) {
        if (file != null && file.exists() && file.isFile() && file.canRead()) {
            try {
                List<String> lines = Files.readAllLines(file.toPath());
                for (String line : lines) {
                    String trimmed = line.trim();
                    if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                        return trimmed;
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    public static String normalizeToBaseUrl(String raw) {
        if (raw == null || raw.isBlank()) {
            return LOCAL_BACKEND_URL;
        }

        String url = raw.trim();
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }

        if (url.endsWith(REPORT_ENDPOINT_PATH)) {
            url = url.substring(0, url.length() - REPORT_ENDPOINT_PATH.length());
        } else if (url.endsWith("/api/v1/agent/report")) {
            url = url.substring(0, url.length() - "/api/v1/agent/report".length());
        }

        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }

        try {
            URI uri = URI.create(url);
            if (uri.getScheme() != null && uri.getHost() != null) {
                return url;
            }
        } catch (Exception ignored) {
        }

        return LOCAL_BACKEND_URL;
    }
}
