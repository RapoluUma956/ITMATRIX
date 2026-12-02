import { useState, useEffect } from "react";
import { dashboardService } from "../../services/dashboardService";
import { Modal, Button } from "../common";

export default function ThresholdSettingsModal({ isOpen, onClose, onThresholdsUpdated }) {
  const [formData, setFormData] = useState({
    cpuWarningPercent: 90,
    ramWarningPercent: 90,
    diskCriticalPercent: 90,
    offlineTimeoutMinutes: 5,
    warrantyWarningDays: 30,
    licenseWarningDays: 30,
  });

  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState(null);
  const [successMsg, setSuccessMsg] = useState(null);
  const [updatedAt, setUpdatedAt] = useState(null);

  // Fetch current thresholds when modal is opened
  useEffect(() => {
    if (!isOpen) {
      setSuccessMsg(null);
      setError(null);
      return;
    }

    let isMounted = true;
    async function loadThresholds() {
      setLoading(true);
      setError(null);
      try {
        const res = await dashboardService.getThresholds();
        if (isMounted && res) {
          setFormData({
            cpuWarningPercent: res.cpuWarningPercent ?? 90,
            ramWarningPercent: res.ramWarningPercent ?? 90,
            diskCriticalPercent: res.diskCriticalPercent ?? 90,
            offlineTimeoutMinutes: res.offlineTimeoutMinutes ?? 5,
            warrantyWarningDays: res.warrantyWarningDays ?? 30,
            licenseWarningDays: res.licenseWarningDays ?? 30,
          });
          setUpdatedAt(res.updatedAt);
        }
      } catch (err) {
        if (isMounted) {
          setError(err.message || "Failed to load threshold settings");
        }
      } finally {
        if (isMounted) setLoading(false);
      }
    }

    loadThresholds();

    return () => {
      isMounted = false;
    };
  }, [isOpen]);

  const handleChange = (field, value) => {
    const num = parseInt(value, 10);
    setFormData((prev) => ({
      ...prev,
      [field]: isNaN(num) ? "" : num,
    }));
  };

  const handleSubmit = async (e) => {
    if (e) e.preventDefault();
    setSaving(true);
    setError(null);
    setSuccessMsg(null);

    // Basic validation
    const payload = {
      cpuWarningPercent: Number(formData.cpuWarningPercent),
      ramWarningPercent: Number(formData.ramWarningPercent),
      diskCriticalPercent: Number(formData.diskCriticalPercent),
      offlineTimeoutMinutes: Number(formData.offlineTimeoutMinutes),
      warrantyWarningDays: Number(formData.warrantyWarningDays),
      licenseWarningDays: Number(formData.licenseWarningDays),
    };

    if (
      payload.cpuWarningPercent < 1 || payload.cpuWarningPercent > 100 ||
      payload.ramWarningPercent < 1 || payload.ramWarningPercent > 100 ||
      payload.diskCriticalPercent < 1 || payload.diskCriticalPercent > 100 ||
      payload.offlineTimeoutMinutes < 1 ||
      payload.warrantyWarningDays < 1 ||
      payload.licenseWarningDays < 1
    ) {
      setError("Please ensure all percentage values are between 1 and 100, and days/minutes are positive.");
      setSaving(false);
      return;
    }

    try {
      const updated = await dashboardService.updateThresholds(payload);
      setSuccessMsg("Threshold settings saved successfully!");
      setUpdatedAt(updated?.updatedAt || new Date().toISOString());

      if (onThresholdsUpdated) {
        onThresholdsUpdated(updated);
      }

      setTimeout(() => {
        setSuccessMsg(null);
        onClose();
      }, 900);
    } catch (err) {
      setError(err.message || "Failed to save threshold settings");
    } finally {
      setSaving(false);
    }
  };

  return (
    <Modal
      isOpen={isOpen}
      onClose={onClose}
      title="Configurable Health Thresholds"
      subtitle="Configure thresholds to automatically detect device health warnings and alerts"
      size="lg"
      footer={
        <div className="flex items-center justify-end gap-3 w-full">
          <Button
            variant="outline"
            size="sm"
            onClick={onClose}
            disabled={saving}
          >
            Cancel
          </Button>
          <Button
            variant="primary"
            size="sm"
            onClick={handleSubmit}
            isLoading={saving}
            disabled={loading || saving}
          >
            Save Configuration
          </Button>
        </div>
      }
    >
      <form onSubmit={handleSubmit} className="space-y-4">
        {error && (
          <div className="rounded-xl border border-[#FEE2E2] bg-[#FEF2F2] p-3 text-xs font-medium text-[#DC2626]">
            {error}
          </div>
        )}

        {successMsg && (
          <div className="rounded-xl border border-[#D1FAE5] bg-[#ECFDF5] p-3 text-xs font-semibold text-[#059669]">
            ✓ {successMsg}
          </div>
        )}

        {loading ? (
          <div className="space-y-4 py-4 animate-pulse">
            <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
              <div className="space-y-2">
                <div className="h-3 w-1/3 rounded bg-slate-100" />
                <div className="h-8 rounded-lg bg-slate-100" />
              </div>
              <div className="space-y-2">
                <div className="h-3 w-1/3 rounded bg-slate-100" />
                <div className="h-8 rounded-lg bg-slate-100" />
              </div>
            </div>
            <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
              <div className="space-y-2">
                <div className="h-3 w-1/3 rounded bg-slate-100" />
                <div className="h-8 rounded-lg bg-slate-100" />
              </div>
              <div className="space-y-2">
                <div className="h-3 w-1/3 rounded bg-slate-100" />
                <div className="h-8 rounded-lg bg-slate-100" />
              </div>
            </div>
          </div>
        ) : (
          <div className="space-y-4">
            <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
              {/* CPU Warning */}
              <div>
                <label className="block text-xs font-bold text-[#1C252E]">
                  CPU Warning Threshold (%)
                </label>
                <p className="mb-1 text-[11px] text-[#637381]">
                  Flag device as warning if CPU exceeds
                </p>
                <div className="relative">
                  <input
                    type="number"
                    min="1"
                    max="100"
                    required
                    value={formData.cpuWarningPercent}
                    onChange={(e) => handleChange("cpuWarningPercent", e.target.value)}
                    className="w-full rounded-lg border border-[#E5E7EB] bg-[#FAFAFA] px-3 py-2 text-xs font-semibold text-[#1C252E] focus:border-[#0065BD] focus:bg-white focus:outline-none"
                  />
                  <span className="absolute right-3 top-2 text-xs text-[#94A3B8]">%</span>
                </div>
              </div>

              {/* RAM Warning */}
              <div>
                <label className="block text-xs font-bold text-[#1C252E]">
                  RAM Warning Threshold (%)
                </label>
                <p className="mb-1 text-[11px] text-[#637381]">
                  Flag device as warning if RAM exceeds
                </p>
                <div className="relative">
                  <input
                    type="number"
                    min="1"
                    max="100"
                    required
                    value={formData.ramWarningPercent}
                    onChange={(e) => handleChange("ramWarningPercent", e.target.value)}
                    className="w-full rounded-lg border border-[#E5E7EB] bg-[#FAFAFA] px-3 py-2 text-xs font-semibold text-[#1C252E] focus:border-[#0065BD] focus:bg-white focus:outline-none"
                  />
                  <span className="absolute right-3 top-2 text-xs text-[#94A3B8]">%</span>
                </div>
              </div>

              {/* Disk Critical */}
              <div>
                <label className="block text-xs font-bold text-[#1C252E]">
                  Disk Critical Threshold (%)
                </label>
                <p className="mb-1 text-[11px] text-[#637381]">
                  Flag device as critical if Disk exceeds
                </p>
                <div className="relative">
                  <input
                    type="number"
                    min="1"
                    max="100"
                    required
                    value={formData.diskCriticalPercent}
                    onChange={(e) => handleChange("diskCriticalPercent", e.target.value)}
                    className="w-full rounded-lg border border-[#E5E7EB] bg-[#FAFAFA] px-3 py-2 text-xs font-semibold text-[#1C252E] focus:border-[#0065BD] focus:bg-white focus:outline-none"
                  />
                  <span className="absolute right-3 top-2 text-xs text-[#94A3B8]">%</span>
                </div>
              </div>

              {/* Offline Timeout */}
              <div>
                <label className="block text-xs font-bold text-[#1C252E]">
                  Offline Heartbeat Timeout (Minutes)
                </label>
                <p className="mb-1 text-[11px] text-[#637381]">
                  Flag device as offline if no telemetry received in
                </p>
                <div className="relative">
                  <input
                    type="number"
                    min="1"
                    required
                    value={formData.offlineTimeoutMinutes}
                    onChange={(e) => handleChange("offlineTimeoutMinutes", e.target.value)}
                    className="w-full rounded-lg border border-[#E5E7EB] bg-[#FAFAFA] px-3 py-2 text-xs font-semibold text-[#1C252E] focus:border-[#0065BD] focus:bg-white focus:outline-none"
                  />
                  <span className="absolute right-3 top-2 text-xs text-[#94A3B8]">mins</span>
                </div>
              </div>

              {/* Warranty Warning */}
              <div>
                <label className="block text-xs font-bold text-[#1C252E]">
                  Warranty Warning Window (Days)
                </label>
                <p className="mb-1 text-[11px] text-[#637381]">
                  Flag warranty warning if expiration is within
                </p>
                <div className="relative">
                  <input
                    type="number"
                    min="1"
                    required
                    value={formData.warrantyWarningDays}
                    onChange={(e) => handleChange("warrantyWarningDays", e.target.value)}
                    className="w-full rounded-lg border border-[#E5E7EB] bg-[#FAFAFA] px-3 py-2 text-xs font-semibold text-[#1C252E] focus:border-[#0065BD] focus:bg-white focus:outline-none"
                  />
                  <span className="absolute right-3 top-2 text-xs text-[#94A3B8]">days</span>
                </div>
              </div>

              {/* License Warning */}
              <div>
                <label className="block text-xs font-bold text-[#1C252E]">
                  License Expiry Window (Days)
                </label>
                <p className="mb-1 text-[11px] text-[#637381]">
                  Alert for software license expiration within
                </p>
                <div className="relative">
                  <input
                    type="number"
                    min="1"
                    required
                    value={formData.licenseWarningDays}
                    onChange={(e) => handleChange("licenseWarningDays", e.target.value)}
                    className="w-full rounded-lg border border-[#E5E7EB] bg-[#FAFAFA] px-3 py-2 text-xs font-semibold text-[#1C252E] focus:border-[#0065BD] focus:bg-white focus:outline-none"
                  />
                  <span className="absolute right-3 top-2 text-xs text-[#94A3B8]">days</span>
                </div>
              </div>
            </div>

            {updatedAt && (
              <p className="pt-2 text-right text-[11px] text-[#94A3B8]">
                Last configured: {new Date(updatedAt).toLocaleString()}
              </p>
            )}
          </div>
        )}
      </form>
    </Modal>
  );
}
