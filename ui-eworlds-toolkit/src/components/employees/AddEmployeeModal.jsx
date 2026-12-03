import { useState, useEffect, useRef } from "react";
import { Modal, Button } from "../common";
import { employeeService } from "../../services/employeeService";
import { roleService } from "../../services/roleService";

const MAX_IMAGE_BYTES = 2 * 1024 * 1024; // 2 MB
const ACCEPTED_IMAGE_TYPES = ["image/png", "image/jpeg", "image/webp", "image/gif"];

function buildInitials(firstName = "", lastName = "") {
  const parts = [firstName, lastName]
    .map((s) => (s || "").trim())
    .filter(Boolean);
  if (parts.length === 0) return "";
  return parts
    .map((p) => p[0])
    .join("")
    .slice(0, 2)
    .toUpperCase();
}

async function fetchReportingManagers() {
  const res = await employeeService.getEmployees({
    page: 0,
    size: 200,
    sortBy: "fullName",
    sortDir: "asc",
  });
  const list = Array.isArray(res?.content) ? res.content : [];
  const isManagerRole = (emp) => {
    const roleText = `${emp.role || ""} ${emp.designation || ""}`.toUpperCase();
    return (
      roleText.includes("ADMIN") ||
      roleText.includes("MANAGER") ||
      roleText.includes("DIRECTOR") ||
      roleText.includes("LEAD")
    );
  };

  return list
    .filter((emp) => (emp.status || "ACTIVE").toUpperCase() !== "INACTIVE")
    .sort((a, b) => {
      const aMgr = isManagerRole(a) ? 0 : 1;
      const bMgr = isManagerRole(b) ? 0 : 1;
      if (aMgr !== bMgr) return aMgr - bMgr;
      const aName = a.fullName || `${a.firstName || ""} ${a.lastName || ""}`.trim();
      const bName = b.fullName || `${b.firstName || ""} ${b.lastName || ""}`.trim();
      return aName.localeCompare(bName);
    });
}

export default function AddEmployeeModal({
  isOpen,
  onClose,
  onSave,
  roles = [],
  nextId = 1,
}) {
  const [formData, setFormData] = useState({
    firstName: "",
    lastName: "",
    employeeCode: `EMP-${1000 + nextId}`,
    email: "",
    phone: "",
    designation: roles[0] || "Software Engineer",
    roleId: "",
    reportingManagerId: "",
    profileImage: "",
    dateOfJoining: new Date().toISOString().split("T")[0],
    deviceMode: "select", // "select" | "manual" | "none"
    selectedSerialNumber: "",
    manualSerialNumber: "",
  });

  const [availableRoles, setAvailableRoles] = useState([]);
  const [availableManagers, setAvailableManagers] = useState([]);
  const [loadingManagers, setLoadingManagers] = useState(false);
  const [availableDevices, setAvailableDevices] = useState([]);
  const [loadingDevices, setLoadingDevices] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [serverError, setServerError] = useState("");
  const [errors, setErrors] = useState({});
  const [imageError, setImageError] = useState("");
  const [previewFailed, setPreviewFailed] = useState(false);
  const fileInputRef = useRef(null);

  // Manual serial lookup state
  const [lookupState, setLookupState] = useState({
    loading: false,
    checked: false,
    assignable: false,
    device: null,
    message: "",
  });

  const prevIsOpenRef = useRef(false);

  useEffect(() => {
    // ONLY reset and initialize form data when transitioning from closed to open
    if (isOpen && !prevIsOpenRef.current) {
      setFormData({
        firstName: "",
        lastName: "",
        employeeCode: `EMP-${1000 + nextId}`,
        email: "",
        phone: "",
        designation: roles[0] || "Software Engineer",
        roleId: "",
        reportingManagerId: "",
        profileImage: "",
        dateOfJoining: new Date().toISOString().split("T")[0],
        deviceMode: "select",
        selectedSerialNumber: "",
        manualSerialNumber: "",
      });
      setErrors({});
      setServerError("");
      setImageError("");
      setPreviewFailed(false);
      setLookupState({
        loading: false,
        checked: false,
        assignable: false,
        device: null,
        message: "",
      });

      // Fetch dynamic roles from backend
      roleService
        .getRoles()
        .then((rolesList) => {
          const validRoles = Array.isArray(rolesList) ? rolesList : [];
          setAvailableRoles(validRoles);
          const defaultRole = validRoles.find((r) => r.roleName === "EMPLOYEE") || validRoles[0];
          if (defaultRole) {
            setFormData((prev) => ({
              ...prev,
              roleId: prev.roleId || String(defaultRole.id),
            }));
          }
        })
        .catch(() => {
          setAvailableRoles([]);
        });

      // Fetch reporting manager options from backend
      setLoadingManagers(true);
      fetchReportingManagers()
        .then((list) => setAvailableManagers(list))
        .catch(() => setAvailableManagers([]))
        .finally(() => setLoadingManagers(false));

      // Fetch available devices from backend
      setLoadingDevices(true);
      employeeService
        .getAvailableDevices()
        .then((res) => {
          const list = res?.devices || (Array.isArray(res) ? res : []);
          setAvailableDevices(list);
          if (list.length > 0) {
            setFormData((prev) => ({
              ...prev,
              selectedSerialNumber: prev.selectedSerialNumber || list[0].serialNumber || "",
            }));
          }
        })
        .catch(() => {
          setAvailableDevices([]);
        })
        .finally(() => {
          setLoadingDevices(false);
        });
    }
    prevIsOpenRef.current = isOpen;
  }, [isOpen, nextId, roles]);

  // Debounced lookup for manual serial number
  useEffect(() => {
    const sn = formData.manualSerialNumber.trim();
    if (formData.deviceMode !== "manual" || !sn) {
      setLookupState({
        loading: false,
        checked: false,
        assignable: false,
        device: null,
        message: "",
      });
      return;
    }

    const timer = setTimeout(async () => {
      setLookupState((p) => ({ ...p, loading: true }));
      try {
        const resp = await employeeService.getDeviceBySerial(sn);
        if (resp && resp.serialNumber) {
          setLookupState({
            loading: false,
            checked: true,
            assignable: resp.assignable ?? true,
            device: resp,
            message:
              resp.message ||
              (resp.assignable
                ? "Device is available for assignment."
                : "Device is already assigned."),
          });
        } else {
          setLookupState({
            loading: false,
            checked: true,
            assignable: true,
            device: null,
            message:
              "Serial number not yet detected by agent. Telemetry will sync automatically once device reports.",
          });
        }
      } catch (err) {
        setLookupState({
          loading: false,
          checked: true,
          assignable: true,
          device: null,
          message:
            "Device not found in registry. You can still assign it; telemetry will link when the agent starts.",
        });
      }
    }, 400);

    return () => clearTimeout(timer);
  }, [formData.manualSerialNumber, formData.deviceMode]);

  const handleChange = (e) => {
    const { name, value } = e.target;
    setFormData((prev) => {
      const updated = { ...prev, [name]: value };
      // Auto-suggest email when first & last name change
      if (
        (name === "firstName" || name === "lastName") &&
        (!prev.email || prev.email.includes("@company.com"))
      ) {
        const f = name === "firstName" ? value : prev.firstName;
        const l = name === "lastName" ? value : prev.lastName;
        const cleanF = (f || "").trim().toLowerCase();
        const cleanL = (l || "").trim().toLowerCase();
        if (cleanF || cleanL) {
          updated.email = `${[cleanF, cleanL].filter(Boolean).join(".")}@company.com`;
        }
      }
      return updated;
    });

    if (errors[name]) {
      setErrors((prev) => ({ ...prev, [name]: null }));
    }
    if (serverError) {
      setServerError("");
    }
  };

  const selectedDeviceObj = availableDevices.find(
    (d) => d.serialNumber === formData.selectedSerialNumber
  );

  const initials = buildInitials(formData.firstName, formData.lastName);
  const hasPhoto = Boolean(formData.profileImage) && !previewFailed;

  const handleProfileImageSelect = (e) => {
    const file = e.target.files?.[0];
    e.target.value = "";
    if (!file) return;

    if (!ACCEPTED_IMAGE_TYPES.includes(file.type)) {
      setImageError("Please select a PNG, JPG, WEBP, or GIF image.");
      return;
    }
    if (file.size > MAX_IMAGE_BYTES) {
      setImageError("Image size must be 2 MB or smaller.");
      return;
    }

    setImageError("");
    setPreviewFailed(false);
    const reader = new FileReader();
    reader.onload = () => {
      if (typeof reader.result === "string") {
        setFormData((prev) => ({ ...prev, profileImage: reader.result }));
      }
    };
    reader.onerror = () => {
      setImageError("Could not read the selected image file.");
    };
    reader.readAsDataURL(file);
  };

  const handleRemoveProfileImage = () => {
    setImageError("");
    setPreviewFailed(false);
    setFormData((prev) => ({ ...prev, profileImage: "" }));
  };

  const handleSubmit = async (e) => {
    if (e) e.preventDefault();
    const newErrors = {};

    if (!formData.firstName.trim()) {
      newErrors.firstName = "First name is required";
    }
    if (!formData.employeeCode.trim()) {
      newErrors.employeeCode = "Employee ID / Code is required";
    }
    if (!formData.email.trim()) {
      newErrors.email = "Email address is required";
    } else if (!/\S+@\S+\.\S+/.test(formData.email)) {
      newErrors.email = "Please enter a valid email address";
    }
    if (!formData.reportingManagerId || Number(formData.reportingManagerId) <= 0) {
      newErrors.reportingManagerId = "Reporting manager is required";
    }

    if (
      formData.deviceMode === "manual" &&
      !formData.manualSerialNumber.trim()
    ) {
      newErrors.manualSerialNumber = "Please enter the hardware serial number";
    }

    if (Object.keys(newErrors).length > 0) {
      setErrors(newErrors);
      return;
    }

    let deviceAssignment = { mode: "NONE" };
    if (formData.deviceMode === "select" && formData.selectedSerialNumber) {
      deviceAssignment = {
        mode: "DEVICE_ID",
        deviceId: selectedDeviceObj?.deviceId || null,
        serialNumber: selectedDeviceObj?.serialNumber || formData.selectedSerialNumber,
      };
    } else if (
      formData.deviceMode === "manual" &&
      formData.manualSerialNumber.trim()
    ) {
      deviceAssignment = {
        mode: "SERIAL_NUMBER",
        serialNumber: formData.manualSerialNumber.trim(),
      };
    }

    const payload = {
      employeeCode: formData.employeeCode.trim(),
      firstName: formData.firstName.trim(),
      lastName: (formData.lastName || "").trim(),
      email: formData.email.trim(),
      phone: (formData.phone || "").trim(),
      designation: (formData.designation || "").trim(),
      roleId: formData.roleId ? Number(formData.roleId) : null,
      reportingManagerId: formData.reportingManagerId
        ? Number(formData.reportingManagerId)
        : null,
      profileImage: formData.profileImage || null,
      dateOfJoining: formData.dateOfJoining || null,
      deviceAssignment,
    };

    try {
      setSubmitting(true);
      setServerError("");
      await onSave(payload);
    } catch (err) {
      console.error("Employee registration failed:", err);
      setServerError(
        err.message ||
          "Failed to register employee. Check if employee code or email already exists."
      );
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Modal
      isOpen={isOpen}
      onClose={onClose}
      title="Add New Employee"
      subtitle="Register staff member and link their assigned hardware device by unique Serial Number"
      size="lg"
      footer={
        <>
          <Button variant="outline" onClick={onClose} disabled={submitting}>
            Cancel
          </Button>
          <Button variant="primary" onClick={handleSubmit} disabled={submitting}>
            {submitting ? "Saving..." : "Save Employee"}
          </Button>
        </>
      }
    >
      <form onSubmit={handleSubmit} className="space-y-4">
        {serverError && (
          <div className="rounded-xl border border-red-200 bg-red-50 p-3.5 text-xs text-red-700 font-medium">
            {serverError}
          </div>
        )}

        {/* Profile Picture Upload */}
        <div className="rounded-xl border border-[#E5E7EB] bg-[#FAFAFA] p-3.5">
          <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
            <div className="flex items-center gap-3.5 min-w-0">
              <div className="relative h-14 w-14 shrink-0 overflow-hidden rounded-2xl border border-[#E5E7EB] bg-gradient-to-br from-[#1C252E] to-[#0065BD] text-white flex items-center justify-center font-bold text-base shadow-2xs">
                {hasPhoto ? (
                  <img
                    src={formData.profileImage}
                    alt="Employee profile preview"
                    className="h-full w-full object-cover"
                    onError={() => setPreviewFailed(true)}
                  />
                ) : initials ? (
                  <span>{initials}</span>
                ) : (
                  <svg
                    className="h-6 w-6 opacity-90"
                    viewBox="0 0 24 24"
                    fill="none"
                    stroke="currentColor"
                    strokeWidth="1.8"
                  >
                    <path d="M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2" />
                    <circle cx="12" cy="7" r="4" />
                  </svg>
                )}
              </div>

              <div className="min-w-0">
                <label className="block text-xs font-semibold text-[#1C252E]">
                  Profile Picture
                </label>
                <p className="text-[11px] text-[#637381] mt-0.5">
                  {hasPhoto
                    ? "Photo selected. Click Update Photo to replace it."
                    : "Upload a JPG, PNG, or WEBP photo (max 2 MB)."}
                </p>
                {imageError && (
                  <p className="mt-1 text-xs text-red-500 font-medium">{imageError}</p>
                )}
              </div>
            </div>

            <div className="flex items-center gap-2 shrink-0">
              <input
                ref={fileInputRef}
                type="file"
                accept="image/png,image/jpeg,image/webp,image/gif"
                onChange={handleProfileImageSelect}
                disabled={submitting}
                className="hidden"
              />
              <button
                type="button"
                disabled={submitting}
                onClick={() => fileInputRef.current?.click()}
                className="inline-flex items-center gap-1.5 rounded-lg border border-[#0065BD] bg-white px-3 py-1.5 text-xs font-semibold text-[#0065BD] transition-colors hover:bg-[#EBF3FB] disabled:opacity-50 cursor-pointer"
              >
                <svg
                  className="h-3.5 w-3.5"
                  viewBox="0 0 24 24"
                  fill="none"
                  stroke="currentColor"
                  strokeWidth="2"
                >
                  <path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4" />
                  <polyline points="17 8 12 3 7 8" />
                  <line x1="12" y1="3" x2="12" y2="15" />
                </svg>
                {hasPhoto ? "Update Photo" : "Upload Photo"}
              </button>

              {formData.profileImage && (
                <button
                  type="button"
                  disabled={submitting}
                  onClick={handleRemoveProfileImage}
                  className="inline-flex items-center rounded-lg border border-[#E5E7EB] bg-white px-2.5 py-1.5 text-xs font-semibold text-[#637381] transition-colors hover:border-red-300 hover:bg-red-50 hover:text-red-600 disabled:opacity-50 cursor-pointer"
                >
                  Remove
                </button>
              )}
            </div>
          </div>
        </div>

        {/* Row 1: Name fields */}
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <div>
            <label className="block text-xs font-semibold text-[#1C252E]">
              First Name <span className="text-red-500">*</span>
            </label>
            <input
              type="text"
              name="firstName"
              value={formData.firstName}
              onChange={handleChange}
              placeholder="e.g. Alex"
              className={`mt-1.5 w-full rounded-xl border py-2.5 px-3.5 text-sm transition-colors focus:outline-none focus:ring-2 ${
                errors.firstName
                  ? "border-red-500 focus:ring-red-200"
                  : "border-[#E5E7EB] focus:border-[#0065BD] focus:ring-[#0065BD]/20"
              }`}
            />
            {errors.firstName && (
              <p className="mt-1 text-xs text-red-500">{errors.firstName}</p>
            )}
          </div>

          <div>
            <label className="block text-xs font-semibold text-[#1C252E]">
              Last Name
            </label>
            <input
              type="text"
              name="lastName"
              value={formData.lastName}
              onChange={handleChange}
              placeholder="e.g. Morgan"
              className="mt-1.5 w-full rounded-xl border border-[#E5E7EB] py-2.5 px-3.5 text-sm transition-colors focus:border-[#0065BD] focus:outline-none focus:ring-2 focus:ring-[#0065BD]/20"
            />
          </div>
        </div>

        {/* Row 2: Employee Code & Email */}
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <div>
            <label className="block text-xs font-semibold text-[#1C252E]">
              Employee ID <span className="text-red-500">*</span>
            </label>
            <input
              type="text"
              name="employeeCode"
              value={formData.employeeCode}
              onChange={handleChange}
              placeholder="e.g. EMP-1001"
              className={`mt-1.5 w-full rounded-xl border py-2.5 px-3.5 text-sm font-mono transition-colors focus:outline-none focus:ring-2 ${
                errors.employeeCode
                  ? "border-red-500 focus:ring-red-200"
                  : "border-[#E5E7EB] focus:border-[#0065BD] focus:ring-[#0065BD]/20"
              }`}
            />
            {errors.employeeCode && (
              <p className="mt-1 text-xs text-red-500">{errors.employeeCode}</p>
            )}
          </div>

          <div>
            <label className="block text-xs font-semibold text-[#1C252E]">
              Work Email <span className="text-red-500">*</span>
            </label>
            <input
              type="email"
              name="email"
              value={formData.email}
              onChange={handleChange}
              placeholder="alex.morgan@company.com"
              className={`mt-1.5 w-full rounded-xl border py-2.5 px-3.5 text-sm transition-colors focus:outline-none focus:ring-2 ${
                errors.email
                  ? "border-red-500 focus:ring-red-200"
                  : "border-[#E5E7EB] focus:border-[#0065BD] focus:ring-[#0065BD]/20"
              }`}
            />
            {errors.email && (
              <p className="mt-1 text-xs text-red-500">{errors.email}</p>
            )}
          </div>
        </div>

        {/* Row 3: Designation & Assigned Role */}
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <div>
            <label className="block text-xs font-semibold text-[#1C252E]">
              Designation / Job Title
            </label>
            <input
              type="text"
              name="designation"
              value={formData.designation}
              onChange={handleChange}
              placeholder="e.g. Senior Software Engineer"
              className="mt-1.5 w-full rounded-xl border border-[#E5E7EB] py-2.5 px-3.5 text-sm transition-colors focus:border-[#0065BD] focus:outline-none focus:ring-2 focus:ring-[#0065BD]/20"
            />
          </div>

          <div>
            <label className="block text-xs font-semibold text-[#1C252E]">
              Assigned Role <span className="text-red-500">*</span>
            </label>
            <select
              name="roleId"
              value={formData.roleId || ""}
              onChange={handleChange}
              className="mt-1.5 w-full rounded-xl border border-[#E5E7EB] bg-white py-2.5 px-3.5 text-sm transition-colors focus:border-[#0065BD] focus:outline-none focus:ring-2 focus:ring-[#0065BD]/20 font-medium"
            >
              {availableRoles.map((r) => (
                <option key={r.id} value={r.id}>
                  {r.roleName} {r.isSystemRole ? "(System)" : ""}
                </option>
              ))}
            </select>
          </div>
        </div>

        {/* Row 4: Phone & Date of Joining */}
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <div>
            <label className="block text-xs font-semibold text-[#1C252E]">
              Phone Number
            </label>
            <input
              type="text"
              name="phone"
              value={formData.phone}
              onChange={handleChange}
              placeholder="+1 (555) 000-0000"
              className="mt-1.5 w-full rounded-xl border border-[#E5E7EB] py-2.5 px-3.5 text-sm transition-colors focus:border-[#0065BD] focus:outline-none focus:ring-2 focus:ring-[#0065BD]/20"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold text-[#1C252E]">
              Date of Joining
            </label>
            <input
              type="date"
              name="dateOfJoining"
              value={formData.dateOfJoining}
              onChange={handleChange}
              className="mt-1.5 w-full rounded-xl border border-[#E5E7EB] py-2.5 px-3.5 text-sm transition-colors focus:border-[#0065BD] focus:outline-none focus:ring-2 focus:ring-[#0065BD]/20"
            />
          </div>
        </div>

        {/* Row 5: Reporting Manager */}
        <div>
          <label className="block text-xs font-semibold text-[#1C252E]">
            Reporting Manager <span className="text-red-500">*</span>
          </label>
          <select
            name="reportingManagerId"
            value={formData.reportingManagerId || ""}
            onChange={handleChange}
            disabled={submitting || loadingManagers}
            required
            className={`mt-1.5 w-full rounded-xl border bg-white py-2.5 px-3.5 text-sm font-medium transition-colors focus:outline-none focus:ring-2 disabled:bg-gray-50 disabled:text-gray-500 ${
              errors.reportingManagerId
                ? "border-red-500 focus:ring-red-200"
                : "border-[#E5E7EB] focus:border-[#0065BD] focus:ring-[#0065BD]/20"
            }`}
          >
            <option value="">
              {loadingManagers ? "Loading managers..." : "-- Select Reporting Manager --"}
            </option>
            {availableManagers.map((mgr) => {
              const name =
                mgr.fullName ||
                [mgr.firstName, mgr.lastName].filter(Boolean).join(" ") ||
                `Employee #${mgr.employeeId}`;
              const roleLabel = mgr.designation || mgr.role;
              return (
                <option key={mgr.employeeId} value={String(mgr.employeeId)}>
                  {name}
                  {mgr.employeeCode ? ` (${mgr.employeeCode})` : ""}
                  {roleLabel ? ` — ${roleLabel}` : ""}
                </option>
              );
            })}
          </select>
          {errors.reportingManagerId && (
            <p className="mt-1 text-xs text-red-500">{errors.reportingManagerId}</p>
          )}
        </div>

        {/* Hardware Device Assignment Section */}
        <div className="border-t border-[#EBF0EE] pt-4 mt-2">
          <div className="flex items-center justify-between mb-2">
            <div>
              <h3 className="text-xs font-bold uppercase tracking-wider text-[#1C252E]">
                Assign Hardware Device
              </h3>
              <p className="text-[11px] text-[#637381]">
                Link the live agent telemetry metrics to this employee
              </p>
            </div>
            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={() =>
                  setFormData((p) => ({ ...p, deviceMode: "select" }))
                }
                className={`px-2.5 py-1 text-xs rounded-lg font-medium cursor-pointer transition-colors ${
                  formData.deviceMode === "select"
                    ? "bg-[#0065BD] text-white"
                    : "bg-gray-100 text-gray-700 hover:bg-gray-200"
                }`}
              >
                Available Devices
              </button>
              <button
                type="button"
                onClick={() =>
                  setFormData((p) => ({ ...p, deviceMode: "manual" }))
                }
                className={`px-2.5 py-1 text-xs rounded-lg font-medium cursor-pointer transition-colors ${
                  formData.deviceMode === "manual"
                    ? "bg-[#0065BD] text-white"
                    : "bg-gray-100 text-gray-700 hover:bg-gray-200"
                }`}
              >
                Manual Serial #
              </button>
              <button
                type="button"
                onClick={() =>
                  setFormData((p) => ({ ...p, deviceMode: "none" }))
                }
                className={`px-2.5 py-1 text-xs rounded-lg font-medium cursor-pointer transition-colors ${
                  formData.deviceMode === "none"
                    ? "bg-[#0065BD] text-white"
                    : "bg-gray-100 text-gray-700 hover:bg-gray-200"
                }`}
              >
                No Device
              </button>
            </div>
          </div>

          {formData.deviceMode === "select" && (
            <div className="space-y-3">
              <div>
                <label className="block text-xs font-semibold text-[#1C252E]">
                  Select Monitored Device (by Serial Number)
                </label>
                {loadingDevices ? (
                  <div className="mt-1.5 p-3 text-xs text-gray-500 bg-gray-50 rounded-xl">
                    Loading monitored devices...
                  </div>
                ) : availableDevices.length > 0 ? (
                  <select
                    name="selectedSerialNumber"
                    value={formData.selectedSerialNumber}
                    onChange={handleChange}
                    className="mt-1.5 w-full rounded-xl border border-[#E5E7EB] bg-white py-2.5 px-3.5 text-sm font-medium transition-colors focus:border-[#0065BD] focus:outline-none focus:ring-2 focus:ring-[#0065BD]/20 cursor-pointer"
                  >
                    <option value="">-- Choose Monitored Device --</option>
                    {availableDevices.map((dev) => (
                      <option
                        key={dev.serialNumber || dev.deviceId}
                        value={dev.serialNumber}
                      >
                        {dev.serialNumber} — {dev.deviceName || `${dev.manufacturer || ""} ${dev.model || ""}`} ({dev.connectionStatus || "OFFLINE"})
                      </option>
                    ))}
                  </select>
                ) : (
                  <div className="mt-1.5 p-3 text-xs text-amber-700 bg-amber-50 rounded-xl border border-amber-200">
                    No unassigned devices currently detected. Switch to "Manual Serial #" to enter a serial number directly.
                  </div>
                )}
              </div>

              {selectedDeviceObj && (
                <div className="rounded-xl border border-emerald-200 bg-emerald-50/70 p-3 text-xs space-y-1">
                  <div className="flex items-center justify-between">
                    <span className="font-bold text-emerald-900">
                      {selectedDeviceObj.deviceName || `${selectedDeviceObj.manufacturer || ""} ${selectedDeviceObj.model || ""}`}
                    </span>
                    <span className="inline-flex items-center gap-1 font-bold text-emerald-700">
                      <span className="h-2 w-2 rounded-full bg-emerald-500 animate-pulse" />
                      {selectedDeviceObj.connectionStatus || "ONLINE"}
                    </span>
                  </div>
                  <div className="font-mono text-emerald-800">
                    Serial:{" "}
                    <span className="font-bold">
                      {selectedDeviceObj.serialNumber}
                    </span>
                  </div>
                  <div className="text-gray-600">
                    OS: {selectedDeviceObj.operatingSystem || "Windows"} • CPU:{" "}
                    {selectedDeviceObj.processor || "Detecting..."}
                  </div>
                </div>
              )}
            </div>
          )}

          {formData.deviceMode === "manual" && (
            <div className="space-y-2">
              <div>
                <label className="block text-xs font-semibold text-[#1C252E]">
                  Device Serial Number <span className="text-red-500">*</span>
                </label>
                <input
                  type="text"
                  name="manualSerialNumber"
                  value={formData.manualSerialNumber}
                  onChange={handleChange}
                  placeholder="e.g. PF5N8G2C"
                  className={`mt-1.5 w-full rounded-xl border py-2.5 px-3.5 text-sm font-mono uppercase transition-colors focus:outline-none focus:ring-2 ${
                    errors.manualSerialNumber
                      ? "border-red-500 focus:ring-red-200"
                      : "border-[#E5E7EB] focus:border-[#0065BD] focus:ring-[#0065BD]/20"
                  }`}
                />
                {errors.manualSerialNumber && (
                  <p className="mt-1 text-xs text-red-500">
                    {errors.manualSerialNumber}
                  </p>
                )}
              </div>

              {/* Live lookup state indicator */}
              {lookupState.loading && (
                <div className="text-[11px] text-gray-500 flex items-center gap-1.5">
                  <span className="h-2 w-2 rounded-full bg-blue-500 animate-pulse" />
                  Checking serial number...
                </div>
              )}

              {!lookupState.loading && lookupState.checked && (
                <div
                  className={`rounded-xl border p-2.5 text-xs ${
                    lookupState.assignable
                      ? "border-emerald-200 bg-emerald-50 text-emerald-800"
                      : "border-rose-200 bg-rose-50 text-rose-800"
                  }`}
                >
                  <p className="font-medium">{lookupState.message}</p>
                  {lookupState.device && (
                    <p className="mt-0.5 text-[11px] opacity-90 font-mono">
                      {lookupState.device.deviceName} (Status: {lookupState.device.connectionStatus})
                    </p>
                  )}
                </div>
              )}

              <p className="text-[11px] text-[#637381]">
                The agent device telemetry will automatically link to this employee based on the hardware serial number.
              </p>
            </div>
          )}

          {formData.deviceMode === "none" && (
            <div className="rounded-xl border border-gray-200 bg-gray-50 p-3 text-xs text-gray-600">
              This employee will be created without an assigned device. You can assign a device by serial number at any time later.
            </div>
          )}
        </div>
      </form>
    </Modal>
  );
}
