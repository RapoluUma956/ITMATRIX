import React from "react";
import { Chip as ToolkitChip } from "eworldes-ui-toolkit-v1.1.0";

/**
 * Standard StatusBadge component backed by eWorld UI Toolkit Chip
 */
export default function StatusBadge({
  status = "Unknown",
  variant = "pill", // "dot" | "pill"
  className = "",
  customColors,
}) {
  const normalized = String(status || "").toLowerCase().trim();

  let color = "default";
  if (
    [
      "active",
      "healthy",
      "online",
      "resolved",
      "success",
      "available",
      "in stock",
      "assigned",
    ].includes(normalized)
  ) {
    color = "success";
  } else if (
    [
      "warning",
      "repair",
      "pending",
      "expiring",
      "expiring soon",
      "in repair",
    ].includes(normalized)
  ) {
    color = "warning";
  } else if (
    [
      "critical",
      "offline",
      "expired",
      "inactive",
      "high",
      "danger",
      "failed",
      "unassigned",
      "out of stock",
    ].includes(normalized)
  ) {
    color = "error";
  } else if (["info", "medium", "low"].includes(normalized)) {
    color = "primary";
  }

  return (
    <ToolkitChip
      label={status}
      size="small"
      color={color}
      variant={variant === "dot" ? "outlined" : "filled"}
      className={className}
      sx={{
        fontWeight: 600,
        fontSize: "0.75rem",
        height: "24px",
      }}
    />
  );
}
