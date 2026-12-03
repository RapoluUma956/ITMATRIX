import React, { useState, useMemo } from "react";
import { DataTable, SearchBar, Button } from "../common";
import {
  RotateCcwIcon,
  HistoryIcon,
  PencilIcon,
  TrashIcon,
  UserPlusIcon,
  ChevronDownIcon,
} from "../common/Icons";

export default function LaptopTable({
  laptopConfigurations = [],
  loading = false,
  totalElements = 0,
  currentPage = 0, // 0-indexed for backend API
  pageSize = 10,
  totalPages = 1,
  onPageChange,
  searchQuery = "",
  onSearchChange,
  onRefresh,
  onAssignLaptop,
  onViewDeviceHistory,
  onEditLaptop,
  onDeleteLaptop,
}) {
  const [expandedKeys, setExpandedKeys] = useState({});

  const toggleExpand = (key) => {
    setExpandedKeys((prev) => ({
      ...prev,
      [key]: !prev[key],
    }));
  };

  // Normalize storage/RAM size values to nearest 5 GB to handle
  // minor backend reporting differences (e.g. 474 GB vs 475 GB → both become 475).
  const normalizeSize = (val) => {
    const num = parseFloat(String(val || "").replace(/[^0-9.]/g, ""));
    if (isNaN(num)) return String(val || "");
    return String(Math.round(num / 5) * 5);
  };

  // Deduplicate: merge rows with the same brand+model+ram+ssd into one,
  // summing all numeric metrics and concatenating all device arrays.
  const deduplicatedData = useMemo(() => {
    const map = new Map();
    for (const item of laptopConfigurations || []) {
      const key = `${item.brand}-${item.model}-${normalizeSize(item.ram)}-${normalizeSize(item.ssd)}`;
      if (map.has(key)) {
        const ex = map.get(key);
        ex.total = (ex.total || 0) + (item.total || 0);
        ex.assigned = (ex.assigned || 0) + (item.assigned || 0);
        ex.remaining = (ex.remaining || 0) + (item.remaining || 0);
        ex.repair = (ex.repair || 0) + (item.repair || 0);
        ex.devices = [...(ex.devices || []), ...(item.devices || [])];
      } else {
        map.set(key, {
          ...item,
          configKey: key,
          devices: [...(item.devices || [])],
        });
      }
    }
    return Array.from(map.values());
  }, [laptopConfigurations]);

  const renderExpandedUnits = (item) => {
    return (
      <div className="rounded-xl border border-[#E5E7EB] bg-white p-4 shadow-2xs">
        <div className="mb-3 flex items-center justify-between text-xs font-bold text-[#1C252E]">
          <span>
            Registered Units: {item.brand} {item.model} ({item.ram} / {item.ssd})
          </span>
          <span className="font-medium text-[#637381]">
            {item.devices?.length || 0} units in inventory
          </span>
        </div>

        {item.devices && item.devices.length > 0 ? (
          <div className="overflow-x-auto w-full max-w-full">
            <table className="min-w-[650px] w-full text-left text-xs text-[#1C252E]">
              <thead className="border-b border-[#E5E7EB] bg-[#FAFAFA] text-xs font-bold uppercase tracking-wider text-[#637381]">
                <tr>
                  <th className="py-3 px-3">Asset Tag</th>
                  <th className="py-3 px-3">Serial Number</th>
                  <th className="py-3 px-3">Warranty Expiry</th>
                  <th className="py-3 px-3">Assignment Status</th>
                  <th className="py-3 px-3">Hardware Health</th>
                  <th className="py-3 px-3 text-right">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[#EBF0EE]">
                {item.devices.map((dev) => (
                  <tr
                    key={dev.deviceId || dev.serialNumber}
                    className="hover:bg-[#FAFAFA] transition-colors"
                  >
                    <td className="py-2.5 px-3 font-mono font-bold text-[#0065BD]">
                      {dev.assetTag || `AST-${dev.deviceId}`}
                    </td>
                    <td className="py-2.5 px-3 font-mono text-[#1C252E]">
                      {dev.serialNumber}
                    </td>
                    <td className="py-2.5 px-3 text-[#637381]">
                      {dev.warrantyExpiryDate ? String(dev.warrantyExpiryDate) : "N/A"}
                    </td>
                    <td className="py-2.5 px-3">
                      {dev.assignmentStatus === "ASSIGNED" ? (
                        <span className="inline-flex items-center gap-1 rounded-full bg-[#E8F8F2] px-2.5 py-0.5 text-[11px] font-bold text-[#4CAF50]">
                          ● Assigned {dev.assignedUserName ? `to ${dev.assignedUserName}` : ""}
                        </span>
                      ) : (
                        <div className="flex items-center gap-2">
                          <span className="inline-flex items-center gap-1 rounded-full bg-[#EBF3FB] px-2.5 py-0.5 text-[11px] font-bold text-[#0065BD]">
                            ○ Available (Unassigned)
                          </span>
                          {onAssignLaptop && (
                            <button
                              type="button"
                              onClick={() =>
                                onAssignLaptop({
                                  ...dev,
                                  brand: item.brand,
                                  model: item.model,
                                  ram: item.ram,
                                  ssd: item.ssd,
                                })
                              }
                              className="rounded-lg p-1 text-[#637381] hover:bg-emerald-50 hover:text-[#4CAF50] cursor-pointer"
                              title="Assign to Employee"
                            >
                              <UserPlusIcon className="h-4 w-4" />
                            </button>
                          )}
                        </div>
                      )}
                    </td>
                    <td className="py-2.5 px-3">
                      <span
                        className={`inline-flex items-center rounded-md px-2 py-0.5 text-[11px] font-semibold ${
                          dev.deviceStatus === "REPAIR"
                            ? "border border-amber-200 bg-amber-50 text-amber-700"
                            : "bg-[#F1F5F9] text-[#1E293B]"
                        }`}
                      >
                        {dev.deviceStatus || "ACTIVE"}
                      </span>
                    </td>
                    <td className="py-2.5 px-3 text-right">
                      <div className="flex items-center justify-end gap-1">
                        <button
                          type="button"
                          onClick={(e) => {
                            e.stopPropagation();
                            onViewDeviceHistory &&
                              onViewDeviceHistory({
                                ...dev,
                                brand: item.brand,
                                model: item.model,
                                ram: item.ram,
                                ssd: item.ssd,
                              });
                          }}
                          className="rounded-lg p-1.5 text-[#637381] transition-colors hover:bg-sky-50 hover:text-[#0065BD] cursor-pointer"
                          title="View Assignment History"
                        >
                          <HistoryIcon className="h-4 w-4" />
                        </button>

                        {onEditLaptop && (
                          <button
                            type="button"
                            onClick={(e) => {
                              e.stopPropagation();
                              onEditLaptop({
                                ...dev,
                                brand: item.brand,
                                model: item.model,
                              });
                            }}
                            className="rounded-lg p-1.5 text-[#637381] transition-colors hover:bg-yellow-50 hover:text-[#EAB308] cursor-pointer"
                            title="Edit Laptop Details"
                          >
                            <PencilIcon className="h-4 w-4" />
                          </button>
                        )}

                        {onDeleteLaptop && (
                          <button
                            type="button"
                            onClick={(e) => {
                              e.stopPropagation();
                              onDeleteLaptop({
                                ...dev,
                                brand: item.brand,
                                model: item.model,
                              });
                            }}
                            className="rounded-lg p-1.5 text-[#637381] transition-colors hover:bg-rose-50 hover:text-[#EF4444] cursor-pointer"
                            title="Delete Laptop from Registry"
                          >
                            <TrashIcon className="h-4 w-4" />
                          </button>
                        )}
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : (
          <div className="py-4 text-center text-xs text-[#637381]">
            No physical unit records found for this configuration.
          </div>
        )}
      </div>
    );
  };

  const columns = [
    {
      key: "model",
      header: "Configuration & Model",
      sortValue: (item) => `${item.brand || ""} ${item.model || ""}`.trim(),
      render: (item) => (
        <div>
          <div className="font-bold text-sm text-[#1C252E] group-hover:text-[#0065BD] transition-colors">
            {item.brand} {item.model}
          </div>
          <div className="mt-0.5 text-xs font-medium text-[#637381]">
            Hardware configurations in inventory
          </div>
        </div>
      ),
    },
    {
      key: "specs",
      header: "RAM / Storage",
      sortValue: (item) =>
        (parseFloat(normalizeSize(item.ram)) || 0) * 100000 +
        (parseFloat(normalizeSize(item.ssd)) || 0),
      render: (item) => (
        <div className="flex items-center gap-1.5">
          <span className="inline-flex items-center rounded-md border border-[#E5E7EB] bg-[#FAFAFA] px-2 py-0.5 text-xs font-medium text-[#1C252E]">
            {item.ram || "16 GB"} RAM
          </span>
          <span className="inline-flex items-center rounded-md border border-[#E5E7EB] bg-[#FAFAFA] px-2 py-0.5 text-xs font-medium text-[#1C252E]">
            {item.ssd || "512 GB"} SSD
          </span>
        </div>
      ),
    },
    {
      key: "total",
      header: "Total Stock",
      align: "center",
      render: (item) => (
        <span className="font-semibold text-sm text-[#1C252E]">
          {item.total ?? 0}
        </span>
      ),
    },
    {
      key: "assigned",
      header: "Assigned",
      align: "center",
      render: (item) => (
        <span className="font-semibold text-sm text-[#4CAF50]">
          {item.assigned ?? 0}
        </span>
      ),
    },
    {
      key: "remaining",
      header: "Available",
      align: "center",
      render: (item) => (
        <span className="font-semibold text-sm text-[#0065BD]">
          {item.remaining ?? 0}
        </span>
      ),
    },
    {
      key: "repair",
      header: "In Repair",
      align: "center",
      render: (item) => (
        <span className="font-semibold text-sm text-[#F97316]">
          {item.repair ?? 0}
        </span>
      ),
    },
    {
      key: "actions",
      header: "Hardware Units",
      align: "right",
      render: (item) => {
        const rowKey = item.configKey;
        const isExpanded = !!expandedKeys[rowKey];
        const unitCount = item.devices?.length || item.total || 0;

        return (
          <div
            className="flex items-center justify-end gap-2"
            onClick={(e) => e.stopPropagation()}
          >
            <button
              type="button"
              onClick={() => toggleExpand(rowKey)}
              className={`inline-flex cursor-pointer items-center gap-1.5 rounded-lg border px-3 py-1.5 text-xs font-semibold transition-all ${
                isExpanded
                  ? "border-[#0065BD] bg-[#EBF3FB] text-[#0065BD]"
                  : "border-[#E5E7EB] bg-white text-[#1C252E] hover:border-[#0065BD] hover:bg-[#FAFAFA] hover:text-[#0065BD]"
              }`}
            >
              <span>{unitCount} units</span>
              <ChevronDownIcon
                className={`h-3.5 w-3.5 transition-transform duration-200 ${
                  isExpanded ? "rotate-180" : ""
                }`}
              />
            </button>
          </div>
        );
      },
    },
  ];

  return (
    <div className="space-y-4">
      {/* Top Search Card */}
      <div className="rounded-2xl border border-[#E5E7EB] bg-white p-5 shadow-sm">
        <div className="flex flex-col gap-1 sm:flex-row sm:items-center sm:justify-between">
          <div>
            <h2 className="text-lg font-bold text-[#1C252E] sm:text-xl">
              Laptop Inventory
            </h2>
            <p className="text-xs font-medium text-[#637381]">
              Individually serialized hardware records grouped by configuration
            </p>
          </div>

          <div className="flex items-center gap-2">
            {onRefresh && (
              <Button
                variant="outline"
                size="sm"
                onClick={onRefresh}
                icon={<RotateCcwIcon className="h-3.5 w-3.5" />}
              >
                Refresh
              </Button>
            )}
          </div>
        </div>

        {/* Search Bar */}
        <div className="mt-4">
          <div className="w-full">
            <SearchBar
              value={searchQuery}
              onChange={onSearchChange}
              placeholder="Search laptop brand, model, RAM, SSD..."
              variant="long"
            />
          </div>
        </div>
      </div>

      {/* Reusable DataTable with sorting on every column */}
      <DataTable
        data={deduplicatedData}
        columns={columns}
        keyField="configKey"
        showSerialNo={true}
        serialNoHeader="#"
        currentPage={currentPage + 1}
        totalPages={totalPages}
        totalItems={deduplicatedData.length}
        pageSize={pageSize}
        itemLabel="configurations"
        onPageChange={(newPage) => onPageChange && onPageChange(newPage - 1)}
        loading={loading}
        emptyMessage="No laptop configurations found"
        emptySubtitle="Try adjusting your search query."
        renderExpandedRow={renderExpandedUnits}
        expandedRowKeys={expandedKeys}
      />
    </div>
  );
}
