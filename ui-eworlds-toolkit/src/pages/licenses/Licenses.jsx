import React, { useState, useEffect, useCallback } from "react";
import { licenseService } from "../../services/licenseService";
import { usePermission } from "../../hooks/usePermission";
import {
  LicenseHeader,
  LicenseMetricCards,
  LicenseFilters,
  LicenseTable,
  AddEditLicenseModal,
  AssignLicenseModal,
  LicenseDetailModal,
  DeleteLicenseModal,
} from "../../components/licenses";

export default function Licenses() {
  const { canWrite } = usePermission();
  const canWriteLicenses = canWrite("LICENSE_MANAGEMENT");

  // 1. Metric Cards State
  const [summary, setSummary] = useState(null);
  const [summaryLoading, setSummaryLoading] = useState(true);

  // 2. Table & Search State
  const [licenses, setLicenses] = useState([]);
  const [licensesLoading, setLicensesLoading] = useState(true);
  const [page, setPage] = useState(0);
  const [pageSize] = useState(10);
  const [totalElements, setTotalElements] = useState(0);
  const [totalPages, setTotalPages] = useState(1);

  const [searchQuery, setSearchQuery] = useState("");

  // 3. Modals
  const [isAddModalOpen, setIsAddModalOpen] = useState(false);
  const [editingLicense, setEditingLicense] = useState(null);
  const [assigningLicense, setAssigningLicense] = useState(null);
  const [viewingLicenseId, setViewingLicenseId] = useState(null);
  const [deletingLicense, setDeletingLicense] = useState(null);

  // 4. Toast notification
  const [toast, setToast] = useState({ message: "", type: "success" });

  const showToast = (message, type = "success") => {
    setToast({ message, type });
    setTimeout(() => {
      setToast({ message: "", type: "success" });
    }, 4500);
  };

  // Fetch summary
  const fetchSummary = useCallback(async () => {
    try {
      setSummaryLoading(true);
      const data = await licenseService.getSummary();
      setSummary(
        data || {
          totalLicenses: 0,
          totalSeats: 0,
          assignedSeats: 0,
          availableSeats: 0,
          expiringSoonCount: 0,
        }
      );
    } catch (err) {
      console.error("Failed to load license summary:", err);
      setSummary({
        totalLicenses: 0,
        totalSeats: 0,
        assignedSeats: 0,
        availableSeats: 0,
        expiringSoonCount: 0,
      });
    } finally {
      setSummaryLoading(false);
    }
  }, []);

  // Fetch dropdown filter options
  const fetchFilterOptions = useCallback(async () => {
    try {
      const data = await licenseService.getFilterOptions();
      if (data) {
        if (Array.isArray(data.softwares)) {
          setSoftwareOptions(data.softwares);
        }
        if (Array.isArray(data.publishers)) {
          setPublisherOptions(data.publishers);
        }
      }
    } catch (err) {
      console.error("Failed to fetch filter options:", err);
    }
  }, []);

  // Fetch licenses page
  const fetchLicenses = useCallback(async () => {
    try {
      setLicensesLoading(true);
      const res = await licenseService.getLicenses({
        page,
        size: pageSize,
        search: searchQuery,
      });

      if (res && Array.isArray(res.content)) {
        setLicenses(res.content);
        setTotalElements(res.totalElements ?? res.content.length);
        setTotalPages(res.totalPages ?? 1);
      } else {
        setLicenses([]);
        setTotalElements(0);
        setTotalPages(1);
      }
    } catch (err) {
      console.error("Failed to fetch licenses:", err);
      setLicenses([]);
      setTotalElements(0);
      setTotalPages(1);
    } finally {
      setLicensesLoading(false);
    }
  }, [
    page,
    pageSize,
    searchQuery,
  ]);

  // Initial mount
  useEffect(() => {
    fetchSummary();
  }, [fetchSummary]);

  useEffect(() => {
    fetchLicenses();
  }, [fetchLicenses]);

  // Create / Update License
  const handleSaveLicense = async (payload, licenseId) => {
    try {
      if (licenseId) {
        await licenseService.updateLicense(licenseId, payload);
        showToast(`Successfully updated license: ${payload.licenseName}`);
      } else {
        await licenseService.createLicense(payload);
        showToast(`Successfully created new license: ${payload.licenseName}`);
      }
      fetchSummary();
      fetchLicenses();
      fetchFilterOptions();
    } catch (err) {
      showToast(err.message || "Failed to save license.", "error");
      throw err;
    }
  };

  // Assign License
  const handleAssignLicense = async (licenseId, payload, employeeName) => {
    try {
      await licenseService.assignLicense(licenseId, payload);
      showToast(`Successfully assigned license seat to ${employeeName}!`);
      fetchSummary();
      fetchLicenses();
    } catch (err) {
      showToast(err.message || "Failed to assign license.", "error");
      throw err;
    }
  };

  // Delete License
  const handleDeleteLicense = async (licenseId) => {
    try {
      await licenseService.deleteLicense(licenseId);
      showToast("License deleted successfully.");
      fetchSummary();
      fetchLicenses();
      fetchFilterOptions();
    } catch (err) {
      showToast(err.message || "Failed to delete license.", "error");
      throw err;
    }
  };

  // Released seat callback
  const handleReleaseSuccess = () => {
    showToast("License seat released successfully.");
    fetchSummary();
    fetchLicenses();
  };

  return (
    <div className="space-y-6 text-[#24211D]">
      {/* Toast Notification */}
      {toast.message && (
        <div
          className={`flex items-center justify-between rounded-xl border px-4 py-3 text-sm font-semibold shadow-xs transition-all ${
            toast.type === "error"
              ? "border-rose-200 bg-rose-50 text-rose-800"
              : "border-emerald-200 bg-emerald-50 text-emerald-800"
          }`}
        >
          <div className="flex items-center gap-2">
            <span
              className={`flex h-5 w-5 items-center justify-center rounded-full text-xs font-bold ${
                toast.type === "error"
                  ? "bg-rose-200 text-rose-800"
                  : "bg-emerald-200 text-emerald-800"
              }`}
            >
              {toast.type === "error" ? "✕" : "✓"}
            </span>
            <span>{toast.message}</span>
          </div>
          <button
            type="button"
            onClick={() => setToast({ message: "", type: "success" })}
            className="cursor-pointer text-[#637381] hover:text-[#1C252E]"
          >
            ✕
          </button>
        </div>
      )}

      {/* Page Header */}
      <LicenseHeader onAddLicense={canWriteLicenses ? () => setIsAddModalOpen(true) : null} />

      {/* 5 Summary Metric Cards */}
      <LicenseMetricCards metrics={summary} loading={summaryLoading} />

      {/* Search Bar */}
      <LicenseFilters
        searchQuery={searchQuery}
        onSearchChange={(q) => {
          setSearchQuery(q);
          setPage(0);
        }}
        totalCount={totalElements}
      />

      {/* License Inventory Table */}
      <LicenseTable
        licenses={licenses}
        loading={licensesLoading}
        totalElements={totalElements}
        currentPage={page}
        pageSize={pageSize}
        totalPages={totalPages}
        onPageChange={setPage}
        onViewLicense={(lic) => setViewingLicenseId(lic.licenseId)}
        onEditLicense={canWriteLicenses ? (lic) => setEditingLicense(lic) : null}
        onAssignLicense={canWriteLicenses ? (lic) => setAssigningLicense(lic) : null}
        onDeleteLicense={canWriteLicenses ? (lic) => setDeletingLicense(lic) : null}
      />

      {/* Add / Edit License Modal */}
      <AddEditLicenseModal
        isOpen={isAddModalOpen || !!editingLicense}
        onClose={() => {
          setIsAddModalOpen(false);
          setEditingLicense(null);
        }}
        license={editingLicense}
        onSave={handleSaveLicense}
      />

      {/* Assign License Modal */}
      <AssignLicenseModal
        isOpen={!!assigningLicense}
        onClose={() => setAssigningLicense(null)}
        license={assigningLicense}
        onAssign={handleAssignLicense}
      />

      {/* View License Details & Assignments History Modal */}
      <LicenseDetailModal
        isOpen={!!viewingLicenseId}
        onClose={() => setViewingLicenseId(null)}
        licenseId={viewingLicenseId}
        onReleaseSuccess={handleReleaseSuccess}
      />

      {/* Delete Confirmation Modal */}
      <DeleteLicenseModal
        isOpen={!!deletingLicense}
        onClose={() => setDeletingLicense(null)}
        license={deletingLicense}
        onConfirmDelete={handleDeleteLicense}
      />
    </div>
  );
}
