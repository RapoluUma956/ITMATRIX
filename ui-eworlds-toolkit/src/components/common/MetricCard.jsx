import React from "react";
import {
  Card as ToolkitCard,
  CardContent,
  Typography,
} from "eworldes-ui-toolkit-v1.1.0";

/**
 * Standard MetricCard component backed by eWorld UI Toolkit Card & Typography
 */
export function MetricCard({
  title,
  value,
  caption,
  icon: IconComponent,
  iconColor = "#0065BD",
  iconBg = "#EBF3FB",
  trend,
  onClick,
  className = "",
  loading = false,
}) {
  if (loading) {
    return (
      <ToolkitCard
        className={`animate-pulse ${className}`}
        sx={{
          borderRadius: "12px",
          border: "1px solid #E5E7EB",
          boxShadow: "none",
          bgcolor: "#FFFFFF",
        }}
      >
        <CardContent sx={{ display: "flex", alignItems: "center", gap: 2, p: 2.5 }}>
          <div className="h-12 w-12 shrink-0 rounded-xl bg-slate-100" />
          <div className="flex-1 min-w-0 space-y-2">
            <div className="h-3 w-20 rounded bg-slate-100" />
            <div className="h-7 w-14 rounded bg-slate-100" />
            <div className="h-3 w-28 rounded bg-slate-100" />
          </div>
        </CardContent>
      </ToolkitCard>
    );
  }

  const isClickable = Boolean(onClick);

  return (
    <ToolkitCard
      onClick={onClick}
      className={className}
      sx={{
        borderRadius: "12px",
        border: "1px solid #E5E7EB",
        boxShadow: "0 1px 3px 0 rgba(0, 0, 0, 0.05)",
        bgcolor: "#FFFFFF",
        cursor: isClickable ? "pointer" : "default",
        transition: "all 0.2s ease",
        "&:hover": isClickable
          ? { transform: "translateY(-2px)", boxShadow: "0 4px 6px -1px rgba(0, 0, 0, 0.1)" }
          : undefined,
      }}
    >
      <CardContent sx={{ display: "flex", alignItems: "center", gap: 2, p: 2.5, "&:last-child": { pb: 2.5 } }}>
        {IconComponent && (
          <div
            className="flex h-12 w-12 shrink-0 items-center justify-center rounded-xl transition-transform hover:scale-105"
            style={{ backgroundColor: iconBg }}
          >
            {typeof IconComponent === "function" ? (
              <IconComponent color={iconColor} className="h-6 w-6" />
            ) : (
              IconComponent
            )}
          </div>
        )}

        <div className="flex-1 min-w-0">
          <Typography
            variant="caption"
            sx={{
              fontWeight: 600,
              textTransform: "uppercase",
              letterSpacing: 0.5,
              color: "#637381",
              display: "block",
            }}
            noWrap
          >
            {title}
          </Typography>
          <div className="mt-0.5 flex items-baseline gap-2">
            <Typography variant="h5" sx={{ fontWeight: 800, color: "#1C252E" }}>
              {value}
            </Typography>
            {trend && (
              <span
                className={`text-xs font-bold ${
                  trend.isPositive ? "text-emerald-600" : "text-rose-600"
                }`}
              >
                {trend.value}
              </span>
            )}
          </div>
          {caption && (
            <Typography variant="caption" sx={{ color: "#637381", display: "block", mt: 0.25 }} noWrap>
              {caption}
            </Typography>
          )}
        </div>
      </CardContent>
    </ToolkitCard>
  );
}

export default function MetricCards({
  items = [],
  children,
  columns = 4,
  className = "",
  loading = false,
}) {
  const colStyles = {
    2: "sm:grid-cols-2",
    3: "sm:grid-cols-2 lg:grid-cols-3",
    4: "sm:grid-cols-2 lg:grid-cols-4",
    5: "sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-5",
  };

  const count = items.length || columns || 4;

  if (loading) {
    return (
      <section
        aria-label="Metrics loading"
        className={`grid grid-cols-1 gap-4 ${colStyles[count] || colStyles[4]} ${className}`}
      >
        {Array.from({ length: count }).map((_, idx) => (
          <MetricCard key={`skeleton-${idx}`} loading={true} />
        ))}
      </section>
    );
  }

  return (
    <section
      aria-label="Metrics summary"
      className={`grid grid-cols-1 gap-4 ${colStyles[count] || colStyles[4]} ${className}`}
    >
      {items.length > 0
        ? items.map((item, idx) => (
            <MetricCard key={item.title || idx} {...item} />
          ))
        : children}
    </section>
  );
}
