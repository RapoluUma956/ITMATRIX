
package org.example.agent;
import org.example.agent.collector.DeviceCollector;
import org.example.agent.config.AgentConfig;
import org.example.agent.model.AssetReport;
import org.example.agent.terminal.AgentTerminalClient;
import org.example.agent.model.BatteryInfo;
import org.example.agent.model.MemoryInfo;
import org.example.agent.model.NetworkInfo;
import org.example.agent.model.OsInfo;
import org.example.agent.model.SecurityInfo;
import org.example.agent.model.StorageInfo;
import org.example.agent.model.SoftwareInfo;
import org.example.agent.sender.AgentSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

public class AgentApplication {

    private static final long MONITORING_INTERVAL = 30_000;

    public static void main(String[] args) {

        // 0. If started on a non-Default secondary desktop inside the user's Windows session
        //    (e.g. automated runner / hidden WindowStation desktop), re-launch onto WinSta0\Default
        //    so consent dialogs, screen capture, and GUI windows appear on the employee's real desktop.
        try {
            if (org.example.agent.util.WindowsSession.isInteractiveSession()
                    && !org.example.agent.util.WindowsSession.isOnDefaultDesktop()) {
                if (org.example.agent.util.WindowsSession.relaunchSelfOnDefaultDesktop()) {
                    return;
                }
            }
        } catch (Throwable ignored) {
        }

        // 1. Single-instance enforcement: prevent duplicate running processes
        if (!StartupManager.acquireInstanceLock()) {
            return;
        }

        // 2. When running in background without console window, write output to agent.log
        try {
            File logFile = new File("agent.log");
            if (logFile.exists() && logFile.length() > 5 * 1024 * 1024) {
                File oldLog = new File("agent.log.old");
                if (oldLog.exists()) {
                    oldLog.delete();
                }
                logFile.renameTo(oldLog);
            }
            PrintStream logStream = new PrintStream(new FileOutputStream(new File("agent.log"), true), true, StandardCharsets.UTF_8);
            System.setOut(logStream);
            System.setErr(logStream);
        } catch (Exception ignored) {
        }

        final Logger log = LoggerFactory.getLogger(AgentApplication.class);

        log.info("========== ASSET MONITORING AGENT STARTING ==========");

        // 3. Automatic Windows Startup registration
        try {
            StartupManager.registerStartup();
        } catch (Exception e) {
            log.error("Startup registration check failed: {}", e.getMessage());
        }

        log.info("Continuous monitoring started | interval={}s | reportUrls={} | wsRelays={} | httpTimeout={}s",
                AgentConfig.MONITORING_INTERVAL_MS / 1000,
                AgentConfig.getReportTargetUrls(),
                AgentConfig.getWebSocketTargetUrls("/ws"),
                AgentConfig.REQUEST_TIMEOUT_SECONDS);

        // 4. Start Outbound Remote Terminal Client in background daemon thread
        try {
            oshi.SystemInfo sysInfo = new oshi.SystemInfo();
            String sn = sysInfo.getHardware().getComputerSystem().getSerialNumber();
            String host = sysInfo.getOperatingSystem().getNetworkParams().getHostName();
            if (sn == null || sn.isBlank() || "unknown".equalsIgnoreCase(sn)) {
                sn = System.getenv("COMPUTERNAME");
            }
            if (host == null || host.isBlank()) {
                host = java.net.InetAddress.getLocalHost().getHostName();
            }
            AgentTerminalClient.startInBackground(sn != null ? sn.trim() : "UNKNOWN", host != null ? host.trim() : "UNKNOWN");

            // 5. Start Outbound Remote Desktop Client in background daemon thread
            org.example.agent.desktop.AgentRemoteDesktopClient.startInBackground(sn != null ? sn.trim() : "UNKNOWN", host != null ? host.trim() : "UNKNOWN");
        } catch (Exception e) {
            log.error("Could not start remote clients: {}", e.getMessage());
        }

        DeviceCollector collector = new DeviceCollector();
        AgentSender sender = new AgentSender();

        while (true) {
            try {
                log.info("Starting monitoring cycle...");
                AssetReport report = collector.collect();

                /*
                 * Always send the complete installed-software inventory.
                 * The backend compares this list with the database and marks
                 * previously installed applications missing from a valid scan
                 * as UNINSTALLED. Do not replace unchanged inventory with an
                 * empty list, because the backend would have nothing to compare.
                 */
                List<SoftwareInfo> currentSoftware = report.getInstalledSoftware();
                if (currentSoftware == null) {
                    log.warn("Software inventory is null. Backend must not infer uninstallations.");
                } else {
                    log.info("Installed software inventory collected: {} item(s)", currentSoftware.size());
                }

                if (report.getCpu() != null) {
                    log.debug("CPU: name={}, vendor={}, cores={}, threads={}, freq={}MHz, usage={}%",
                            report.getCpu().getName(), report.getCpu().getVendor(),
                            report.getCpu().getCores(), report.getCpu().getThreads(),
                            report.getCpu().getFrequencyMhz(), report.getCpu().getUsagePercent());
                }

                if (report.getMemory() != null) {
                    MemoryInfo memory = report.getMemory();
                    log.debug("Memory: total={}, used={}, avail={}, usage={}%, swapTotal={}, swapUsed={}",
                            formatBytes(memory.getTotal()), formatBytes(memory.getUsed()),
                            formatBytes(memory.getAvailable()), memory.getUsagePercent(),
                            formatBytes(memory.getSwapTotal()), formatBytes(memory.getSwapUsed()));
                }

                if (report.getStorage() != null) {
                    StorageInfo storage = report.getStorage();
                    log.debug("Storage: total={}, used={}, avail={}, usage={}%, type={}, model={}, health={}",
                            formatBytes(storage.getTotal()), formatBytes(storage.getUsed()),
                            formatBytes(storage.getAvailable()), storage.getUsagePercent(),
                            storage.getStorageType(), storage.getModel(), storage.getHealth());
                }

                if (report.getBattery() != null) {
                    BatteryInfo battery = report.getBattery();
                    log.debug("Battery: pct={}%, charging={}, health={}%, cycles={}, source={}",
                            battery.getPercentage(), battery.getCharging(),
                            battery.getHealthPercent(), battery.getCycleCount(), battery.getPowerSource());
                }

                if (report.getOs() != null) {
                    OsInfo os = report.getOs();
                    log.debug("OS: name={}, version={}, build={}, arch={}, host={}, bootTime={}, uptime={}",
                            os.getName(), os.getVersion(), os.getBuild(), os.getArchitecture(),
                            os.getHostname(), os.getBootTime(), formatUptime(os.getUptimeSeconds()));
                }

                if (report.getBios() != null) {
                    log.debug("BIOS: manufacturer={}, version={}, releaseDate={}",
                            report.getBios().getManufacturer(), report.getBios().getVersion(),
                            report.getBios().getReleaseDate());
                }

                if (report.getSecurity() != null) {
                    SecurityInfo security = report.getSecurity();
                    log.debug("Security: bitlocker={}, protection={}, volStatus={}, encPct={}%, method={}, secureBoot={}, tpmPresent={}, tpmEnabled={}, tpmVer={}",
                            security.getBitlockerEnabled(), security.getBitlockerProtectionStatus(),
                            security.getBitlockerVolumeStatus(), security.getBitlockerEncryptionPct(),
                            security.getBitlockerEncryptionMethod(), security.getSecureBootEnabled(),
                            security.getTpmPresent(), security.getTpmEnabled(), security.getTpmVersion());
                }

                if (report.getNetworks() != null && !report.getNetworks().isEmpty()) {
                    log.info("Collected {} network interface(s)", report.getNetworks().size());
                    for (NetworkInfo network : report.getNetworks()) {
                        log.debug("Network: name={}, type={}, net={}, mac={}, ipv4={}, ipv6={}, gateway={}, status={}, primary={}, speed={}Mbps",
                                network.getInterfaceName(), network.getInterfaceType(), network.getNetworkName(),
                                network.getMacAddress(), network.getIpv4Address(), network.getIpv6Address(),
                                network.getGateway(), network.getConnectionStatus(), network.isPrimary(), network.getSpeedMbps());
                    }
                } else {
                    log.info("No network information available in this cycle.");
                }

                if (report.getInstalledSoftware() != null && !report.getInstalledSoftware().isEmpty()) {
                    for (SoftwareInfo software : report.getInstalledSoftware()) {
                        log.debug("Software: name={}, version={}, publisher={}, path={}, installedAt={}, status={}",
                                software.getSoftwareName(), software.getVersion(), software.getPublisher(),
                                software.getInstallLocation(), software.getInstalledAt(), software.getStatus());
                    }
                }

                log.debug("Agent version={}, collectedAt={}", report.getAgentVersion(), report.getCollectedAt());

                sender.sendReport(report);

                log.info("Monitoring cycle completed. Next collection in {}s.",
                        AgentConfig.MONITORING_INTERVAL_MS / 1000);

                Thread.sleep(AgentConfig.MONITORING_INTERVAL_MS);

            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                log.info("Agent monitoring stopped (interrupted). Exiting...");
                break;
            } catch (Exception e) {
                log.error("Unhandled error during monitoring cycle; will retry in {}s",
                        AgentConfig.MONITORING_INTERVAL_MS / 1000, e);
                try {
                    Thread.sleep(AgentConfig.MONITORING_INTERVAL_MS);
                } catch (InterruptedException interruptedException) {
                    Thread.currentThread().interrupt();
                    log.info("Agent interrupted while waiting after error.");
                    break;
                }
            }
        }
    }

    private static String formatBytes(Long bytes) {

        if (bytes == null) {
            return "N/A";
        }

        if (bytes < 1024) {
            return bytes + " B";
        }

        double kb = bytes / 1024.0;

        if (kb < 1024) {
            return String.format("%.2f KB", kb);
        }

        double mb = kb / 1024.0;

        if (mb < 1024) {
            return String.format("%.2f MB", mb);
        }

        double gb = mb / 1024.0;

        return String.format("%.2f GB", gb);
    }

    private static String formatUptime(Long seconds) {

        if (seconds == null) {
            return "N/A";
        }

        long days = seconds / 86400;
        long hours = (seconds % 86400) / 3600;
        long minutes = (seconds % 3600) / 60;

        return days + " days, " +
                hours + " hours, " +
                minutes + " minutes";
    }
}

