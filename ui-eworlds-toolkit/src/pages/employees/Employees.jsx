import { useState, useMemo, useEffect, useCallback } from "react";
import { useNavigate } from "react-router-dom";
import { employeeService } from "../../services/employeeService";
import useAutoRefresh from "../../hooks/useAutoRefresh";
import { usePermission } from "../../hooks/usePermission";
import { useAuth } from "../../hooks/useAuth";
import {
  EmployeeHeader,
  EmployeeMetricCards,
  EmployeeFilters,
  EmployeeTable,
  AddEmployeeModal,
  EditEmployeeModal,
  DeleteEmployeeModal,
} from "../../components/employees";
import { ErrorState } from "../../components/common";

const DEFAULT_ROLES = [
  "Software Engineer",
  "Senior Software Engineer",
  "Lead Architect",
  "Product Designer",
  "Product Manager",
  "DevOps & Infrastructure",
  "QA Engineer",
  "Data Engineer",
  "Security Specialist",
];

export default function Employees() {
  const navigate = useNavigate();
  const { canWrite } = usePermission();
  const { user: authUser, updateUserProfileImage } = useAuth();
  const canWriteEmployees = canWrite("EMPLOYEES_DEVICES");

  // Metrics state
  const [metrics, setMetrics] = useState({
    totalEmployees: 0,
    activeDevices: 0,
    inRepair: 0,
    inactiveDevices: 0,
  });

  // Primary data state
  const [employees, setEmployees] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");

  // Search state
  const [searchQuery, setSearchQuery] = useState("");
  const [debouncedSearchQuery, setDebouncedSearchQuery] = useState("");

  // Pagination state (10 rows per page)
  const PAGE_SIZE = 10;
  const [currentPage, setCurrentPage] = useState(1);
  const [totalPages, setTotalPages] = useState(1);
  const [totalCount, setTotalCount] = useState(0);

  // Sorting
  const [sortBy, setSortBy] = useState("createdAt");
  const [sortDir, setSortDir] = useState("desc");

  const handleSortChange = (field, dir) => {
    setSortBy(field);
    setSortDir(dir);
    setCurrentPage(1);
  };

  // Modal & Notification state
  const [isAddModalOpen, setIsAddModalOpen] = useState(false);
  const [editingEmployee, setEditingEmployee] = useState(null);
  const [deletingEmployee, setDeletingEmployee] = useState(null);
  const [successToast, setSuccessToast] = useState("");

  // Debounce search query changes by 300ms
  useEffect(() => {
    const handler = setTimeout(() => {
      setDebouncedSearchQuery(searchQuery);
      setCurrentPage(1);
    }, 300);
    return () => clearTimeout(handler);
  }, [searchQuery]);

  // Fetch metrics from backend
  const fetchMetrics = useCallback(async () => {
    try {
      const data = await employeeService.getEmployeeMetrics();
      if (data) {
        setMetrics({
          totalEmployees: data.totalEmployees ?? 0,
          activeDevices: data.activeDevices ?? data.activeEmployees ?? 0,
          inRepair: data.inRepair ?? data.inRepairDevices ?? 0,
          inactiveDevices: data.inactiveDevices ?? data.inactiveEmployees ?? 0,
        });
      }
    } catch (err) {
      console.error("Failed to load employee metrics:", err);
    }
  }, []);

  // Fetch paginated employee list from backend
  const fetchEmployees = useCallback(async (isBackground = false) => {
    try {
      if (!isBackground) {
        setLoading(true);
        setError("");
      }
      const params = {
        page: currentPage - 1,
        size: PAGE_SIZE,
        search: debouncedSearchQuery.trim(),
        sortBy,
        sortDir,
      };

      const response = await employeeService.getEmployees(params);
      if (response && Array.isArray(response.content)) {
        const mappedEmployees = response.content.map((emp) => ({
          id: emp.employeeId,
          employeeId: emp.employeeCode || `EMP-${emp.employeeId}`,
          employeeName:
            emp.fullName ||
            [emp.firstName, emp.lastName].filter(Boolean).join(" "),
          email: emp.email,
          phone: emp.phone,
          role: emp.designation || emp.role || "—",
          profileImage: emp.profileImage || null,
          reportingManagerId:
            emp.reportingManagerId ?? emp.reportsTo?.employeeId ?? null,
          reportingManagerName:
            emp.reportingManagerName || emp.reportsTo?.fullName || null,
          accountStatus: emp.status || "ACTIVE",
          deviceStatus:
            emp.device?.connectionStatus ||
            (emp.device ? emp.device.deviceStatus || "Assigned" : "Unassigned"),
          deviceName: emp.device?.deviceName || "—",
          serialNumber: emp.device?.serialNumber || "Unassigned",
          deviceId: emp.device?.serialNumber || "",
          warrantyDate: emp.device?.warrantyExpiryDate || null,
        }));
        setEmployees(mappedEmployees);
        setTotalCount(response.totalElements ?? mappedEmployees.length);
        setTotalPages(response.totalPages ?? 1);
      } else {
        setEmployees([]);
        setTotalCount(0);
        setTotalPages(1);
      }
    } catch (err) {
      console.error("Failed to fetch employees:", err);
      if (!isBackground) {
        setError(
          "We couldn't load the employee list right now. Please check your connection and try again."
        );
      }
      setEmployees([]);
    } finally {
      if (!isBackground) {
        setLoading(false);
      }
    }
  }, [
    currentPage,
    PAGE_SIZE,
    debouncedSearchQuery,
    sortBy,
    sortDir,
  ]);

  // Initial load
  useEffect(() => {
    fetchMetrics();
  }, [fetchMetrics]);

  // 30-Second Active-Tab Auto-Refresh (paused when any modal is open)
  useAutoRefresh(
    useCallback(() => {
      fetchMetrics();
      fetchEmployees(true);
    }, [fetchMetrics, fetchEmployees]),
    30000,
    !isAddModalOpen && !editingEmployee && !deletingEmployee
  );

  useEffect(() => {
    fetchEmployees();
  }, [fetchEmployees]);

  // Distinct roles accumulated across fetches so dropdown keeps all options while filtering
  const [knownRoles, setKnownRoles] = useState(DEFAULT_ROLES);
  useEffect(() => {
    const incoming = employees
      .map((e) => e.role)
      .filter((r) => r && r !== "—");
    if (incoming.length > 0) {
      setKnownRoles((prev) => Array.from(new Set([...prev, ...incoming])).sort());
    }
  }, [employees]);
  const roles = knownRoles;

  // Reset pagination when search changes
  const handleSearchChange = (value) => {
    setSearchQuery(value);
  };

  const handleClearFilters = () => {
    setSearchQuery("");
    setDebouncedSearchQuery("");
    setCurrentPage(1);
  };

  const handleRowClick = (employee) => {
    const targetId = employee.id || employee.employeeId;
    navigate(`/employees/${targetId}`);
  };

  const handleAddEmployee = async (payload) => {
    await employeeService.createEmployee(payload);
    setIsAddModalOpen(false);
    setSuccessToast(
      `Employee ${payload.firstName} ${payload.lastName || ""} added successfully!`
    );
    // Refresh both metrics and current listing
    await fetchMetrics();
    setCurrentPage(1);
    await fetchEmployees();

    setTimeout(() => {
      setSuccessToast("");
    }, 5000);
  };

  const handleUpdateEmployee = async (employeeId, payload) => {
    const updated = await employeeService.updateEmployee(employeeId, payload);
    setEditingEmployee(null);
    setSuccessToast(
      `Employee ${payload.firstName} ${payload.lastName || ""} updated successfully!`
    );
    if (authUser?.id != null && Number(authUser.id) === Number(employeeId)) {
      updateUserProfileImage(updated?.profileImage ?? (payload.profileImage || null));
    }
    await fetchMetrics();
    await fetchEmployees();

    setTimeout(() => {
      setSuccessToast("");
    }, 5000);
  };

  const handleDeleteEmployee = async (employeeId) => {
    await employeeService.deleteEmployee(employeeId);
    setDeletingEmployee(null);
    setSuccessToast("Employee deleted successfully.");
    await fetchMetrics();
    await fetchEmployees();

    setTimeout(() => {
      setSuccessToast("");
    }, 5000);
  };

  return (
    <div className="space-y-6 text-[#24211D]">
      {/* Success notification */}
      {successToast && (
        <div className="flex items-center justify-between rounded-xl border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm font-semibold text-emerald-800 shadow-sm animate-fadeIn">
          <div className="flex items-center gap-2">
            <span className="flex h-5 w-5 items-center justify-center rounded-full bg-emerald-200 text-emerald-800">
              ✓
            </span>
            <span>{successToast}</span>
          </div>

          <button
            type="button"
            onClick={() => setSuccessToast("")}
            className="cursor-pointer text-emerald-700 hover:text-emerald-900"
          >
            ✕
          </button>
        </div>
      )}

      <EmployeeHeader onAddEmployee={() => setIsAddModalOpen(true)} />

      {/* Metric Cards */}
      <EmployeeMetricCards
        totalEmployees={metrics.totalEmployees}
        activeCount={metrics.activeDevices}
        repairCount={metrics.inRepair}
        inactiveCount={metrics.inactiveDevices}
        loading={loading}
      />

      {/* Search Bar */}
      <EmployeeFilters
        searchQuery={searchQuery}
        onSearchChange={handleSearchChange}
        totalCount={totalCount}
      />

      {/* Error state */}
      {!loading && error && (
        <ErrorState
          variant="banner"
          title="Unable to load employees"
          message={error}
          onRetry={() => {
            fetchMetrics();
            fetchEmployees();
          }}
        />
      )}

      {/* Employee Table with skeletal loading */}
      {(!error || loading) && (
        <EmployeeTable
          employees={employees}
          totalEmployeesCount={totalCount}
          currentPage={currentPage}
          pageSize={PAGE_SIZE}
          totalPages={totalPages}
          onPageChange={setCurrentPage}
          onRowClick={handleRowClick}
          onClearFilters={handleClearFilters}
          sortBy={sortBy}
          sortDir={sortDir}
          onSortChange={handleSortChange}
          onEdit={(emp) => setEditingEmployee(emp)}
          onDelete={(emp) => setDeletingEmployee(emp)}
          loading={loading}
        />
      )}

      {/* Add Employee Modal */}
      <AddEmployeeModal
        isOpen={isAddModalOpen}
        onClose={() => setIsAddModalOpen(false)}
        onSave={handleAddEmployee}
        roles={roles}
        nextId={totalCount + 1}
      />

      {/* Edit Employee Modal */}
      <EditEmployeeModal
        isOpen={Boolean(editingEmployee)}
        employee={editingEmployee}
        onClose={() => setEditingEmployee(null)}
        onSave={handleUpdateEmployee}
        roles={roles}
      />

      {/* Delete Employee Modal */}
      <DeleteEmployeeModal
        isOpen={Boolean(deletingEmployee)}
        employee={deletingEmployee}
        onClose={() => setDeletingEmployee(null)}
        onConfirm={handleDeleteEmployee}
      />
    </div>
  );
}
