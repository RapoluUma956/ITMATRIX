import React, { useState, useMemo } from "react";
import { DataTable, StatusBadge, SearchBar } from "../../common";

export default function LicensesTab({ licenses = [] }) {
  const [searchQuery, setSearchQuery] = useState("");
  const [copiedKey, setCopiedKey] = useState("");

  const filteredData = useMemo(() => {
    if (!searchQuery.trim()) return licenses;
    const query = searchQuery.toLowerCase().trim();
    return licenses.filter((lic) => {
      const fields = [
        lic.softwareName,
        lic.vendor,
        lic.licenseType,
        lic.licenseKey,
        lic.status,
      ];
      return fields.some((f) => (f || "").toLowerCase().includes(query));
    });
  }, [licenses, searchQuery]);

  const handleCopy = (id, key) => {
    navigator.clipboard.writeText(key);
    setCopiedKey(id);
    setTimeout(() => setCopiedKey(""), 2000);
  };

  const columns = [
    {
      key: "softwareName",
      header: "Software & Subscription",
      render: (item) => (
        <div className="flex items-center gap-3">
          <div className="flex h-9 w-9 shrink-0 items-center justify-center rounded-lg bg-[#EBF3FB] text-[#0065BD]">
            <svg
              className="h-5 w-5"
              viewBox="0 0 16 16"
              fill="currentColor"
              data-filled="true"
              xmlns="http://www.w3.org/2000/svg"
              style={{ stroke: "none" }}
            >
              <g fillRule="evenodd" clipRule="evenodd">
                <path d="M9.16 3.657A2.236 2.236 0 0110.752 3a2.248 2.248 0 11-2.078 3.11l-.001-.002a2.243 2.243 0 01.489-2.451zm1.06 1.061a.737.737 0 01.815-.16.748.748 0 01-.284 1.44.748.748 0 01-.532-1.278l.001-.002z" />
                <path d="M10.354 0a5.68 5.68 0 00-4.906 2.846 5.68 5.68 0 00-.466 4.555L.22 12.162a.75.75 0 00-.22.53v2.558c0 .414.336.75.75.75h2.547a.75.75 0 00.53-.22l.655-.655a1.072 1.072 0 00.311-.784v-.64h.548c.31 0 .618-.123.843-.355l.008-.008c.204-.216.324-.498.33-.801v-.556h.676c.288 0 .566-.117.767-.327l.638-.637a5.664 5.664 0 004.55-.468 5.683 5.683 0 002.798-4.152v-.001a5.68 5.68 0 00-1.602-4.742A5.619 5.619 0 0010.354 0zm-.548 1.536a4.12 4.12 0 013.482 1.178 4.18 4.18 0 011.176 3.483 4.183 4.183 0 01-2.054 3.05 4.163 4.163 0 01-3.671.221.75.75 0 00-.143-.043l-.023-.005a.806.806 0 00-.714.219l-.842.842H5.973a.951.951 0 00-.95.951v.768h-.779a.951.951 0 00-.95.952v1.04l-.308.308H1.5v-1.497L6.355 8.15c.22-.22.311-.567.174-.888a4.178 4.178 0 01.221-3.67 4.18 4.18 0 013.053-2.054h.003z" />
              </g>
            </svg>
          </div>
          <div>
            <p className="font-bold text-sm text-[#1C252E]">{item.softwareName}</p>
            {item.vendor && (
              <span className="text-xs text-[#5C7370]">{item.vendor}</span>
            )}
          </div>
        </div>
      ),
    },
    {
      key: "licenseKey",
      header: "License Key / Seat Tag",
      render: (item) => (
        <div className="flex items-center gap-1.5">
          <span className="font-mono text-xs font-semibold text-[#1E293B] bg-[#F1F5F9] px-2 py-0.5 rounded">
            {item.licenseKey}
          </span>
          <button
            type="button"
            onClick={() => handleCopy(item.id, item.licenseKey)}
            className="text-[#94A3B8] hover:text-[#0065BD] cursor-pointer text-xs"
            title="Copy Key"
          >
            {copiedKey === item.id ? "✓" : "📋"}
          </button>
        </div>
      ),
    },
    {
      key: "licenseType",
      header: "License Type",
      render: (item) => (
        <span className="text-sm font-medium text-[#334155]">
          {item.licenseType}
        </span>
      ),
    },
    {
      key: "assignedDate",
      header: "Assigned Date",
      sortValue: (item) => {
        const ts = item.assignedDate ? Date.parse(item.assignedDate) : NaN;
        return Number.isNaN(ts) ? (item.assignedDate || null) : ts;
      },
      render: (item) => (
        <span className="font-mono text-sm text-[#5C7370]">
          {item.assignedDate}
        </span>
      ),
    },
    {
      key: "expiryDate",
      header: "Expiry Date",
      sortValue: (item) => {
        const ts = item.expiryDate ? Date.parse(item.expiryDate) : NaN;
        return Number.isNaN(ts) ? (item.expiryDate || null) : ts;
      },
      render: (item) => (
        <span className="font-mono text-sm font-bold text-emerald-700">
          {item.expiryDate}
        </span>
      ),
    },
    {
      key: "status",
      header: "Status & Tier",
      sortValue: (item) => `${item.status || "Active"} ${item.tier || ""}`.trim(),
      render: (item) => (
        <div className="flex items-center gap-2">
          <StatusBadge status={item.status || "Active"} />
          {item.tier && (
            <span className="text-[11px] font-medium text-[#637381]">
              {item.tier}
            </span>
          )}
        </div>
      ),
    },
  ];

  return (
    <div className="space-y-4">
      {/* Header */}
      {/* Header and Search */}
      <div className="flex flex-col gap-3">
        
        {/* Full Length Search */}
        <div className="w-full">
          <SearchBar
            value={searchQuery}
            onChange={setSearchQuery}
            placeholder="Search license or vendor..."
            variant="long"
          />
        </div>
      </div>

      {/* Licenses Table */}
      <DataTable
        data={filteredData}
        columns={columns}
        keyField="id"
        minWidth={800}
        showSerialNo={true}
        serialNoHeader="#"
        pageSize={5}
        emptyMessage="No software licenses found"
        emptySubtitle="No enterprise software seats or subscriptions have been allocated to this employee."
      />
    </div>
  );
}
