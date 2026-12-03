import React, { useState, useEffect, useMemo, useCallback, useRef } from "react";
import { useParams, useNavigate, useSearchParams } from "react-router-dom";
import { employeeService } from "../../services/employeeService";
import {
  EmployeeDetailHeader,
  EmployeeDetailTabs,
  DeviceDetailsTab,
  AccessoriesTab,
  InstalledSoftwareTab,
  VulnerabilitiesTab,
  LicensesTab,
} from "../../components/employees/detail";
import {
  EditEmployeeModal,
  DeleteEmployeeModal,
} from "../../components/employees";
import { Modal, Button, ErrorState } from "../../components/common";
import useAutoRefresh from "../../hooks/useAutoRefresh";
import { usePermission } from "../../hooks/usePermission";
import { useAuth } from "../../hooks/useAuth";

function formatUptime(seconds) {
  if (!seconds && seconds !== 0) return "—";
  const days = Math.floor(seconds / 86400);
  const hours = Math.floor((seconds % 86400) / 3600);
  const mins = Math.floor((seconds % 3600) / 60);
  if (days > 0) return `${days}d ${hours}h ${mins}m`;
  if (hours > 0) return `${hours}h ${mins}m`;
  return `${mins}m`;
}

export default function EmployeeDetail() {
  const { id } = useParams();
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const { canWrite } = usePermission();
  const { user: authUser, updateUserProfileImage } = useAuth();
  const canWriteEmployees = canWrite("EMPLOYEES_DEVICES");

  // Tab state synced with search param ?tab=
  const initialTab = searchParams.get("tab") || "device";
  const [activeTab, setActiveTab] = useState(initialTab);

  // Employee profile & summary state
  const [profile, setProfile] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");

  // Tab-specific data states
  const [deviceData, setDeviceData] = useState(null);
  const [accessoriesData, setAccessoriesData] = useState([]);
  const [softwareData, setSoftwareData] = useState([]);
  const [vulnerabilitiesData, setVulnerabilitiesData] = useState([]);
  const [licensesData, setLicensesData] = useState([]);
  const [tabLoading, setTabLoading] = useState(false);

  // Keep reference to profile to avoid hook recreation loops
  const profileRef = useRef(profile);
  useEffect(() => {
    profileRef.current = profile;
  }, [profile]);

  // Check if active tab already has populated data (prevents full unmount/flicker)
  const hasActiveTabData = Boolean(
    (activeTab === "device" && deviceData) ||
    (activeTab === "accessories" && accessoriesData?.length > 0) ||
    (activeTab === "software" && softwareData?.length > 0) ||
    (activeTab === "vulnerabilities" && vulnerabilitiesData?.length > 0) ||
    (activeTab === "licences" && licensesData?.length > 0)
  );

  // Device assignment / reassignment modal state
  const [isAssignModalOpen, setIsAssignModalOpen] = useState(false);
  const [isEditModalOpen, setIsEditModalOpen] = useState(false);
  const [isDeleteModalOpen, setIsDeleteModalOpen] = useState(false);
  const [assignSerialNumber, setAssignSerialNumber] = useState("");
  const [reassignReason, setReassignReason] = useState("");
  const [availableDevices, setAvailableDevices] = useState([]);
  const [assignLoading, setAssignLoading] = useState(false);
  const [assignError, setAssignError] = useState("");
  const [toastMessage, setToastMessage] = useState("");

  // 1. Fetch Employee Profile
  const fetchProfile = useCallback(async (isBackground = false) => {
    try {
      if (!isBackground) {
        setLoading(true);
        setError("");
      }
      const res = await employeeService.getEmployeeById(id);
      if (res && (res.employeeId || res.employeeCode)) {
        setProfile(res);
      } else {
        if (!isBackground) {
          setError(`Employee profile with identifier "${id}" could not be found.`);
        }
      }
    } catch (err) {
      console.error("Failed to load employee profile:", err);
      if (!isBackground) {
        setError(err?.message || "Failed to load employee details.");
      }
    } finally {
      if (!isBackground) {
        setLoading(false);
      }
    }
  }, [id]);

  useEffect(() => {
    fetchProfile();
  }, [fetchProfile]);

  // 2. Fetch Active Tab Data
  const fetchActiveTabData = useCallback(async (isBackground = false) => {
    const currentProfile = profileRef.current;
    if (!currentProfile && !id) return;

    // Only show tab-level spinner if there is no data at all yet
    if (!isBackground && !hasActiveTabData) {
      setTabLoading(true);
    }

    try {
      const empId = currentProfile?.employeeId || id;

      if (activeTab === "device") {
        const devRes = await employeeService.getEmployeeDevice(empId);
        const dev = devRes?.device;
        if (dev) {
          let historyRes = null;
          if (dev.deviceId) {
            try {
              historyRes = await employeeService.getDeviceHistory(dev.deviceId);
            } catch (hErr) {
              console.warn("Could not fetch device history:", hErr);
            }
          }

          const isOnline = dev.connectionStatus === "ONLINE";
          const hasTelemetry = Boolean(dev.cpu?.processorModel || dev.memory?.totalGB || dev.lastSeenAt);

          const mappedDevice = {
            deviceId: dev.serialNumber || `DEV-${dev.deviceId}`,
            deviceName:
              dev.deviceName ||
              `${dev.manufacturer || ""} ${dev.model || ""}`.trim() ||
              "Assigned Laptop",
            assetTag: dev.assetTag || `AST-${dev.deviceId || 1}`,
            serialNumber: dev.serialNumber,
            os: dev.operatingSystem?.name
              ? `${dev.operatingSystem.name} ${dev.operatingSystem.version || ""}`.trim()
              : (dev.operatingSystem || "—"),
            status: isOnline ? "Active" : (dev.connectionStatus || "Offline"),
            warrantyDate: dev.warrantyExpiryDate,
            purchaseDate: dev.purchaseDate,
            mdmStatus: dev.agent?.version
              ? `Enrolled (${dev.agent.version})`
              : (isOnline ? "Enrolled" : "Awaiting Agent"),
            encryptionStatus: dev.security?.bitLockerProtection === "ON"
              ? "BitLocker Encrypted"
              : (isOnline ? "Standard" : "—"),
            lastSeen: dev.lastSeenAt,
            brand: dev.manufacturer || "—",
            model: dev.model || "—",
            biosManufacturer: dev.biosManufacturer || dev.bios?.manufacturer || dev.manufacturer || "—",
            biosVersion: dev.biosVersion || dev.bios?.version || "—",
            biosReleaseDate: dev.biosReleaseDate || dev.bios?.releaseDate || null,
            bootTime: dev.bootTime || dev.systemState?.bootTime || null,
            uptimeSeconds: dev.uptimeSeconds ?? dev.systemState?.uptimeSeconds ?? dev.agent?.uptimeSeconds ?? null,
            processCount: dev.processCount ?? dev.systemState?.processCount ?? null,
            threadCount: dev.threadCount ?? dev.systemState?.threadCount ?? null,
          };

          const mappedRawDb = {
            device_id: dev.deviceId,
            device_name: mappedDevice.deviceName,
            asset_id: dev.assetTag || `AST-${dev.deviceId || 1}`,
            brand: dev.manufacturer || "—",
            model: dev.model || "—",
            serial_number: dev.serialNumber,
            connection_status: dev.connectionStatus || "OFFLINE",
            asset_status: dev.deviceStatus || "ACTIVE",
            cpu: dev.cpu?.processorModel || null,
            cpu_vendor: dev.cpu?.vendor || null,
            cpu_cores: dev.cpu?.cores ?? null,
            cpu_threads: dev.cpu?.threads ?? null,
            cpu_frequency_mhz: dev.cpu?.frequencyMHz ?? null,
            cpu_usage_percent: dev.cpu?.utilizationPercent ?? null,
            cpu_temperature: dev.cpu?.temperatureCelsius ?? null,
            ram_gb: dev.memory?.totalGB ?? null,
            ram_used_gb: dev.memory?.usedGB ?? null,
            ram_available_gb: dev.memory?.availableGB ?? null,
            ram_usage_percent: dev.memory?.utilizationPercent ?? null,
            ram_type: dev.memory?.type || null,
            ram_speed_mhz: dev.memory?.speedMHz ?? null,
            ssd_capacity_gb: dev.storage?.totalGB ?? null,
            ssd_used_gb: dev.storage?.usedGB ?? null,
            ssd_available_gb: dev.storage?.availableGB ?? null,
            ssd_model: dev.storage?.model || null,
            ssd_type: dev.storage?.type || null,
            ssd_health: dev.storage?.healthStatus || null,
            battery_percentage: dev.battery?.percentage ?? null,
            battery_charging: dev.battery?.charging ?? null,
            battery_health_percent: dev.battery?.healthPercent ?? null,
            battery_cycle_count: dev.battery?.cycleCount ?? null,
            power_source: dev.battery?.powerSource || null,
            os_name: dev.operatingSystem?.name || null,
            os_version: dev.operatingSystem?.version || null,
            os_architecture: dev.operatingSystem?.architecture || null,
            hostname: dev.hostname || null,
            ipv4_address: dev.networkAdapters?.[0]?.ipv4Address || null,
            bitlocker_enabled: dev.security?.bitLockerProtection === "ON",
            bitlocker_protection_status: dev.security?.bitLockerProtection || null,
            bitlocker_encryption_method: dev.security?.encryptionMethod || null,
            bitlocker_volume: dev.security?.volume || null,
            tpm_present: Boolean(dev.security?.tpmVersion),
            tpm_version: dev.security?.tpmVersion || null,
            secure_boot_enabled: dev.security?.secureBootEnabled ?? null,
            bios_manufacturer: dev.biosManufacturer || dev.bios?.manufacturer || dev.manufacturer || null,
            bios_version: dev.biosVersion || dev.bios?.version || null,
            bios_release_date: dev.biosReleaseDate || dev.bios?.releaseDate || null,
            boot_time: dev.bootTime || dev.systemState?.bootTime || null,
            uptime_seconds: dev.uptimeSeconds ?? dev.systemState?.uptimeSeconds ?? dev.agent?.uptimeSeconds ?? null,
            process_count: dev.processCount ?? dev.systemState?.processCount ?? null,
            thread_count: dev.threadCount ?? dev.systemState?.threadCount ?? null,
            warranty_expiry: dev.warrantyExpiryDate,
            purchase_date: dev.purchaseDate,
            last_seen_at: dev.lastSeenAt,
            agent_installed: Boolean(dev.agent?.version || isOnline),
            agent_version: dev.agent?.version || null,
            has_telemetry: hasTelemetry,
          };

          const mappedAdapters = (dev.networkAdapters || []).map((net, idx) => ({
            id: net.networkId || idx + 1,
            interface: net.name || net.interfaceName || `Adapter ${idx + 1}`,
            name: net.name || net.interfaceName || "Network Controller",
            macAddress: net.macAddress || "—",
            ipv4: net.ipv4Address || "—",
            ipv6: net.ipv6Address || "N/A",
            status:
              net.status === "CONNECTED" || net.connectionStatus === "UP"
                ? "Connected"
                : net.status || "Disconnected",
            type: net.interfaceType || "Physical",
          }));

          const historyList =
            historyRes?.content ||
            historyRes?.history ||
            (Array.isArray(historyRes) ? historyRes : []);

          const mappedHistory = {
            ownership: historyList.map((h) => {
              const isActive = h.status === "ACTIVE" || !h.returnedAt;
              const from = h.eventDate
                ? h.eventDate.split("T")[0]
                : h.assignedAt
                ? h.assignedAt.split("T")[0]
                : "—";
              const to = isActive
                ? "Present"
                : h.returnedAt
                ? h.returnedAt.split("T")[0]
                : "—";

              return {
                id: h.eventId || h.historyId || h.assignmentId,
                name: h.employeeName || "Employee",
                employeeName: h.employeeName || "Employee",
                employeeId: h.employeeCode || "—",
                employeeCode: h.employeeCode || "—",
                assignedAt: h.assignedAt || h.eventDate,
                returnedAt: h.returnedAt,
                fromDate: from,
                toDate: to,
                status: h.status || (isActive ? "ACTIVE" : "RETURNED"),
              };
            }),
            maintenance: [],
          };

          setDeviceData({
            device: mappedDevice,
            rawDbDevice: mappedRawDb,
            networkAdapters: mappedAdapters,
            deviceHistory: mappedHistory,
          });
        } else {
          setDeviceData(null);
        }
      } else if (activeTab === "accessories") {
        const accRes = await employeeService.getEmployeeAccessories(empId);
        const list = accRes?.accessories || accRes?.content || [];
        const mapped = list.map((acc) => ({
          id: acc.accessoryId,
          accessoryName: acc.accessoryName || acc.name || acc.productName || "Accessory",
          accessoryType: acc.accessoryType || acc.type || acc.category || "General",
          serialNumber: acc.serialNumber || "—",
          assetTag: acc.assetTag || `ACC-${acc.accessoryId}`,
          assignedDate: acc.assignedDate || "—",
          status: acc.status || "Assigned",
        }));
        setAccessoriesData(mapped);
      } else if (activeTab === "software") {
        const swRes = await employeeService.getEmployeeSoftware(empId, { size: 1000 });
        const list = swRes?.software || swRes?.content || [];
        const mapped = list.map((sw) => ({
          id: sw.softwareId,
          softwareName: sw.softwareName || sw.name,
          publisher: sw.publisher || "—",
          version: sw.version || "—",
          installDate: sw.installDate || "—",
          installPath: sw.installPath || sw.installLocation || "—",
          size: sw.sizeMb ? `${sw.sizeMb} MB` : "",
          status: sw.status || sw.updateStatus || "Installed",
        }));
        setSoftwareData(mapped);
      } else if (activeTab === "vulnerabilities") {
        const vulnRes = await employeeService.getEmployeeVulnerabilities(empId);
        const list = vulnRes?.vulnerabilities || vulnRes?.content || [];
        const mapped = list.map((v) => ({
          id: v.vulnerabilityId,
          cveId: v.cveId,
          severity: v.severity,
          cvssScore: v.cvssScore,
          softwareName: v.affectedSoftware || v.softwareName,
          description: v.description || v.title || "—",
          detectedDate: v.detectedDate || "—",
          remediationStatus: v.remediationStatus || v.status || "In Review",
        }));
        setVulnerabilitiesData(mapped);
      } else if (activeTab === "licences") {
        const licRes = await employeeService.getEmployeeLicenses(empId);
        const list = licRes?.licenses || licRes?.content || [];
        const mapped = list.map((lic) => ({
          id: lic.licenseId,
          softwareName: lic.softwareName || lic.licenseName || lic.name,
          vendor: lic.vendor || lic.publisher || "—",
          licenseKey: lic.licenseKey || "—",
          licenseType: lic.licenseType || "Standard",
          assignedDate: lic.assignedDate || "—",
          expiryDate: lic.expiryDate || "—",
          status: lic.status || "Active",
        }));
        setLicensesData(mapped);
      }
    } catch (err) {
      console.error(`Failed to load data for tab ${activeTab}:`, err);
    } finally {
      if (!isBackground) {
        setTabLoading(false);
      }
    }
  }, [id, activeTab, hasActiveTabData]);

  // Initial load or tab change (tab switches only load without full page refresh)
  useEffect(() => {
    fetchActiveTabData();
  }, [id, activeTab]);

  // 30-Second Background Sync for Profile & Inactive Data (paused when modals open)
  useAutoRefresh(
    useCallback(() => {
      fetchProfile(true);
      fetchActiveTabData(true);
    }, [fetchProfile, fetchActiveTabData]),
    30000,
    !isAssignModalOpen && !isEditModalOpen && !isDeleteModalOpen
  );

  // 5-Second Live Telemetry Streamer for Device Metrics (Battery, CPU, RAM, Connection Status)
  // Dynamically updates individual metric numbers and progress bars in place without page or tab reloads
  useEffect(() => {
    if (activeTab !== "device") return;

    const empId = profileRef.current?.employeeId || id;
    if (!empId) return;

    let isMounted = true;

    const streamLiveTelemetry = async () => {
      // Pause streaming if browser tab is hidden to save resources
      if (typeof document !== "undefined" && document.visibilityState !== "visible") {
        return;
      }

      try {
        const devRes = await employeeService.getEmployeeDevice(empId);
        const dev = devRes?.device;
        if (!dev || !isMounted) return;

        const isOnline = dev.connectionStatus === "ONLINE";
        const hasTelemetry = Boolean(dev.cpu?.processorModel || dev.memory?.totalGB || dev.lastSeenAt);

        setDeviceData((prev) => {
          if (!prev?.device) return prev;

          const updatedDevice = {
            ...prev.device,
            status: isOnline ? "Active" : (dev.connectionStatus || "Offline"),
            lastSeen: dev.lastSeenAt,
            mdmStatus: dev.agent?.version
              ? `Enrolled (${dev.agent.version})`
              : (isOnline ? "Enrolled" : "Awaiting Agent"),
            encryptionStatus: dev.security?.bitLockerProtection === "ON"
              ? "BitLocker Encrypted"
              : (isOnline ? "Standard" : "—"),
            biosManufacturer: dev.biosManufacturer || dev.bios?.manufacturer || prev.device?.biosManufacturer,
            biosVersion: dev.biosVersion || dev.bios?.version || prev.device?.biosVersion,
            biosReleaseDate: dev.biosReleaseDate || dev.bios?.releaseDate || prev.device?.biosReleaseDate,
            bootTime: dev.bootTime || dev.systemState?.bootTime || prev.device?.bootTime,
            uptimeSeconds: dev.uptimeSeconds ?? dev.systemState?.uptimeSeconds ?? dev.agent?.uptimeSeconds ?? prev.device?.uptimeSeconds,
            processCount: dev.processCount ?? dev.systemState?.processCount ?? prev.device?.processCount,
            threadCount: dev.threadCount ?? dev.systemState?.threadCount ?? prev.device?.threadCount,
          };

          const updatedRawDb = {
            ...(prev.rawDbDevice || {}),
            connection_status: dev.connectionStatus || "OFFLINE",
            cpu_usage_percent: dev.cpu?.utilizationPercent ?? prev.rawDbDevice?.cpu_usage_percent,
            cpu_temperature: dev.cpu?.temperatureCelsius ?? prev.rawDbDevice?.cpu_temperature,
            cpu_frequency_mhz: dev.cpu?.frequencyMHz ?? prev.rawDbDevice?.cpu_frequency_mhz,
            ram_usage_percent: dev.memory?.utilizationPercent ?? prev.rawDbDevice?.ram_usage_percent,
            ram_used_gb: dev.memory?.usedGB ?? prev.rawDbDevice?.ram_used_gb,
            ram_available_gb: dev.memory?.availableGB ?? prev.rawDbDevice?.ram_available_gb,
            battery_percentage: dev.battery?.percentage ?? prev.rawDbDevice?.battery_percentage,
            battery_charging: dev.battery?.charging ?? prev.rawDbDevice?.battery_charging,
            battery_health_percent: dev.battery?.healthPercent ?? prev.rawDbDevice?.battery_health_percent,
            battery_cycle_count: dev.battery?.cycleCount ?? prev.rawDbDevice?.battery_cycle_count,
            power_source: dev.battery?.powerSource || prev.rawDbDevice?.power_source,
            uptime_seconds: dev.uptimeSeconds ?? dev.systemState?.uptimeSeconds ?? dev.agent?.uptimeSeconds ?? prev.rawDbDevice?.uptime_seconds,
            process_count: dev.processCount ?? dev.systemState?.processCount ?? prev.rawDbDevice?.process_count,
            thread_count: dev.threadCount ?? dev.systemState?.threadCount ?? prev.rawDbDevice?.thread_count,
            boot_time: dev.bootTime || dev.systemState?.bootTime || prev.rawDbDevice?.boot_time,
            bios_manufacturer: dev.biosManufacturer || dev.bios?.manufacturer || prev.rawDbDevice?.bios_manufacturer,
            bios_version: dev.biosVersion || dev.bios?.version || prev.rawDbDevice?.bios_version,
            bios_release_date: dev.biosReleaseDate || dev.bios?.releaseDate || prev.rawDbDevice?.bios_release_date,
            last_seen_at: dev.lastSeenAt,
            has_telemetry: hasTelemetry,
          };

          const updatedAdapters = dev.networkAdapters
            ? dev.networkAdapters.map((net, idx) => ({
                id: net.networkId || idx + 1,
                interface: net.name || net.interfaceName || `Adapter ${idx + 1}`,
                name: net.name || net.interfaceName || "Network Controller",
                macAddress: net.macAddress || "—",
                ipv4: net.ipv4Address || "—",
                ipv6: net.ipv6Address || "N/A",
                status:
                  net.status === "CONNECTED" || net.connectionStatus === "UP"
                    ? "Connected"
                    : net.status || "Disconnected",
                type: net.interfaceType || "Physical",
              }))
            : prev.networkAdapters;

          return {
            ...prev,
            device: updatedDevice,
            rawDbDevice: updatedRawDb,
            networkAdapters: updatedAdapters,
          };
        });
      } catch (err) {
        console.warn("Live telemetry background stream warning:", err);
      }
    };

    const timer = setInterval(streamLiveTelemetry, 5000);
    return () => {
      isMounted = false;
      clearInterval(timer);
    };
  }, [activeTab, id]);

  // Open Assign / Reassign Device modal
  const handleOpenAssignModal = async () => {
    setAssignError("");
    setAssignSerialNumber("");
    setReassignReason("");
    setIsAssignModalOpen(true);
    try {
      const res = await employeeService.getAvailableDevices();
      const list = res?.devices || (Array.isArray(res) ? res : []);
      setAvailableDevices(list);
      if (list.length > 0) {
        setAssignSerialNumber(list[0].serialNumber || "");
      }
    } catch {
      setAvailableDevices([]);
    }
  };

  // Submit device reassignment / assignment
  const handleAssignSubmit = async (e) => {
    if (e) e.preventDefault();
    if (!assignSerialNumber.trim()) {
      setAssignError("Please enter or select a Serial Number.");
      return;
    }

    try {
      setAssignLoading(true);
      setAssignError("");
      const empId = profile?.employeeId || id;
      await employeeService.reassignEmployeeDevice(empId, {
        serialNumber: assignSerialNumber.trim(),
        reason: reassignReason.trim() || "Assigned by IT administrator",
      });
      setIsAssignModalOpen(false);
      setToastMessage(
        `Hardware device (${assignSerialNumber.trim()}) assigned successfully!`
      );
      await fetchProfile();
      await fetchActiveTabData();
    } catch (err) {
      console.error("Assignment failed:", err);
      setAssignError(
        err?.message ||
          "Failed to assign device. The device may already be assigned or inactive."
      );
    } finally {
      setAssignLoading(false);
      setTimeout(() => setToastMessage(""), 5000);
    }
  };

  // Unassign device
  const handleUnassignDevice = async () => {
    if (
      !window.confirm(
        "Are you sure you want to unassign this hardware device from this employee?"
      )
    ) {
      return;
    }

    try {
      setLoading(true);
      const empId = profile?.employeeId || id;
      await employeeService.unassignEmployeeDevice(empId);
      setToastMessage("Device unassigned successfully.");
      await fetchProfile();
      await fetchActiveTabData();
    } catch (err) {
      console.error("Unassign failed:", err);
      setError(err?.message || "Failed to unassign device.");
    } finally {
      setLoading(false);
      setTimeout(() => setToastMessage(""), 5000);
    }
  };

  // Tab change
  const handleTabChange = (newTab) => {
    setActiveTab(newTab);
    setSearchParams({ tab: newTab });
  };

  // Export Specs JSON
  const handleExportSpecs = () => {
    if (!profile) return;
    const exportPayload = {
      profile,
      deviceData,
      accessories: accessoriesData,
      software: softwareData,
      vulnerabilities: vulnerabilitiesData,
      licenses: licensesData,
    };
    const jsonString = `data:text/json;charset=utf-8,${encodeURIComponent(
      JSON.stringify(exportPayload, null, 2)
    )}`;
    const downloadAnchor = document.createElement("a");
    downloadAnchor.setAttribute("href", jsonString);
    downloadAnchor.setAttribute(
      "download",
      `${profile.employeeCode || profile.employeeId}_audit.json`
    );
    document.body.appendChild(downloadAnchor);
    downloadAnchor.click();
    downloadAnchor.remove();
  };

  // Summary counts
  const summaryCounts = useMemo(() => {
    if (!profile) return {};
    return {
      device: profile.assignedDevice ? 1 : 0,
      accessories: profile.summary?.accessoryCount ?? accessoriesData.length,
      softwares: profile.summary?.softwareCount ?? softwareData.length,
      vulnerabilities:
        profile.summary?.vulnerabilityCount ?? vulnerabilitiesData.length,
      licenses: profile.summary?.licenseCount ?? licensesData.length,
    };
  }, [
    profile,
    accessoriesData.length,
    softwareData.length,
    vulnerabilitiesData.length,
    licensesData.length,
  ]);

  // Unified header employee object
  const headerEmployee = useMemo(() => {
    if (!profile) return null;
    const activeDev = deviceData?.device || profile.assignedDevice;
    return {
      id: profile.employeeId,
      employeeId: profile.employeeCode || `EMP-${profile.employeeId}`,
      employeeName:
        profile.fullName ||
        [profile.firstName, profile.lastName].filter(Boolean).join(" "),
      email: profile.email,
      phone: profile.phone || "—",
      role: profile.designation || "Engineering",
      department: profile.department || "Enterprise Engineering",
      officeLocation: profile.location || "Corporate Headquarters",
      manager:
        profile.reportsTo?.fullName ||
        profile.reportingManagerName ||
        null,
      reportingManagerId:
        profile.reportingManagerId ?? profile.reportsTo?.employeeId ?? null,
      profileImage: profile.profileImage || null,
      serialNumber: activeDev?.serialNumber || null,
      deviceName: activeDev?.deviceName || null,
      assignedDevice: profile.assignedDevice || null,
      joinedDate: profile.dateOfJoining || "—",
      accountStatus: profile.employmentStatus || "ACTIVE",
    };
  }, [profile, deviceData]);

  // Unified header device object
  const headerDevice = useMemo(() => {
    if (deviceData?.device) return deviceData.device;
    if (profile?.assignedDevice) {
      const dev = profile.assignedDevice;
      return {
        deviceId: dev.serialNumber || `DEV-${dev.deviceId}`,
        deviceName: dev.deviceName,
        serialNumber: dev.serialNumber,
        os: dev.operatingSystem || "Windows 11",
        status:
          dev.connectionStatus === "ONLINE"
            ? "Active"
            : dev.connectionStatus || "Offline",
      };
    }
    return null;
  }, [deviceData, profile]);

  if (loading) {
    return (
      <div className="space-y-6 animate-pulse">
        <div className="h-6 w-48 rounded bg-slate-200" />
        <div className="h-44 rounded-2xl bg-white p-6 shadow-sm border border-[#E5E7EB]" />
        <div className="h-14 rounded-2xl bg-white p-2 shadow-sm border border-[#E5E7EB]" />
        <div className="h-96 rounded-2xl bg-white p-6 shadow-sm border border-[#E5E7EB]" />
      </div>
    );
  }

  if (error || !profile) {
    return (
      <div className="py-8">
        <ErrorState
          variant="card"
          title="Employee Not Found"
          message={`We couldn't find an employee profile matching ID "${id}". Please check the ID or return to the employee list.`}
          action={
            <Button variant="primary" size="sm" onClick={() => navigate("/employees")}>
              ← Back to Employees
            </Button>
          }
        />
      </div>
    );
  }

  return (
    <div className="space-y-6 text-[#24211D] w-full max-w-full min-w-0">
      {/* Toast Notification */}
      {toastMessage && (
        <div className="flex items-center justify-between rounded-xl border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm font-semibold text-emerald-800 shadow-sm animate-fadeIn">
          <div className="flex items-center gap-2">
            <span className="flex h-5 w-5 items-center justify-center rounded-full bg-emerald-200 text-emerald-800">
              ✓
            </span>
            <span>{toastMessage}</span>
          </div>
          <button
            type="button"
            onClick={() => setToastMessage("")}
            className="cursor-pointer text-emerald-700 hover:text-emerald-900"
          >
            ✕
          </button>
        </div>
      )}

      {/* 1. Header with Employee Details */}
      <EmployeeDetailHeader
        employee={headerEmployee}
        device={headerDevice}
        summaryCounts={summaryCounts}
        onExport={handleExportSpecs}
        onEdit={() => setIsEditModalOpen(true)}
        onDelete={() => setIsDeleteModalOpen(true)}
        onProfileImageChange={
          canWriteEmployees ||
          (authUser?.id != null && Number(authUser.id) === Number(headerEmployee?.id))
            ? async (profileImage) => {
                const updated = await employeeService.updateProfileImage(
                  headerEmployee.id,
                  profileImage
                );
                if (updated) {
                  setProfile(updated);
                } else {
                  await fetchProfile(true);
                }
                if (
                  authUser?.id != null &&
                  Number(authUser.id) === Number(headerEmployee?.id)
                ) {
                  updateUserProfileImage(updated?.profileImage ?? profileImage);
                }
                setToastMessage("Profile image updated successfully!");
                setTimeout(() => setToastMessage(""), 5000);
              }
            : null
        }
      />

      {/* Device Assignment Quick Actions Bar */}
      <div className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-[#E5E7EB] bg-white p-4 shadow-2xs">
        <div className="flex items-center gap-2">
          <span className="text-xs font-bold text-[#1C252E]">
            Hardware Device Link:
          </span>
          {headerDevice ? (
            <span className="inline-flex items-center gap-1.5 rounded-lg bg-emerald-50 px-2.5 py-1 text-xs font-mono font-bold text-emerald-800 border border-emerald-200">
              <span className="h-2 w-2 rounded-full bg-emerald-500 animate-pulse" />
              Serial #{headerDevice.serialNumber} • {headerDevice.deviceName} (
              {headerDevice.status || "Active"})
            </span>
          ) : (
            <span className="rounded-lg bg-amber-50 px-2.5 py-1 text-xs font-medium text-amber-800 border border-amber-200">
              No hardware device assigned
            </span>
          )}
        </div>

        {canWriteEmployees && (
          <div className="flex items-center gap-2">
            <Button
              variant="primary"
              size="sm"
              onClick={handleOpenAssignModal}
              className="flex items-center gap-1.5"
            >
              {headerDevice
                ? "Reassign / Change Device"
                : "Assign Device by Serial #"}
            </Button>

            {headerDevice && (
              <Button
                variant="outline"
                size="sm"
                onClick={handleUnassignDevice}
                className="text-red-600 border-red-200 hover:bg-red-50 hover:text-red-700"
              >
                Unassign Device
              </Button>
            )}
          </div>
        )}
      </div>

      {/* 2. Main Tab Navigation Bar */}
      <EmployeeDetailTabs
        activeTab={activeTab}
        onTabChange={handleTabChange}
        counts={summaryCounts}
      />

      {/* 3. Tab Contents with Loading State */}
      <div className="min-h-[420px] w-full max-w-full min-w-0">
        {tabLoading && !hasActiveTabData ? (
          <div className="rounded-2xl border border-[#E5E7EB] bg-white p-8 shadow-sm animate-pulse space-y-4">
            <div className="h-6 w-48 rounded bg-slate-100" />
            <div className="h-4 w-80 rounded bg-slate-100" />
            <div className="space-y-3 pt-4">
              <div className="h-12 w-full rounded-xl bg-slate-100" />
              <div className="h-12 w-full rounded-xl bg-slate-100" />
              <div className="h-12 w-full rounded-xl bg-slate-100" />
            </div>
          </div>
        ) : (
          <>
            {/* TAB 1: Device details */}
            {activeTab === "device" &&
              (deviceData?.device ? (
                <DeviceDetailsTab
                  device={deviceData.device}
                  networkAdapters={deviceData.networkAdapters}
                  deviceHistory={deviceData.deviceHistory}
                  rawDbDevice={deviceData.rawDbDevice}
                  employee={profile?.employee || headerEmployee}
                />
              ) : (
                <div className="rounded-2xl border border-dashed border-[#E5E7EB] bg-white p-12 text-center space-y-4">
                  <div className="mx-auto flex h-14 w-14 items-center justify-center rounded-full bg-[#EBF3FB] text-[#0065BD]">
                    <svg
                      className="h-7 w-7"
                      viewBox="0 0 24 24"
                      fill="none"
                      stroke="currentColor"
                      strokeWidth="2"
                    >
                      <rect x="2" y="3" width="20" height="14" rx="2" />
                      <line x1="8" y1="21" x2="16" y2="21" />
                      <line x1="12" y1="17" x2="12" y2="21" />
                    </svg>
                  </div>
                  <div>
                    <h3 className="text-base font-bold text-[#1C252E]">
                      No Device Assigned Yet
                    </h3>
                    <p className="mt-1 text-xs text-[#5C7370] max-w-md mx-auto">
                      Assign a laptop to this employee using its serial number to view device details, installed apps, and health status.
                    </p>
                  </div>
                  <Button variant="primary" onClick={handleOpenAssignModal}>
                    Assign Device
                  </Button>
                </div>
              ))}

            {/* TAB 2: accessories */}
            {activeTab === "accessories" && (
              <AccessoriesTab accessories={accessoriesData} />
            )}

            {/* TAB 3: software */}
            {activeTab === "software" && (
              <InstalledSoftwareTab installedSoftwares={softwareData} />
            )}

            {/* TAB 4: vulnerabilities */}
            {activeTab === "vulnerabilities" && (
              <VulnerabilitiesTab vulnerabilities={vulnerabilitiesData} />
            )}

            {/* TAB 5: licences */}
            {activeTab === "licences" && (
              <LicensesTab licenses={licensesData} />
            )}
          </>
        )}
      </div>

      {/* Assign / Reassign Device Modal */}
      <Modal
        isOpen={isAssignModalOpen}
        onClose={() => setIsAssignModalOpen(false)}
        title={headerDevice ? "Reassign Hardware Device" : "Assign Hardware Device"}
        subtitle="Select a monitored agent device or enter its unique Serial Number"
        size="md"
        footer={
          <>
            <Button
              variant="outline"
              onClick={() => setIsAssignModalOpen(false)}
              disabled={assignLoading}
            >
              Cancel
            </Button>
            <Button
              variant="primary"
              onClick={handleAssignSubmit}
              disabled={assignLoading}
            >
              {assignLoading ? "Assigning..." : "Confirm Assignment"}
            </Button>
          </>
        }
      >
        <form onSubmit={handleAssignSubmit} className="space-y-4">
          {assignError && (
            <div className="rounded-xl border border-red-200 bg-red-50 p-3 text-xs text-red-700 font-medium">
              {assignError}
            </div>
          )}

          <div>
            <label className="block text-xs font-semibold text-[#1C252E]">
              Select Monitored Device
            </label>
            {availableDevices.length > 0 ? (
              <select
                value={assignSerialNumber}
                onChange={(e) => setAssignSerialNumber(e.target.value)}
                className="mt-1.5 w-full rounded-xl border border-[#E5E7EB] bg-white py-2.5 px-3.5 text-sm font-medium transition-colors focus:border-[#0065BD] focus:outline-none focus:ring-2 focus:ring-[#0065BD]/20 cursor-pointer"
              >
                <option value="">-- Choose Monitored Device --</option>
                {availableDevices.map((dev) => (
                  <option
                    key={dev.serialNumber || dev.deviceId}
                    value={dev.serialNumber}
                  >
                    {dev.serialNumber} — {dev.deviceName || `${dev.manufacturer || ""} ${dev.model || ""}`} ({dev.connectionStatus || "ONLINE"})
                  </option>
                ))}
              </select>
            ) : (
              <p className="mt-1 text-xs text-gray-500">
                No detected devices found in dropdown. You can enter the serial
                number manually below.
              </p>
            )}
          </div>

          <div>
            <label className="block text-xs font-semibold text-[#1C252E]">
              Or Enter Serial Number Manually
            </label>
            <input
              type="text"
              value={assignSerialNumber}
              onChange={(e) =>
                setAssignSerialNumber(e.target.value.toUpperCase())
              }
              placeholder="e.g. PF5N8G2C"
              className="mt-1.5 w-full rounded-xl border border-[#E5E7EB] py-2.5 px-3.5 text-sm font-mono uppercase transition-colors focus:border-[#0065BD] focus:outline-none focus:ring-2 focus:ring-[#0065BD]/20"
            />
            <p className="mt-1 text-[11px] text-[#637381]">
              The unique hardware serial number connects this employee with the
              Asset Monitoring Agent telemetry.
            </p>
          </div>

          {headerDevice && (
            <div>
              <label className="block text-xs font-semibold text-[#1C252E]">
                Reason for Reassignment (Optional)
              </label>
              <input
                type="text"
                value={reassignReason}
                onChange={(e) => setReassignReason(e.target.value)}
                placeholder="e.g. Hardware upgrade or device swap"
                className="mt-1.5 w-full rounded-xl border border-[#E5E7EB] py-2.5 px-3.5 text-sm transition-colors focus:border-[#0065BD] focus:outline-none focus:ring-2 focus:ring-[#0065BD]/20"
              />
            </div>
          )}
        </form>
      </Modal>

      {/* Edit Employee Modal */}
      <EditEmployeeModal
        isOpen={isEditModalOpen}
        employee={headerEmployee}
        onClose={() => setIsEditModalOpen(false)}
        onSave={async (employeeId, payload) => {
          const updated = await employeeService.updateEmployee(employeeId, payload);
          setIsEditModalOpen(false);
          setToastMessage("Employee details updated successfully!");
          if (updated) {
            setProfile(updated);
          }
          if (authUser?.id != null && Number(authUser.id) === Number(employeeId)) {
            updateUserProfileImage(updated?.profileImage ?? (payload.profileImage || null));
          }
          await fetchProfile(true);
          await fetchActiveTabData();
          setTimeout(() => setToastMessage(""), 5000);
        }}
      />

      {/* Delete Employee Modal */}
      <DeleteEmployeeModal
        isOpen={isDeleteModalOpen}
        employee={headerEmployee}
        onClose={() => setIsDeleteModalOpen(false)}
        onConfirm={async (employeeId) => {
          await employeeService.deleteEmployee(employeeId);
          setIsDeleteModalOpen(false);
          navigate("/employees", { replace: true });
        }}
      />
    </div>
  );
}
