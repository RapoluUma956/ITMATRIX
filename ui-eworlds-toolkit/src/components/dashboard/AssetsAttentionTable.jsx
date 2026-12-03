import { useState, useEffect, useRef, useCallback } from "react";
import { Link } from "react-router-dom";
import { DataTable, StatusBadge, SearchBar } from "../common";
import { ResourceMeter } from "../common/Icons";
import { dashboardService } from "../../services/dashboardService";

function formatRelativeTime(dateString) {
  if (!dateString) return "Never";
  if (
    typeof dateString === "string" &&
    (dateString.includes("ago") || dateString.toLowerCase() === "now")
  ) {
    return dateString;
  }
  try {
    const diffMs = Date.now() - new Date(dateString).getTime();
    if (isNaN(diffMs)) return String(dateString);
    if (diffMs < 0 || diffMs < 60000) return "Just now";
    const minutes = Math.floor(diffMs / 60000);
    if (minutes < 60) return `${minutes}m ago`;
    const hours = Math.floor(minutes / 60);
    if (hours < 24) return `${hours}h ago`;
    const days = Math.floor(hours / 24);
    return `${days}d ago`;
  } catch {
    return String(dateString);
  }
}

export default function AssetsAttentionTable({
  filterCounts = {},
  refreshKey = 0,
}) {
  const [activeFilterTab, setActiveFilterTab] = useState("ALL");
  const [assetSearchQuery, setAssetSearchQuery] = useState("");
  const [currentPage, setCurrentPage] = useState(0); // 0-indexed for backend API
  const [sortBy, setSortBy] = useState("lastSeenAt");
  const [sortDir, setSortDir] = useState("asc");

  const [assets, setAssets] = useState([]);
  const [pagination, setPagination] = useState({
    page: 0,
    size: 4,
    totalElements: 0,
    totalPages: 1,
  });
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState(null);

  const debounceTimerRef = useRef(null);

  // Fetch attention assets from backend
  const fetchAttentionAssets = useCallback(
    async (filter, search, page, sortField, sortDirection) => {
      setLoading(true);
      setError(null);
      try {
        const response = await dashboardService.getAssetsRequiringAttention({
          filter,
          search: (search || "").trim(),
          page,
          size: 4,
          sortBy: sortField,
          sortDir: sortDirection,
        });

        if (response) {
          setAssets(response.items || []);
          if (response.pagination) {
            setPagination(response.pagination);
          }
        }
      } catch (err) {
        setError(err.message || "Failed to load assets requiring attention");
      } finally {
        setLoading(false);
      }
    },
    []
  );

  // Trigger fetch when filter, page, sort, or refreshKey changes
  useEffect(() => {
    fetchAttentionAssets(
      activeFilterTab,
      assetSearchQuery,
      currentPage,
      sortBy,
      sortDir
    );
  }, [
    activeFilterTab,
    currentPage,
    sortBy,
    sortDir,
    refreshKey,
    fetchAttentionAssets,
  ]);

  // Clean up debounce timer on unmount
  useEffect(() => {
    return () => {
      if (debounceTimerRef.current) {
        clearTimeout(debounceTimerRef.current);
      }
    };
  }, []);

  // Handle Search Input with 300ms Debounce
  const handleSearchChange = (val) => {
    const query = typeof val === "string" ? val : val?.target?.value || "";
    setAssetSearchQuery(query);
    setCurrentPage(0);

    if (debounceTimerRef.current) {
      clearTimeout(debounceTimerRef.current);
    }

    debounceTimerRef.current = setTimeout(() => {
      fetchAttentionAssets(activeFilterTab, query, 0, sortBy, sortDir);
    }, 300);
  };

  const handleSearchClear = () => {
    setAssetSearchQuery("");
    setCurrentPage(0);
    fetchAttentionAssets(activeFilterTab, "", 0, sortBy, sortDir);
  };

  const handleTabChange = (key) => {
    setActiveFilterTab(key);
    setCurrentPage(0);
  };

  const handleSortChange = (colKey, dir) => {
    setSortBy(colKey);
    setSortDir(dir);
    setCurrentPage(0);
  };

  const filterTabs = [
    {
      key: "ALL",
      label: "All",
      count: filterCounts.all ?? pagination.totalElements,
    },
    {
      key: "CRITICAL",
      label: "Critical",
      count: filterCounts.critical ?? 0,
    },
    {
      key: "WARNING",
      label: "Warning",
      count: filterCounts.warning ?? 0,
    },
    {
      key: "OFFLINE",
      label: "Offline",
      count: filterCounts.offline ?? 0,
    },
  ];

  const columns = [
    {
      key: "assetTag",
      header: "Device / Asset Tag",
      width: "160px",
      sortValue: (asset) => asset.assetTag || asset.tag || "",
      render: (asset) => (
        <span className="inline-block rounded-md bg-[#F1F5F9] px-2.5 py-1 font-mono text-xs font-bold text-[#1E293B]">
          {asset.assetTag || asset.tag || "—"}
        </span>
      ),
    },
    {
      key: "employeeName",
      header: "Employee",
      minWidth: "160px",
      sortValue: (asset) => asset.employeeName || asset.employee || "Unassigned",
      render: (asset) => (
        <span className="text-sm font-medium text-[#334155]">
          {asset.employeeName || asset.employee || "Unassigned"}
        </span>
      ),
    },
    {
      key: "designation",
      header: "Organization",
      width: "140px",
      sortValue: (asset) => asset.designation || asset.organization || "",
      render: (asset) => (
        <span className="text-xs font-medium text-[#637381]">
          {asset.designation || asset.organization || "—"}
        </span>
      ),
    },
    {
      key: "healthStatus",
      header: "Health",
      width: "120px",
      sortValue: (asset) => asset.healthStatus || asset.health || "Unknown",
      render: (asset) => {
        const health = asset.healthStatus || asset.health || "Unknown";
        return <StatusBadge status={health} variant="pill" />;
      },
    },
    {
      key: "connectionStatus",
      header: "Connection",
      width: "130px",
      sortValue: (asset) => asset.connectionStatus || asset.connection || "Offline",
      render: (asset) => {
        const conn = asset.connectionStatus || asset.connection || "Offline";
        const isOnline = String(conn).toUpperCase() === "ONLINE";
        return (
          <StatusBadge
            status={isOnline ? "Online" : "Offline"}
            variant="pill"
          />
        );
      },
    },
    {
      key: "cpuUsage",
      header: "CPU",
      width: "115px",
      sortValue: (asset) => Number(asset.cpuUsage ?? asset.cpu ?? 0),
      render: (asset) => (
        <ResourceMeter value={asset.cpuUsage ?? asset.cpu ?? 0} />
      ),
    },
    {
      key: "ramUsage",
      header: "RAM",
      width: "115px",
      sortValue: (asset) => Number(asset.ramUsage ?? asset.ram ?? 0),
      render: (asset) => (
        <ResourceMeter value={asset.ramUsage ?? asset.ram ?? 0} />
      ),
    },
    {
      key: "diskUsage",
      header: "Disk",
      width: "115px",
      sortValue: (asset) => Number(asset.diskUsage ?? asset.disk ?? 0),
      render: (asset) => (
        <ResourceMeter value={asset.diskUsage ?? asset.disk ?? 0} />
      ),
    },
    {
      key: "lastSeenAt",
      header: "Last Seen",
      width: "125px",
      sortValue: (asset) => {
        const raw = asset.lastSeenAt || asset.lastSeen;
        const ts = raw ? Date.parse(raw) : NaN;
        return Number.isNaN(ts) ? null : ts;
      },
      render: (asset) => (
        <span className="text-xs font-medium text-[#637381]">
          {formatRelativeTime(asset.lastSeenAt || asset.lastSeen)}
        </span>
      ),
    },
    {
      key: "actions",
      header: "Action",
      align: "right",
      width: "90px",
      sortable: false,
      render: () => (
        <Link
          to="/employees"
          className="inline-flex items-center gap-1 rounded-lg px-2.5 py-1 text-xs font-bold text-[#0065BD] transition-colors hover:bg-[#EBF3FB] hover:text-[#005494]"
        >
          View
        </Link>
      ),
    },
  ];

  const totalPages = Math.max(1, pagination.totalPages || 1);

  return (
    <div className="space-y-4 w-full max-w-full min-w-0">
      {/* Header, Search & Filter Card */}
      <div className="rounded-2xl border border-[#E5E7EB] bg-white p-5 shadow-sm">
        <div className="flex flex-col gap-1 sm:flex-row sm:items-center sm:justify-between">
          <div>
            <h2 className="text-lg font-bold text-[#1C252E]">
              Assets Requiring Attention
            </h2>
            <p className="text-xs font-medium text-[#637381]">
              Devices with critical/warning health issues, high resource consumption, or offline status
            </p>
          </div>
        </div>

        {/* Unified Search Bar */}
        <div className="mt-4">
          <SearchBar
            value={assetSearchQuery}
            onChange={handleSearchChange}
            onClear={handleSearchClear}
            placeholder="Search assets, employees, tags..."
            variant="long"
            size="sm"
          />
        </div>

        {/* Filter Tabs */}
        <div className="mt-4 flex flex-wrap gap-2">
          {filterTabs.map((tab) => {
            const isActive = activeFilterTab === tab.key;
            return (
              <button
                key={tab.key}
                type="button"
                onClick={() => handleTabChange(tab.key)}
                className={`rounded-lg px-3 py-1.5 text-xs font-semibold transition-all ${
                  isActive
                    ? "bg-[#0065BD] text-white shadow-sm"
                    : "bg-[#F1F5F9] text-[#637381] hover:bg-[#E2E8F0]"
                }`}
              >
                {tab.label} ({tab.count})
              </button>
            );
          })}
        </div>

        {error && (
          <div className="mt-4 rounded-xl border border-[#FEE2E2] bg-[#FEF2F2] p-3 text-xs font-medium text-[#DC2626]">
            {error}
          </div>
        )}
      </div>

      {/* Unified DataTable backed by eWorld UI Toolkit */}
      <DataTable
        data={assets}
        columns={columns}
        keyField="deviceId"
        minWidth={1050}
        showSerialNo={true}
        serialNoHeader="#"
        currentPage={currentPage + 1}
        totalPages={totalPages}
        totalItems={pagination.totalElements}
        pageSize={pagination.size}
        itemLabel="assets"
        onPageChange={(page) => setCurrentPage(page - 1)}
        sortBy={sortBy}
        sortDir={sortDir}
        onSortChange={handleSortChange}
        loading={loading}
        emptyMessage={
          assetSearchQuery
            ? "No matching devices found"
            : "All devices look healthy!"
        }
        emptySubtitle={
          assetSearchQuery
            ? "Try checking the asset tag or employee name."
            : "No devices currently need attention."
        }
      />
    </div>
  );
}
