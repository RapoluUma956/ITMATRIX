import React, { useState, useEffect } from "react";
import Modal from "./Modal";
import Button from "./Button";
import { employeeService } from "../../services/employeeService";

function formatDate(dateStr) {
  if (!dateStr || dateStr === "—") return "—";
  try {
    const d = new Date(dateStr);
    if (isNaN(d.getTime())) return dateStr;
    const day = String(d.getDate()).padStart(2, "0");
    const months = [
      "Jan", "Feb", "Mar", "Apr", "May", "Jun",
      "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    ];
    const month = months[d.getMonth()];
    const year = d.getFullYear();
    return `${day}-${month}-${year}`;
  } catch {
    return dateStr;
  }
}

export default function DeviceHistoryModal({
  isOpen = false,
  onClose,
  deviceId,
  device = null,
}) {
  const [historyList, setHistoryList] = useState([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState(null);

  useEffect(() => {
    if (!isOpen || !deviceId) {
      setHistoryList([]);
      setError(null);
      return;
    }

    let isMounted = true;
    setLoading(true);
    setError(null);

    employeeService
      .getDeviceHistory(deviceId)
      .then((res) => {
        if (!isMounted) return;
        const list = res?.content || res?.history || (Array.isArray(res) ? res : []);
        // Sort chronologically by assigned date (earliest to latest)
        const sorted = [...list].sort((a, b) => {
          const da = new Date(a.assignedAt || a.eventDate || 0);
          const db = new Date(b.assignedAt || b.eventDate || 0);
          return da - db;
        });
        setHistoryList(sorted);
      })
      .catch((err) => {
        if (!isMounted) return;
        console.error("Failed to load device assignment history:", err);
        setError(err?.message || "Could not retrieve assignment history for this device.");
      })
      .finally(() => {
        if (isMounted) setLoading(false);
      });

    return () => {
      isMounted = false;
    };
  }, [isOpen, deviceId]);

  const deviceName =
    device?.deviceName ||
    (device?.brand && device?.model
      ? `${device.brand} ${device.model}`
      : "Selected Device");
  const serialNumber = device?.serialNumber || "—";
  const assetTag = device?.assetTag || (deviceId ? `AST-${deviceId}` : "—");

  return (
    <Modal
      isOpen={isOpen}
      onClose={onClose}
      title="Device Assignment History"
      subtitle={`${deviceName} • Serial: ${serialNumber} • Asset Tag: ${assetTag}`}
      size="xl"
      footer={
        <div className="flex justify-end w-full">
          <Button variant="secondary" size="sm" onClick={onClose}>
            Close
          </Button>
        </div>
      }
    >
      <div className="space-y-4">
        {/* Loading State */}
        {loading && (
          <div className="space-y-3 py-4 animate-pulse">
            {[1, 2, 3].map((i) => (
              <div key={i} className="flex items-center gap-3 rounded-xl border border-[#E5E7EB] p-3.5">
                <div className="h-10 w-10 shrink-0 rounded-full bg-slate-100" />
                <div className="flex-1 space-y-2">
                  <div className="h-4 w-1/3 rounded bg-slate-100" />
                  <div className="h-3 w-1/2 rounded bg-slate-100" />
                </div>
              </div>
            ))}
          </div>
        )}

        {/* Error State */}
        {!loading && error && (
          <div className="rounded-xl border border-rose-200 bg-rose-50 p-4 text-xs text-rose-700">
            <p className="font-bold">Unable to load history</p>
            <p className="mt-1">We couldn't retrieve the assignment history right now. Please try again.</p>
          </div>
        )}

        {/* Empty State */}
        {!loading && !error && historyList.length === 0 && (
          <div className="rounded-2xl border border-dashed border-[#E5E7EB] p-12 text-center space-y-3">
            <div className="mx-auto flex h-12 w-12 items-center justify-center rounded-full bg-slate-100 text-[#637381]">
              <svg
                className="h-6 w-6"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                strokeWidth="2"
                strokeLinecap="round"
                strokeLinejoin="round"
              >
                <circle cx="12" cy="12" r="10" />
                <polyline points="12 6 12 12 16 14" />
              </svg>
            </div>
            <h3 className="text-base font-bold text-[#1C252E]">
              No Assignment History Yet
            </h3>
            <p className="text-xs text-[#637381] max-w-sm mx-auto">
              This device hasn't been assigned to any previous employees.
            </p>
          </div>
        )}

        {/* Simplified History Table strictly showing the 6 required columns */}
        {!loading && !error && historyList.length > 0 && (
          <div className="overflow-x-auto w-full max-w-full rounded-xl border border-[#E5E7EB]">
            <table className="min-w-[550px] w-full text-left text-xs text-[#1C252E]">
              <thead className="border-b border-[#E5E7EB] bg-[#FAFAFA] text-xs font-bold uppercase tracking-wider text-[#637381]">
                <tr>
                  <th className="py-3.5 px-3 text-center w-14 text-xs font-bold uppercase tracking-wider text-[#637381]">#</th>
                  <th className="py-3.5 px-4">Employee Name</th>
                  <th className="py-3.5 px-4">Employee Code</th>
                  <th className="py-3.5 px-4">Assigned Date</th>
                  <th className="py-3.5 px-4">Unassigned Date</th>
                  <th className="py-3.5 px-4 text-center">Status</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[#EBF0EE] bg-white">
                {historyList.map((item, index) => {
                  const isCurrentlyAssigned =
                    !item.returnedAt || item.status === "ACTIVE";
                  const assignedDate = formatDate(
                    item.assignedAt || item.eventDate
                  );
                  const unassignedDate = isCurrentlyAssigned ? (
                    <span className="inline-flex items-center gap-1.5 rounded-full bg-emerald-50 px-2.5 py-0.5 text-xs font-bold text-emerald-700 border border-emerald-200">
                      <span className="h-1.5 w-1.5 rounded-full bg-emerald-500 animate-pulse" />
                      Currently Assigned
                    </span>
                  ) : (
                    <span className="font-mono text-xs text-[#1C252E]">
                      {formatDate(item.returnedAt)}
                    </span>
                  );

                  return (
                    <tr
                      key={item.assignmentId || item.eventId || index}
                      className={`transition-colors ${
                        isCurrentlyAssigned
                          ? "bg-[#F0FDF8]/60 font-semibold"
                          : "hover:bg-[#FAFAFA]"
                      }`}
                    >
                      <td className="py-3.5 px-3 text-center font-mono text-xs text-[#637381]">
                        {index + 1}
                      </td>
                      <td className="py-3.5 px-4 font-bold text-sm text-[#1C252E]">
                        {item.employeeName || "—"}
                      </td>
                      <td className="py-3.5 px-4">
                        <span className="rounded bg-[#EBF3FB] px-2 py-0.5 font-mono text-xs font-bold text-[#0065BD]">
                          {item.employeeCode || "—"}
                        </span>
                      </td>
                      <td className="py-3.5 px-4 font-mono text-xs text-[#1C252E]">
                        {assignedDate}
                      </td>
                      <td className="py-3.5 px-4 font-mono text-xs">
                        {unassignedDate}
                      </td>
                      <td className="py-3.5 px-4 text-center">
                        <span
                          className={`inline-flex items-center rounded-full px-2.5 py-0.5 text-[11px] font-bold ${
                            isCurrentlyAssigned
                              ? "bg-emerald-100 text-emerald-800 border border-emerald-200"
                              : "bg-slate-100 text-slate-700 border border-slate-200"
                          }`}
                        >
                          {isCurrentlyAssigned ? "ACTIVE" : "RETURNED"}
                        </span>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </Modal>
  );
}
