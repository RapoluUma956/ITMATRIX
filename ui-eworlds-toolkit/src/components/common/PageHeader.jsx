import React from "react";
import { Breadcrumbs as ToolkitBreadcrumbs, Typography } from "eworldes-ui-toolkit-v1.1.0";

/**
 * Standard PageHeader component backed by eWorld UI Toolkit Breadcrumbs & Typography
 */
export default function PageHeader({
  title,
  subtitle,
  actions = null,
  breadcrumbs = null,
  badge = null,
  className = "",
}) {
  return (
    <header className={`space-y-2 mb-6 ${className}`}>
      {/* Breadcrumbs */}
      {breadcrumbs && breadcrumbs.length > 0 && (
        <ToolkitBreadcrumbs aria-label="breadcrumb" sx={{ fontSize: "0.75rem", mb: 1 }}>
          {breadcrumbs.map((crumb, idx) => {
            const isLast = idx === breadcrumbs.length - 1;
            return isLast ? (
              <Typography key={crumb.label || idx} sx={{ fontSize: "0.75rem", fontWeight: 600, color: "#1C252E" }}>
                {crumb.label}
              </Typography>
            ) : (
              <button
                key={crumb.label || idx}
                type="button"
                onClick={crumb.onClick}
                className="hover:text-[#0065BD] cursor-pointer transition-colors text-xs text-[#637381]"
              >
                {crumb.label}
              </button>
            );
          })}
        </ToolkitBreadcrumbs>
      )}

      {/* Title & Actions */}
      <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
        <div className="space-y-1">
          <div className="flex items-center gap-3">
            <Typography variant="h4" component="h1" sx={{ fontWeight: 800, color: "#1C252E", fontSize: { xs: "1.5rem", sm: "1.75rem" } }}>
              {title}
            </Typography>
            {badge && <div>{badge}</div>}
          </div>
          {subtitle && (
            <Typography variant="body2" sx={{ color: "#637381", maxWidth: 700 }}>
              {subtitle}
            </Typography>
          )}
        </div>

        {actions && <div className="flex shrink-0 items-center gap-3">{actions}</div>}
      </div>
    </header>
  );
}
