    package org.example.agent.collector;

import oshi.SystemInfo;
import org.example.agent.model.AssetReport;
import org.example.agent.model.BatteryInfo;
import org.example.agent.model.BiosInfo;
import org.example.agent.model.CpuInfo;
import org.example.agent.model.MemoryInfo;
import org.example.agent.model.NetworkInfo;
import org.example.agent.model.OsInfo;
import org.example.agent.model.PerformanceInfo;
import org.example.agent.model.SecurityInfo;
import org.example.agent.model.SoftwareInfo;
import org.example.agent.model.StorageInfo;
import org.example.agent.model.VulnerabilityInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.util.List;

public class DeviceCollector {

    private static final Logger log = LoggerFactory.getLogger(DeviceCollector.class);

    private final SystemInfo systemInfo;

    private final CpuCollector cpuCollector;
    private final MemoryCollector memoryCollector;
    private final StorageCollector storageCollector;
    private final BatteryCollector batteryCollector;
    private final OsCollector osCollector;
    private final BiosCollector biosCollector;
    private final SecurityCollector securityCollector;
    private final PerformanceCollector performanceCollector;
    private final VulnerabilityCollector vulnerabilityCollector;
    private final NetworkCollector networkCollector;
    private final SoftwareCollector softwareCollector;


    public DeviceCollector() {

        systemInfo = new SystemInfo();

        cpuCollector = new CpuCollector(systemInfo);
        memoryCollector = new MemoryCollector(systemInfo);
        storageCollector = new StorageCollector(systemInfo);
        batteryCollector = new BatteryCollector(systemInfo);
        osCollector = new OsCollector(systemInfo);

        // These collectors do not require SystemInfo
        biosCollector = new BiosCollector();
        securityCollector = new SecurityCollector();
        performanceCollector = new PerformanceCollector();
        vulnerabilityCollector = new VulnerabilityCollector();
        networkCollector = new NetworkCollector();
        softwareCollector = new SoftwareCollector();
    }


    public AssetReport collect() {

        log.info("Device telemetry collection started.");

        AssetReport report = new AssetReport();

        collectDeviceIdentity(report);

        log.debug("Collecting CPU information...");
        try {
            CpuInfo cpu = cpuCollector.collect();
            report.setCpu(cpu);
        } catch (Exception e) {
            log.error("Error collecting CPU information", e);
        }

        log.debug("Collecting memory information...");
        try {
            MemoryInfo memory = memoryCollector.collect();
            report.setMemory(memory);
        } catch (Exception e) {
            log.error("Error collecting memory information", e);
        }

        log.debug("Collecting storage information...");
        try {
            StorageInfo storage = storageCollector.collect();
            report.setStorage(storage);
        } catch (Exception e) {
            log.error("Error collecting storage information", e);
        }

        log.debug("Collecting battery information...");
        try {
            BatteryInfo battery = batteryCollector.collect();
            report.setBattery(battery);
        } catch (Exception e) {
            log.error("Error collecting battery information", e);
        }

        log.debug("Collecting OS information...");
        try {
            OsInfo os = osCollector.collect();
            report.setOs(os);
        } catch (Exception e) {
            log.error("Error collecting OS information", e);
        }

        log.debug("Collecting BIOS information...");
        try {
            BiosInfo bios = biosCollector.collect();
            report.setBios(bios);
        } catch (Exception e) {
            log.error("Error collecting BIOS information", e);
        }

        log.debug("Collecting security information...");
        try {
            SecurityInfo security = securityCollector.collect();
            report.setSecurity(security);
        } catch (Exception e) {
            log.error("Error collecting security information", e);
        }

        log.debug("Collecting performance information...");
        try {
            PerformanceInfo performance = performanceCollector.collect();
            report.setPerformance(performance);
        } catch (Exception e) {
            log.error("Error collecting performance information", e);
        }

        log.debug("Collecting vulnerability information...");
        try {
            List<VulnerabilityInfo> vulnerabilities = vulnerabilityCollector.collect();
            report.setVulnerabilities(vulnerabilities);
        } catch (Exception e) {
            log.error("Error collecting vulnerability information", e);
            report.setVulnerabilities(List.of());
        }

        log.debug("Collecting network information...");
        try {
            List<NetworkInfo> networks = networkCollector.collect();
            report.setNetworks(networks);
            log.debug("Networks collected: {}", networks.size());
        } catch (Exception e) {
            log.error("Error collecting network information", e);
            report.setNetworks(List.of());
        }

        log.debug("Collecting installed software...");
        try {
            List<SoftwareInfo> software = softwareCollector.collect();
            report.setInstalledSoftware(software);
            log.debug("Software collected: {}", software.size());
        } catch (Exception e) {
            log.error("Error collecting installed software", e);
            report.setInstalledSoftware(List.of());
        }


        /*
         * =========================================================
         * AGENT INFORMATION
         * =========================================================
         */

        report.setAgentVersion(
                "1.0.0"
        );

        report.setCollectedAt(
                LocalDateTime.now()
        );


        log.info("Device telemetry collection completed.");

        return report;
    }

    private void collectDeviceIdentity(AssetReport report) {
        log.debug("Collecting device identity...");


        try {

            var computerSystem =
                    systemInfo
                            .getHardware()
                            .getComputerSystem();


            String manufacturer =
                    computerSystem.getManufacturer();


            String model =
                    computerSystem.getModel();


            String serialNumber =
                    computerSystem.getSerialNumber();


            report.setBrand(
                    cleanValue(manufacturer)
            );


            report.setModel(
                    cleanValue(model)
            );

            report.setDeviceName(
                    cleanValue(determineSystemName(model, manufacturer))
            );

            report.setSerialNumber(
                    cleanValue(serialNumber)
            );


            /*
             * Asset tag is not currently stored on the laptop
             * by the agent, so we generate a temporary deterministic
             * asset tag using the serial number.
             *
             * This will be stored in devices.asset_tag.
             */

            String assetTag =
                    createAssetTag(
                            report.getSerialNumber()
                    );


            report.setAssetTag(
                    assetTag
            );


            log.info("Device identity: brand={}, model={}, serial={}, assetTag={}",
                    report.getBrand(), report.getModel(), report.getSerialNumber(), report.getAssetTag());

        } catch (Exception e) {
            log.error("Error while collecting device identity", e);
        }
    }


    private String cleanValue(String value) {

        if (value == null) {
            return null;
        }

        value = value.trim();

        if (value.isBlank()) {
            return null;
        }

        return value;
    }


    private String createAssetTag(
            String serialNumber) {

        if (serialNumber == null ||
                serialNumber.isBlank()) {

            return null;
        }

        return "AUTO-" +
                serialNumber.trim();
    }

    private String determineSystemName(String model, String manufacturer) {
        String systemName = null;
        try {
            systemName = java.net.InetAddress.getLocalHost().getHostName();
        } catch (Exception ignored) {
        }
        if (systemName == null || systemName.isBlank()) {
            systemName = System.getenv("COMPUTERNAME");
        }
        if (systemName == null || systemName.isBlank()) {
            systemName = System.getenv("HOSTNAME");
        }
        if (systemName == null || systemName.isBlank()) {
            systemName = model != null && !model.isBlank() ? model : manufacturer;
        }
        return systemName;
    }

}