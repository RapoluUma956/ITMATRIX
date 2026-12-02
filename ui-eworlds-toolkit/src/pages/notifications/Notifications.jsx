import React, { useState, useEffect, useCallback, useMemo } from "react";
import notificationService from "../../services/notificationService";
import useAutoRefresh from "../../hooks/useAutoRefresh";
import { MetricCards, SearchBar, Button, ErrorState } from "../../components/common";
import {
  BellIcon,
  CheckCircleIcon,
  AlertTriangleIcon,
  ClockAlertIcon,
  RotateCcwIcon,
  TrashIcon,
} from "../../components/common/Icons";

function getSeverityBadge(severity) {
  const s = (severity || "").toUpperCase();
  switch (s) {
    case "CRITICAL":
      return {
        bg: "bg-red-50 text-red-700 border-red-200",
        dot: "bg-red-600",
        label: "Critical",
      };
    case "HIGH":
      return {
        bg: "bg-amber-50 text-amber-800 border-amber-200",
        dot: "bg-amber-600",
        label: "High",
      };
    case "MEDIUM":
      return {
        bg: "bg-blue-50 text-blue-700 border-blue-200",
        dot: "bg-blue-600",
        label: "Medium",
      };
    case "LOW":
    default:
      return {
        bg: "bg-slate-50 text-slate-700 border-slate-200",
        dot: "bg-slate-500",
        label: "Low",
      };
  }
}

function getTypeIcon(type) {
  const t = (type || "").toUpperCase();
  switch (t) {
    case "SECURITY":
      return (
        <svg className="h-5 w-5 text-red-600" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
          <path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z" />
          <line x1="12" y1="8" x2="12" y2="12" />
          <line x1="12" y1="16" x2="12.01" y2="16" />
        </svg>
      );
    case "HARDWARE":
      return (
        <svg className="h-5 w-5 text-amber-600" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
          <rect x="4" y="4" width="16" height="16" rx="2" />
          <rect x="9" y="9" width="6" height="6" />
          <line x1="9" y1="1" x2="9" y2="4" />
          <line x1="15" y1="1" x2="15" y2="4" />
          <line x1="9" y1="20" x2="9" y2="23" />
          <line x1="15" y1="20" x2="15" y2="23" />
          <line x1="20" y1="9" x2="23" y2="9" />
          <line x1="20" y1="14" x2="23" y2="14" />
          <line x1="1" y1="9" x2="4" y2="9" />
          <line x1="1" y1="14" x2="4" y2="14" />
        </svg>
      );
    case "LICENSE":
      return (
        <svg
          className="h-5 w-5 text-indigo-600"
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
      );
    case "DEVICE":
    default:
      return (
        <svg className="h-5 w-5 text-[#0065BD]" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
          <rect x="2" y="3" width="20" height="14" rx="2" />
          <line x1="8" y1="21" x2="16" y2="21" />
          <line x1="12" y1="17" x2="12" y2="21" />
        </svg>
      );
  }
}

function formatRelativeTime(dateString) {
  if (!dateString) return "Recently";
  const date = new Date(dateString);
  const now = new Date();
  const diffSec = Math.floor((now - date) / 1000);

  if (diffSec < 60) return "Just now";
  const diffMin = Math.floor(diffSec / 60);
  if (diffMin < 60) return `${diffMin}m ago`;
  const diffHours = Math.floor(diffMin / 60);
  if (diffHours < 24) return `${diffHours}h ago`;
  const diffDays = Math.floor(diffHours / 24);
  if (diffDays < 7) return `${diffDays}d ago`;

  return date.toLocaleDateString("en-GB", {
    day: "2-digit",
    month: "short",
    year: "numeric",
  });
}

export default function Notifications() {
  const [notifications, setNotifications] = useState([]);
  const [summary, setSummary] = useState({
    total: 0,
    unreadCount: 0,
    criticalCount: 0,
    highCount: 0,
    mediumCount: 0,
    lowCount: 0,
  });
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState(null);

  // Search state
  const [searchQuery, setSearchQuery] = useState("");
  const [actionLoadingId, setActionLoadingId] = useState(null);
  const [feedbackToast, setFeedbackToast] = useState("");

  const showToast = (msg) => {
    setFeedbackToast(msg);
    setTimeout(() => setFeedbackToast(""), 3500);
  };

  // Fetch summary and notification items
  const loadData = useCallback(async (isBackground = false) => {
    if (!isBackground) {
      setLoading(true);
      setError(null);
    } else {
      setRefreshing(true);
    }

    try {
      const [summaryRes, notifRes] = await Promise.all([
        notificationService.getSummary(),
        notificationService.getNotifications({
          page: 0,
          size: 50,
          search: searchQuery.trim() || undefined,
        }),
      ]);

      if (summaryRes) setSummary(summaryRes);
      if (notifRes?.content) {
        setNotifications(notifRes.content);
      }
    } catch (err) {
      console.error("Failed to fetch notifications:", err);
      if (!isBackground) {
        setError("We couldn't load your notifications right now.");
      }
    } finally {
      setLoading(false);
      setRefreshing(false);
    }
  }, [searchQuery]);

  useEffect(() => {
    loadData(false);
  }, [loadData]);

  // 30-Second Active-Tab Auto-Refresh
  useAutoRefresh(
    useCallback(
      (isBackground) => {
        loadData(isBackground);
      },
      [loadData]
    ),
    30000
  );

  // Mark single notification as read
  const handleMarkAsRead = async (id, e) => {
    e?.stopPropagation();
    setActionLoadingId(id);
    try {
      await notificationService.markAsRead(id);
      setNotifications((prev) =>
        prev.map((n) => (n.notificationId === id ? { ...n, isRead: true, status: "READ" } : n))
      );
      setSummary((prev) => ({
        ...prev,
        unreadCount: Math.max(0, prev.unreadCount - 1),
      }));
      showToast("Notification marked as read.");
    } catch (err) {
      showToast(err.message || "Failed to update notification status.");
    } finally {
      setActionLoadingId(null);
    }
  };

  // Mark all as read
  const handleMarkAllAsRead = async () => {
    setRefreshing(true);
    try {
      await notificationService.markAllAsRead();
      setNotifications((prev) => prev.map((n) => ({ ...n, isRead: true, status: "READ" })));
      setSummary((prev) => ({ ...prev, unreadCount: 0 }));
      showToast("All notifications marked as read.");
    } catch (err) {
      showToast(err.message || "Failed to mark all as read.");
    } finally {
      setRefreshing(false);
    }
  };

  // Dismiss / delete notification
  const handleDeleteNotification = async (id, e) => {
    e?.stopPropagation();
    setActionLoadingId(id);
    try {
      await notificationService.deleteNotification(id);
      setNotifications((prev) => prev.filter((n) => n.notificationId !== id));
      setSummary((prev) => ({
        ...prev,
        total: Math.max(0, prev.total - 1),
      }));
      showToast("Notification dismissed.");
    } catch (err) {
      showToast(err.message || "Failed to dismiss notification.");
    } finally {
      setActionLoadingId(null);
    }
  };

  // Sync now
  const handleSync = async () => {
    setRefreshing(true);
    try {
      await notificationService.syncNotifications();
      await loadData(false);
      showToast("Alerts updated successfully.");
    } catch (err) {
      showToast("Unable to refresh alerts. Please try again.");
      setRefreshing(false);
    }
  };

  // Standard metric cards matching LicenseMetricCards / AccessoriesMetricCards / DashboardMetricCards
  const metricCards = useMemo(() => {
    return [
      {
        id: "total",
        title: "Total Alerts",
        value: loading ? "—" : (summary?.total ?? 0),
        caption: "Logged system events",
        icon: BellIcon,
        iconColor: "#0065BD",
        iconBg: "#EBF3FB",
      },
      {
        id: "unread",
        title: "Unread Notices",
        value: loading ? "—" : (summary?.unreadCount ?? 0),
        caption: "Awaiting acknowledgement",
        icon: CheckCircleIcon,
        iconColor: "#4CAF50",
        iconBg: "#E8F8F2",
      },
      {
        id: "critical",
        title: "Critical Risks",
        value: loading ? "—" : (summary?.criticalCount ?? 0),
        caption: "Immediate action required",
        icon: AlertTriangleIcon,
        iconColor: "#EF4444",
        iconBg: "#FEE2E2",
      },
      {
        id: "high",
        title: "High Priority",
        value: loading ? "—" : (summary?.highCount ?? 0),
        caption: "Hardware & expiry alerts",
        icon: ClockAlertIcon,
        iconColor: "#F59E0B",
        iconBg: "#FEF3C7",
      },
    ];
  }, [summary, loading]);

  return (
    <div className="space-y-6 text-[#1C252E] pb-10">
      {/* Toast Notification */}
      {feedbackToast && (
        <div className="fixed bottom-6 right-6 z-50 flex items-center gap-2 rounded-xl bg-[#1C252E] text-white px-4 py-3 shadow-xl border border-white/10 text-xs font-semibold animate-in fade-in slide-in-from-bottom-3 duration-200">
          <svg className="h-4 w-4 text-[#4CAF50]" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.5">
            <polyline points="20 6 9 17 4 12" />
          </svg>
          <span>{feedbackToast}</span>
        </div>
      )}

      {/* Page Header matching other pages */}
      <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
        <div>
          <div className="flex items-center gap-2">
            <h1 className="text-2xl font-bold tracking-tight text-[#1C252E] sm:text-3xl">
              Notifications & Security
            </h1>
            {refreshing && (
              <span className="inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full text-[10px] font-semibold bg-emerald-50 text-emerald-700 border border-emerald-200">
                <span className="h-2 w-2 rounded-full bg-emerald-600 animate-pulse" />
                Syncing...
              </span>
            )}
          </div>
          <p className="mt-1 text-xs font-medium text-[#637381] sm:text-sm">
            Automated security detection, hardware metrics alerts, and license compliance monitoring.
          </p>
        </div>

        {/* Global Action Buttons */}
        <div className="flex items-center gap-2.5">
          <Button
            variant="outline"
            size="md"
            onClick={handleSync}
            disabled={refreshing}
            icon={<RotateCcwIcon className={`h-4 w-4 ${refreshing ? "animate-spin" : ""}`} />}
          >
            Sync Alerts
          </Button>

          {summary.unreadCount > 0 && (
            <Button
              variant="primary"
              size="md"
              onClick={handleMarkAllAsRead}
              disabled={refreshing}
              icon={
                <svg className="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
                  <polyline points="20 6 9 17 4 12" />
                </svg>
              }
            >
              Mark All as Read
            </Button>
          )}
        </div>
      </div>

      {/* Reusable MetricCards component matching other pages */}
      <MetricCards items={metricCards} columns={4} loading={loading} />

      {/* Standard Search Bar Card matching AccessoryTable / EmployeeFilters / LicenseFilters */}
      <div className="rounded-2xl border border-[#E5E7EB] bg-white p-4 shadow-sm">
        <div className="flex flex-col gap-3">
          <div className="w-full">
            <SearchBar
              value={searchQuery}
              onChange={setSearchQuery}
              placeholder="Search notifications by title, asset tag, employee, or message..."
              variant="long"
            />
          </div>
        </div>
      </div>

      {/* Notifications List Card */}
      <div className="overflow-hidden rounded-2xl border border-[#E5E7EB] bg-white shadow-sm">
        {loading ? (
          <div className="divide-y divide-[#EBF0EE]">
            {Array.from({ length: 5 }).map((_, i) => (
              <div
                key={`notif-skeleton-${i}`}
                className="flex items-start gap-4 p-5 animate-pulse bg-white"
              >
                <div className="h-11 w-11 shrink-0 rounded-2xl bg-slate-100" />
                <div className="min-w-0 flex-1 space-y-2.5">
                  <div className="flex items-center gap-2">
                    <div className="h-4 w-16 rounded bg-slate-100" />
                    <div className="h-4 w-20 rounded bg-slate-100" />
                    <div className="h-4 w-24 rounded bg-slate-100" />
                  </div>
                  <div className="h-4 w-2/3 rounded bg-slate-100" />
                  <div className="h-3 w-5/6 rounded bg-slate-100" />
                </div>
                <div className="h-8 w-24 shrink-0 rounded-lg bg-slate-100" />
              </div>
            ))}
          </div>
        ) : error ? (
          <div className="p-8">
            <ErrorState
              title="Unable to load notifications"
              message={error}
              onRetry={() => loadData(false)}
            />
          </div>
        ) : notifications.length === 0 ? (
          <div className="flex flex-col items-center justify-center p-16 text-center">
            <div className="flex h-16 w-16 items-center justify-center rounded-full bg-[#EBF3FB] text-[#1C252E] mb-3">
              <svg className="h-8 w-8" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75">
                <path d="M18 8A6 6 0 0 0 6 8c0 7-3 9-3 9h18s-3-2-3-9" />
                <path d="M13.73 21a2 2 0 0 1-3.46 0" />
              </svg>
            </div>
            <h3 className="text-base font-bold text-[#1C252E]">
              {searchQuery ? "No matching notifications" : "You're all caught up!"}
            </h3>
            <p className="text-sm text-[#637381] mt-1 max-w-sm">
              {searchQuery
                ? `We couldn't find any notifications matching "${searchQuery}".`
                : "There are no new alerts right now. Everything is running smoothly."}
            </p>
          </div>
        ) : (
          <div className="divide-y divide-[#EBF0EE]">
            {notifications.map((item) => {
              const badge = getSeverityBadge(item.severity);
              const isUnread = !item.isRead;
              const isOperating = actionLoadingId === item.notificationId;

              return (
                <div
                  key={item.notificationId}
                  className={`flex flex-col sm:flex-row sm:items-start justify-between gap-4 p-5 transition-colors ${
                    isUnread
                      ? "bg-[#FAFAFA] border-l-4 border-l-[#0065BD]"
                      : "bg-white hover:bg-[#FAFAFA]"
                  }`}
                >
                  {/* Left: Icon, Details, Badges */}
                  <div className="flex items-start gap-3.5 min-w-0 flex-1">
                    {/* Category Type Icon Box */}
                    <div className="flex h-11 w-11 shrink-0 items-center justify-center rounded-2xl bg-white border border-[#E5E7EB] shadow-2xs">
                      {getTypeIcon(item.notificationType)}
                    </div>

                    <div className="min-w-0 flex-1">
                      {/* Top Bar: Title & Badges */}
                      <div className="flex flex-wrap items-center gap-2 mb-1.5">
                        <span
                          className={`inline-flex items-center gap-1 rounded-md px-2.5 py-0.5 text-[10px] font-bold border ${badge.bg}`}
                        >
                          <span className={`h-1.5 w-1.5 rounded-full ${badge.dot}`}></span>
                          {badge.label}
                        </span>

                        <span className="rounded-md bg-[#F1F5F9] px-2.5 py-0.5 text-[10px] font-bold text-[#1E293B]">
                          {item.notificationType || "SYSTEM"}
                        </span>

                        {item.deviceAssetTag && (
                          <span className="rounded-md bg-[#EBF3FB] text-[#0065BD] border border-[#BBDEFB] px-2.5 py-0.5 font-mono text-[10px] font-bold">
                            {item.deviceAssetTag}
                          </span>
                        )}

                        <span className="text-xs font-medium text-[#637381] ml-auto">
                          {formatRelativeTime(item.createdAt)}
                        </span>
                      </div>

                      {/* Notification Title */}
                      <h4
                        className={`text-sm leading-snug ${
                          isUnread ? "font-bold text-[#1C252E]" : "font-semibold text-[#334155]"
                        }`}
                      >
                        {item.title}
                      </h4>

                      {/* Notification Message */}
                      <p className="mt-1 text-xs text-[#637381] leading-relaxed">
                        {item.message}
                      </p>

                      {/* Metadata footer */}
                      {(item.deviceName || item.userName) && (
                        <div className="mt-2.5 flex items-center gap-3 text-xs text-[#637381]">
                          {item.deviceName && (
                            <span className="truncate">
                              Asset: <strong className="font-semibold text-[#1C252E]">{item.deviceName}</strong>
                            </span>
                          )}
                          {item.userName && (
                            <span className="truncate">
                              Assigned to: <strong className="font-semibold text-[#1C252E]">{item.userName}</strong>
                            </span>
                          )}
                        </div>
                      )}
                    </div>
                  </div>

                  {/* Right: Actions */}
                  <div className="flex items-center gap-1.5 shrink-0 self-end sm:self-center">
                    {isUnread && (
                      <button
                        type="button"
                        onClick={(e) => handleMarkAsRead(item.notificationId, e)}
                        disabled={isOperating}
                        className="inline-flex items-center gap-1.5 rounded-lg border border-[#E5E7EB] bg-white px-3 py-1.5 text-xs font-bold text-[#0065BD] hover:bg-[#EBF3FB] hover:border-[#BBDEFB] transition-colors cursor-pointer disabled:opacity-50 shadow-2xs"
                        title="Mark as read"
                      >
                        <svg className="h-3.5 w-3.5" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.5">
                          <polyline points="20 6 9 17 4 12" />
                        </svg>
                        <span>Mark read</span>
                      </button>
                    )}

                    <button
                      type="button"
                      onClick={(e) => handleDeleteNotification(item.notificationId, e)}
                      disabled={isOperating}
                      className="inline-flex items-center justify-center h-8 w-8 rounded-lg text-[#637381] hover:text-[#DC2626] hover:bg-rose-50 transition-colors cursor-pointer disabled:opacity-50"
                      title="Dismiss notification"
                    >
                      <TrashIcon className="h-4 w-4" />
                    </button>
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </div>
    </div>
  );
}
