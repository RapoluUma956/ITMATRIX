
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

        System.out.println();
        System.out.println("==============================================");
        System.out.println("        ASSET MONITORING AGENT");
        System.out.println("==============================================");

        // 3. Automatic Windows Startup registration
        try {
            StartupManager.registerStartup();
        } catch (Exception e) {
            System.err.println("[AgentApplication] Startup registration check failed: " + e.getMessage());
        }

        System.out.println();
        System.out.println("Continuous monitoring started.");
        System.out.println("Collection interval : " + (AgentConfig.MONITORING_INTERVAL_MS / 1000) + " seconds");
        System.out.println("Report Target URLs  : " + AgentConfig.getReportTargetUrls());
        System.out.println("WebSocket Relays    : " + AgentConfig.getWebSocketTargetUrls("/ws"));
        System.out.println("HTTP Timeout        : " + AgentConfig.REQUEST_TIMEOUT_SECONDS + " seconds");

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
            System.err.println("[AgentApplication] Could not start remote clients: " + e.getMessage());
        }

        DeviceCollector collector = new DeviceCollector();
        AgentSender sender = new AgentSender();


        while (true) {

            try {

                System.out.println();
                System.out.println("==============================================");
                System.out.println("        STARTING NEW MONITORING CYCLE");
                System.out.println("==============================================");

                System.out.println();
                System.out.println("Starting device data collection...");

                AssetReport report = collector.collect();

                /*
                 * Always send the complete installed-software inventory.
                 * The backend compares this list with the database and marks
                 * previously installed applications missing from a valid scan
                 * as UNINSTALLED. Do not replace unchanged inventory with an
                 * empty list, because the backend would have nothing to compare.
                 */
                List<SoftwareInfo> currentSoftware =
                        report.getInstalledSoftware();

                if (currentSoftware == null) {
                    System.out.println();
                    System.out.println(
                            "WARNING: Software inventory is null. " +
                                    "Backend must not infer uninstallations."
                    );
                } else {
                    System.out.println();
                    System.out.println(
                            "Installed software inventory collected: " +
                                    currentSoftware.size()
                    );
                }

                System.out.println();
                System.out.println("==============================================");
                System.out.println("             DEVICE INFORMATION");
                System.out.println("==============================================");

                // CPU
                if (report.getCpu() != null) {

                    System.out.println();
                    System.out.println("========== CPU ==========");

                    System.out.println(
                            "CPU Name       : " +
                                    report.getCpu().getName()
                    );

                    System.out.println(
                            "CPU Vendor     : " +
                                    report.getCpu().getVendor()
                    );

                    System.out.println(
                            "CPU Cores      : " +
                                    report.getCpu().getCores()
                    );

                    System.out.println(
                            "CPU Threads    : " +
                                    report.getCpu().getThreads()
                    );

                    System.out.println(
                            "CPU Frequency  : " +
                                    report.getCpu().getFrequencyMhz() +
                                    " MHz"
                    );

                    System.out.println(
                            "CPU Usage      : " +
                                    report.getCpu().getUsagePercent() +
                                    " %"
                    );
                }

                // MEMORY
                if (report.getMemory() != null) {

                    MemoryInfo memory = report.getMemory();

                    System.out.println();
                    System.out.println("========== MEMORY ==========");

                    System.out.println(
                            "Total Memory   : " +
                                    formatBytes(memory.getTotal())
                    );

                    System.out.println(
                            "Used Memory    : " +
                                    formatBytes(memory.getUsed())
                    );

                    System.out.println(
                            "Available      : " +
                                    formatBytes(memory.getAvailable())
                    );

                    System.out.println(
                            "Usage          : " +
                                    memory.getUsagePercent() +
                                    " %"
                    );

                    System.out.println(
                            "Swap Total     : " +
                                    formatBytes(memory.getSwapTotal())
                    );

                    System.out.println(
                            "Swap Used      : " +
                                    formatBytes(memory.getSwapUsed())
                    );
                }

                // STORAGE
                if (report.getStorage() != null) {

                    StorageInfo storage = report.getStorage();

                    System.out.println();
                    System.out.println("========== STORAGE ==========");

                    System.out.println(
                            "Total Storage  : " +
                                    formatBytes(storage.getTotal())
                    );

                    System.out.println(
                            "Used Storage   : " +
                                    formatBytes(storage.getUsed())
                    );

                    System.out.println(
                            "Available      : " +
                                    formatBytes(storage.getAvailable())
                    );

                    System.out.println(
                            "Usage          : " +
                                    storage.getUsagePercent() +
                                    " %"
                    );

                    System.out.println(
                            "Storage Type   : " +
                                    storage.getStorageType()
                    );

                    System.out.println(
                            "Storage Model  : " +
                                    storage.getModel()
                    );

                    System.out.println(
                            "Storage Health : " +
                                    storage.getHealth()
                    );
                }

                // BATTERY
                if (report.getBattery() != null) {

                    BatteryInfo battery = report.getBattery();

                    System.out.println();
                    System.out.println("========== BATTERY ==========");

                    System.out.println(
                            "Percentage     : " +
                                    battery.getPercentage() +
                                    " %"
                    );

                    System.out.println(
                            "Charging       : " +
                                    battery.getCharging()
                    );

                    System.out.println(
                            "Health         : " +
                                    battery.getHealthPercent() +
                                    " %"
                    );

                    System.out.println(
                            "Cycle Count    : " +
                                    battery.getCycleCount()
                    );

                    System.out.println(
                            "Power Source   : " +
                                    battery.getPowerSource()
                    );
                }

                // OS
                if (report.getOs() != null) {

                    OsInfo os = report.getOs();

                    System.out.println();
                    System.out.println(
                            "========== OPERATING SYSTEM =========="
                    );

                    System.out.println(
                            "OS Name        : " +
                                    os.getName()
                    );

                    System.out.println(
                            "OS Version     : " +
                                    os.getVersion()
                    );

                    System.out.println(
                            "OS Build       : " +
                                    os.getBuild()
                    );

                    System.out.println(
                            "Architecture   : " +
                                    os.getArchitecture()
                    );

                    System.out.println(
                            "Hostname       : " +
                                    os.getHostname()
                    );

                    System.out.println(
                            "Boot Time      : " +
                                    os.getBootTime()
                    );

                    System.out.println(
                            "Uptime         : " +
                                    formatUptime(os.getUptimeSeconds())
                    );
                }

                // BIOS
                if (report.getBios() != null) {

                    System.out.println();
                    System.out.println("========== BIOS ==========");

                    System.out.println(
                            "Manufacturer   : " +
                                    report.getBios().getManufacturer()
                    );

                    System.out.println(
                            "BIOS Version   : " +
                                    report.getBios().getVersion()
                    );

                    System.out.println(
                            "Release Date   : " +
                                    report.getBios().getReleaseDate()
                    );
                }

                // SECURITY
                if (report.getSecurity() != null) {

                    SecurityInfo security =
                            report.getSecurity();

                    System.out.println();
                    System.out.println("========== SECURITY ==========");

                    System.out.println(
                            "BitLocker      : " +
                                    security.getBitlockerEnabled()
                    );

                    System.out.println(
                            "Protection     : " +
                                    security.getBitlockerProtectionStatus()
                    );

                    System.out.println(
                            "Volume Status  : " +
                                    security.getBitlockerVolumeStatus()
                    );

                    System.out.println(
                            "Encryption     : " +
                                    security.getBitlockerEncryptionPct() +
                                    " %"
                    );

                    System.out.println(
                            "Encryption Type: " +
                                    security.getBitlockerEncryptionMethod()
                    );

                    System.out.println(
                            "Key Protector  : " +
                                    security.getBitlockerKeyProtector()
                    );

                    System.out.println(
                            "Volume         : " +
                                    security.getBitlockerVolume()
                    );

                    System.out.println(
                            "Secure Boot    : " +
                                    security.getSecureBootEnabled()
                    );

                    System.out.println(
                            "TPM Present    : " +
                                    security.getTpmPresent()
                    );

                    System.out.println(
                            "TPM Enabled    : " +
                                    security.getTpmEnabled()
                    );

                    System.out.println(
                            "TPM Version    : " +
                                    security.getTpmVersion()
                    );
                }

                // NETWORK
                System.out.println();
                System.out.println("==============================================");
                System.out.println("                 NETWORK");
                System.out.println("==============================================");

                if (report.getNetworks() != null &&
                        !report.getNetworks().isEmpty()) {

                    System.out.println(
                            "Number of Networks: " +
                                    report.getNetworks().size()
                    );

                    for (NetworkInfo network :
                            report.getNetworks()) {

                        System.out.println();
                        System.out.println(
                                "----------------------------------------------"
                        );

                        System.out.println(
                                "Interface Name : " +
                                        network.getInterfaceName()
                        );

                        System.out.println(
                                "Interface Type : " +
                                        network.getInterfaceType()
                        );

                        System.out.println(
                                "Network Name   : " +
                                        network.getNetworkName()
                        );

                        System.out.println(
                                "MAC Address    : " +
                                        network.getMacAddress()
                        );

                        System.out.println(
                                "IPv4 Address   : " +
                                        network.getIpv4Address()
                        );

                        System.out.println(
                                "IPv6 Address   : " +
                                        network.getIpv6Address()
                        );

                        System.out.println(
                                "Subnet Mask    : " +
                                        network.getSubnetMask()
                        );

                        System.out.println(
                                "Gateway        : " +
                                        network.getGateway()
                        );

                        System.out.println(
                                "DNS Servers    : " +
                                        network.getDnsServers()
                        );

                        System.out.println(
                                "Status         : " +
                                        network.getConnectionStatus()
                        );

                        System.out.println(
                                "Primary        : " +
                                        network.isPrimary()
                        );

                        System.out.println(
                                "Speed          : " +
                                        network.getSpeedMbps()
                        );

                        System.out.println(
                                "Last Seen      : " +
                                        network.getLastSeenAt()
                        );

                        System.out.println(
                                "----------------------------------------------"
                        );
                    }

                } else {

                    System.out.println(
                            "No network information available."
                    );
                }

                // INSTALLED SOFTWARE
                System.out.println();
                System.out.println("==============================================");
                System.out.println("            INSTALLED SOFTWARE");
                System.out.println("==============================================");

                if (report.getInstalledSoftware() != null &&
                        !report.getInstalledSoftware().isEmpty()) {

                    System.out.println(
                            "Number of Software: " +
                                    report.getInstalledSoftware().size()
                    );

                    for (SoftwareInfo software :
                            report.getInstalledSoftware()) {

                        System.out.println();
                        System.out.println(
                                "----------------------------------------------"
                        );

                        System.out.println(
                                "Software Name : " +
                                        software.getSoftwareName()
                        );

                        System.out.println(
                                "Version       : " +
                                        software.getVersion()
                        );

                        System.out.println(
                                "Publisher     : " +
                                        software.getPublisher()
                        );

                        System.out.println(
                                "Install Path  : " +
                                        software.getInstallLocation()
                        );

                        System.out.println(
                                "Installed At  : " +
                                        software.getInstalledAt()
                        );

                        System.out.println(
                                "Last Seen     : " +
                                        software.getLastSeenAt()
                        );

                        System.out.println(
                                "Status        : " +
                                        software.getStatus()
                        );
                    }

                } else {

                    System.out.println(
                            "No software inventory returned in this cycle."
                    );
                }

                // AGENT INFORMATION
                System.out.println();
                System.out.println("==============================================");
                System.out.println("              AGENT INFORMATION");
                System.out.println("==============================================");

                System.out.println(
                        "Agent Version  : " +
                                report.getAgentVersion()
                );

                System.out.println(
                        "Collected At   : " +
                                report.getCollectedAt()
                );

                // SEND DATA
                System.out.println();
                System.out.println("==============================================");
                System.out.println("          SENDING DATA TO SERVER");
                System.out.println("==============================================");

                sender.sendReport(report);

                System.out.println();
                System.out.println("==============================================");
                System.out.println("        MONITORING CYCLE COMPLETED");
                System.out.println("==============================================");

                System.out.println();
                System.out.println(
                        "Next collection will start in " + (AgentConfig.MONITORING_INTERVAL_MS / 1000) + " seconds..."
                );

                Thread.sleep(AgentConfig.MONITORING_INTERVAL_MS);

            } catch (InterruptedException e) {

                Thread.currentThread().interrupt();

                System.out.println();
                System.out.println("==============================================");
                System.out.println("       AGENT MONITORING STOPPED");
                System.out.println("==============================================");

                System.out.println(
                        "Agent interrupted. Exiting..."
                );

                break;

            } catch (Exception e) {

                System.out.println();
                System.out.println("==============================================");
                System.out.println("             AGENT ERROR");
                System.out.println("==============================================");

                e.printStackTrace();

                System.out.println();
                System.out.println(
                        "Agent will continue monitoring."
                );

                System.out.println(
                        "Waiting " + (AgentConfig.MONITORING_INTERVAL_MS / 1000) + " seconds before next attempt..."
                );

                try {

                    Thread.sleep(AgentConfig.MONITORING_INTERVAL_MS);

                } catch (InterruptedException interruptedException) {

                    Thread.currentThread().interrupt();

                    System.out.println(
                            "Agent interrupted while waiting."
                    );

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

