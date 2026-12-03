package org.example.agent.sender;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.example.agent.config.AgentConfig;
import org.example.agent.model.AssetReport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;

/**
 * Handles serializing and transmitting device telemetry reports to configured backend targets.
 * Broadcasts telemetry to BOTH Local (http://localhost:8080) and Cloud (Render).
 */
public class AgentSender {

    private static final Logger log = LoggerFactory.getLogger(AgentSender.class);

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public AgentSender() {
        this.httpClient = AgentConfig.createHttpClient(AgentConfig.getConnectTimeout());

        this.objectMapper = new ObjectMapper();
        this.objectMapper.registerModule(new JavaTimeModule());
        this.objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    /**
     * Submits an AssetReport payload to all configured backend targets (both local and Render cloud).
     *
     * @param report Collected telemetry report for this employee machine
     */
    public void sendReport(AssetReport report) {
        if (report == null) {
            log.error("Cannot send report: report object is null");
            return;
        }

        try {
            String json = objectMapper.writeValueAsString(report);
            String host = report.getOs() == null ? "N/A" : report.getOs().getHostname();
            log.info("Submitting telemetry report (assetTag={}, serial={}, host={}, jsonChars={})",
                    report.getAssetTag(), report.getSerialNumber(), host, json.length());

            List<String> targetUrls = AgentConfig.getReportTargetUrls();
            int successCount = 0;

            for (String targetUrl : targetUrls) {
                log.debug("Sending telemetry report to {}", targetUrl);
                long startTime = System.currentTimeMillis();

                try {
                    HttpRequest request = HttpRequest.newBuilder()
                            .uri(URI.create(targetUrl))
                            .timeout(AgentConfig.getRequestTimeout())
                            .header("Content-Type", "application/json")
                            .header("Accept", "application/json")
                            .header("User-Agent", "AssetMonitoringAgent/" + AgentConfig.AGENT_VERSION + " (Windows)")
                            .POST(HttpRequest.BodyPublishers.ofString(json))
                            .build();

                    HttpResponse<String> response = httpClient.send(
                            request,
                            HttpResponse.BodyHandlers.ofString()
                    );

                    long elapsed = System.currentTimeMillis() - startTime;
                    int statusCode = response.statusCode();

                    if (statusCode >= 200 && statusCode < 300) {
                        log.info("Telemetry report accepted by {} (HTTP {} in {} ms): {}",
                                targetUrl, statusCode, elapsed, response.body());
                        successCount++;
                    } else if (statusCode == 502 || statusCode == 503 || statusCode == 504) {
                        log.warn("Backend warming up / unavailable (HTTP {} in {} ms) for {}; next cycle will retry.",
                                statusCode, elapsed, targetUrl);
                    } else {
                        log.error("Telemetry report rejected (HTTP {} in {} ms) for {}: {}",
                                statusCode, elapsed, targetUrl, response.body());
                    }

                } catch (ConnectException e) {
                    log.warn("Target unreachable (server not running or port closed): {}", targetUrl);
                } catch (HttpConnectTimeoutException e) {
                    log.warn("Connection timed out to {}: {}", targetUrl, e.getMessage());
                } catch (HttpTimeoutException e) {
                    log.warn("Request timed out waiting for {} ({}s limit): {}",
                            targetUrl, AgentConfig.REQUEST_TIMEOUT_SECONDS, e.getMessage());
                } catch (IOException e) {
                    log.error("I/O error communicating with {}: {}", targetUrl, e.getMessage());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    log.warn("Telemetry submission interrupted for {}", targetUrl);
                    return;
                } catch (Exception e) {
                    log.error("Unexpected transmission error for {}", targetUrl, e);
                }
            }

            if (successCount > 0) {
                log.info("Telemetry cycle delivered to {} target backend(s).", successCount);
            } else {
                log.warn("Could not deliver telemetry report to any configured target; retrying in {}s.",
                        AgentConfig.MONITORING_INTERVAL_MS / 1000);
            }

        } catch (Exception e) {
            log.error("Report serialization/unexpected error", e);
        }
    }
}
