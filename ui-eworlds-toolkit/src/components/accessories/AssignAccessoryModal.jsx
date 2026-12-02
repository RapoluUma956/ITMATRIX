import React, { useState, useEffect } from "react";
import { Modal, Button } from "../common";
import { employeeService } from "../../services/employeeService";
import { AccessoryPackageIcon, LaptopIcon } from "../common/Icons";

export default function AssignAccessoryModal({
  isOpen,
  onClose,
  item, // either accessory object or laptop device object
  isLaptop = false,
  onAssign,
}) {
  const [employees, setEmployees] = useState([]);
  const [loadingEmployees, setLoadingEmployees] = useState(false);
  const [selectedUserId, setSelectedUserId] = useState("");
  const [quantity, setQuantity] = useState(1);
  const [assignedDate, setAssignedDate] = useState(
    () => new Date().toISOString().split("T")[0]
  );
  const [notes, setNotes] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [errorMessage, setErrorMessage] = useState("");

  // Load employees from server
  useEffect(() => {
    let isMounted = true;
    if (isOpen) {
      setLoadingEmployees(true);
      setErrorMessage("");
      setSelectedUserId("");
      setQuantity(1);
      setAssignedDate(new Date().toISOString().split("T")[0]);
      setNotes("");

      employeeService
        .getEmployees({ size: 100 })
        .then((res) => {
          if (!isMounted) return;
          const list = res?.content || (Array.isArray(res) ? res : []);
          setEmployees(
            list.map((u) => ({
              userId: u.employeeId || u.userId || u.id,
              name:
                u.fullName ||
                [u.firstName, u.lastName].filter(Boolean).join(" ") ||
                `Employee #${u.employeeId}`,
              code: u.employeeCode || `EMP-${u.employeeId}`,
              role: u.designation || u.role || "Staff",
            }))
          );
        })
        .catch(() => {
          if (isMounted) {
            setEmployees([]);
          }
        })
        .finally(() => {
          if (isMounted) setLoadingEmployees(false);
        });
    }
    return () => {
      isMounted = false;
    };
  }, [isOpen]);

  if (!isOpen || !item) return null;

  // Metadata calculations
  const itemName = isLaptop
    ? `${item.brand || ""} ${item.model || ""} ${item.assetTag ? `(${item.assetTag})` : ""}`.trim() || "Laptop Device"
    : item.accessoryName || item.productName || "Accessory";

  const category = isLaptop ? "Laptop Hardware" : item.category || "General Peripheral";
  const brand = item.brand || "Standard";
  const model = item.model || "Standard";
  const totalUnits = isLaptop ? item.total ?? 1 : item.totalQuantity ?? 0;
  const assignedUnits = isLaptop ? item.assigned ?? 0 : item.assignedQuantity ?? 0;
  const availableUnits = isLaptop
    ? item.remaining ?? (item.assignmentStatus === "ASSIGNED" ? 0 : 1)
    : item.availableQuantity ?? Math.max(0, totalUnits - assignedUnits);

  const handleSubmit = async (e) => {
    if (e) e.preventDefault();
    setErrorMessage("");

    if (!selectedUserId) {
      setErrorMessage("Please select an employee to assign this asset.");
      return;
    }

    if (!isLaptop && availableUnits < quantity) {
      setErrorMessage(`Not enough available units to assign. Only ${availableUnits} unit(s) available.`);
      return;
    }

    const selectedEmp = employees.find((emp) => String(emp.userId) === String(selectedUserId));

    try {
      setSubmitting(true);
      await onAssign({
        item,
        userId: Number(selectedUserId),
        employeeName: selectedEmp ? selectedEmp.name : "Employee",
        assignedDate,
        quantity: isLaptop ? 1 : Math.max(1, parseInt(quantity, 10) || 1),
        notes: notes.trim(),
        isLaptop,
      });
      onClose();
    } catch (err) {
      setErrorMessage(err.message || "Failed to assign asset.");
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Modal
      isOpen={isOpen}
      onClose={onClose}
      title={isLaptop ? "Assign Laptop" : "Assign Accessory"}
      size="md"
      footer={
        <div className="flex w-full items-center justify-end gap-3">
          <Button variant="outline" size="md" onClick={onClose}>
            Cancel
          </Button>
          <button
            type="button"
            onClick={handleSubmit}
            disabled={submitting || (!isLaptop && availableUnits <= 0)}
            className="cursor-pointer rounded-xl bg-[#1C252E] px-5 py-2.5 text-sm font-semibold text-white shadow-xs transition-colors hover:bg-[#02211F] disabled:cursor-not-allowed disabled:opacity-50"
          >
            {submitting ? "Assigning..." : isLaptop ? "Assign Laptop" : "Assign Accessory"}
          </button>
        </div>
      }
    >
      <form onSubmit={handleSubmit} className="space-y-4">
        {/* Top Summary Banner */}
        <div className="flex items-center gap-3.5 rounded-xl border border-[#E5E7EB] bg-[#F0F8FF] p-4">
          <div className="flex h-12 w-12 shrink-0 items-center justify-center rounded-2xl bg-[#D6EBFF] text-[#0065BD]">
            {isLaptop ? (
              <LaptopIcon className="h-6 w-6" />
            ) : (
              <AccessoryPackageIcon className="h-6 w-6" />
            )}
          </div>
          <div className="min-w-0 flex-1">
            <h4 className="truncate text-sm font-bold text-[#1C252E] sm:text-base">
              {itemName}
            </h4>
            <div className="mt-0.5 flex flex-wrap items-center gap-x-4 text-xs text-[#5C7370]">
              <span>Category: <strong className="text-[#1C252E]">{category}</strong></span>
              <span>Brand: <strong className="text-[#1C252E]">{brand}</strong></span>
              {model && model !== "Standard" && (
                <span>Model: <strong className="text-[#1C252E]">{model}</strong></span>
              )}
            </div>
            <div className="mt-1 flex flex-wrap items-center gap-x-4 text-xs font-semibold text-[#1C252E]">
              <span>Total: <strong>{totalUnits}</strong></span>
              <span className="text-[#4CAF50]">Assigned: <strong>{assignedUnits}</strong></span>
              <span className="text-[#0065BD]">Available: <strong>{availableUnits}</strong></span>
            </div>
          </div>
        </div>

        {/* Error notification */}
        {errorMessage && (
          <div className="rounded-xl border border-red-200 bg-red-50 p-3 text-xs font-medium text-red-700">
            {errorMessage}
          </div>
        )}

        {/* Available Stock Warning */}
        {!isLaptop && availableUnits <= 0 && (
          <div className="rounded-xl border border-amber-200 bg-amber-50 p-3 text-xs font-medium text-amber-800">
            ⚠️ This accessory has 0 available units. Please add stock before assigning.
          </div>
        )}

        {/* Employee Select */}
        <div>
          <label className="block text-xs font-semibold text-[#1C252E]">
            Employee <span className="text-red-500">*</span>
          </label>
          <div className="relative mt-1.5">
            <select
              required
              value={selectedUserId}
              onChange={(e) => setSelectedUserId(e.target.value)}
              disabled={loadingEmployees}
              className="w-full appearance-none rounded-xl border border-[#E5E7EB] bg-white py-2.5 pl-3.5 pr-10 text-sm text-[#1C252E] transition-colors focus:border-[#0065BD] focus:outline-none focus:ring-2 focus:ring-[#0065BD]/20"
            >
              <option value="">
                {loadingEmployees ? "Getting employee list..." : "Select employee"}
              </option>
              {employees.map((emp) => (
                <option key={emp.userId} value={emp.userId}>
                  {emp.name} ({emp.code}) — {emp.role}
                </option>
              ))}
            </select>
            <div className="pointer-events-none absolute inset-y-0 right-0 flex items-center pr-3.5 text-[#637381]">
              <svg className="h-4 w-4" viewBox="0 0 20 20" fill="currentColor">
                <path
                  fillRule="evenodd"
                  d="M5.23 7.21a.75.75 0 011.06.02L10 11.168l3.71-3.938a.75.75 0 111.08 1.04l-4.25 4.5a.75.75 0 01-1.08 0l-4.25-4.5a.75.75 0 01.02-1.06z"
                  clipRule="evenodd"
                />
              </svg>
            </div>
          </div>
        </div>

        {/* Quantity (Only for general accessories) */}
        {!isLaptop && (
          <div>
            <label className="block text-xs font-semibold text-[#1C252E]">
              Quantity to Assign <span className="text-red-500">*</span>
              <span className="ml-1 font-normal text-[#637381]">
                (max {availableUnits} available)
              </span>
            </label>
            <input
              type="number"
              min="1"
              max={Math.max(1, availableUnits)}
              required
              value={quantity}
              onChange={(e) =>
                setQuantity(Math.max(1, Math.min(availableUnits || 1, parseInt(e.target.value, 10) || 1)))
              }
              className="mt-1.5 w-full rounded-xl border border-[#E5E7EB] bg-white py-2.5 px-3.5 text-sm text-[#1C252E] transition-colors focus:border-[#0065BD] focus:outline-none focus:ring-2 focus:ring-[#0065BD]/20"
            />
          </div>
        )}

        {/* Assignment Date */}
        <div>
          <label className="block text-xs font-semibold text-[#1C252E]">
            Assignment Date <span className="text-red-500">*</span>
          </label>
          <input
            type="date"
            required
            value={assignedDate}
            onChange={(e) => setAssignedDate(e.target.value)}
            className="mt-1.5 w-full rounded-xl border border-[#E5E7EB] bg-white py-2.5 px-3.5 text-sm text-[#1C252E] transition-colors focus:border-[#0065BD] focus:outline-none focus:ring-2 focus:ring-[#0065BD]/20"
          />
        </div>

        {/* Notes Textarea */}
        <div>
          <label className="block text-xs font-semibold text-[#1C252E]">
            Notes
          </label>
          <textarea
            rows={3}
            value={notes}
            onChange={(e) => setNotes(e.target.value)}
            placeholder="Additional notes (optional)"
            className="mt-1.5 w-full rounded-xl border border-[#E5E7EB] bg-white p-3 text-sm text-[#1C252E] placeholder-[#94A3B8] transition-colors focus:border-[#0065BD] focus:outline-none focus:ring-2 focus:ring-[#0065BD]/20"
          />
        </div>
      </form>
    </Modal>
  );
}
