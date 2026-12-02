import React from "react";
import {
  Alert as ToolkitAlert,
  Card as ToolkitCard,
  CardContent,
  Typography,
} from "eworldes-ui-toolkit-v1.1.0";
import Button from "./Button";

/**
 * Standard ErrorState component backed by eWorld UI Toolkit Alert & Card
 */
export default function ErrorState({
  title = "Something went wrong",
  message = "We couldn't load this information right now. Please check your connection and try again.",
  onRetry,
  retryLabel = "Try Again",
  action,
  variant = "card", // "card" | "banner" | "page"
  className = "",
}) {
  if (variant === "banner") {
    return (
      <ToolkitAlert
        severity="error"
        action={
          action ? (
            action
          ) : onRetry ? (
            <Button variant="outline" size="sm" onClick={onRetry}>
              {retryLabel}
            </Button>
          ) : null
        }
        sx={{ borderRadius: "12px", width: "100%" }}
        className={className}
      >
        {title && <div style={{ fontWeight: 700 }}>{title}</div>}
        <div>{message}</div>
      </ToolkitAlert>
    );
  }

  // Card or Page centered variant
  const isPage = variant === "page";

  return (
    <ToolkitCard
      role="alert"
      className={className}
      sx={{
        borderRadius: "16px",
        border: "1px solid #FEE2E2",
        bgcolor: "#FEF2F2",
        boxShadow: "none",
        minHeight: isPage ? 400 : undefined,
        display: "flex",
        alignItems: "center",
        justifyContent: "center",
      }}
    >
      <CardContent sx={{ textAlign: "center", p: { xs: 4, sm: 6 } }}>
        <div className="mx-auto mb-3 flex h-14 w-14 items-center justify-center rounded-2xl bg-red-100 text-red-600 shadow-2xs">
          <svg
            className="h-7 w-7"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            strokeWidth="2"
            strokeLinecap="round"
            strokeLinejoin="round"
          >
            <circle cx="12" cy="12" r="10" />
            <line x1="12" y1="8" x2="12" y2="12" />
            <line x1="12" y1="16" x2="12.01" y2="16" />
          </svg>
        </div>

        <Typography variant="h6" sx={{ fontWeight: 700, color: "#1C252E" }}>
          {title}
        </Typography>

        {message && (
          <Typography
            variant="body2"
            sx={{ mt: 1, color: "#637381", maxWidth: 420, mx: "auto" }}
          >
            {message}
          </Typography>
        )}

        <div className="mt-5 flex items-center justify-center gap-3">
          {action ? (
            action
          ) : onRetry ? (
            <Button variant="primary" size="sm" onClick={onRetry}>
              {retryLabel}
            </Button>
          ) : null}
        </div>
      </CardContent>
    </ToolkitCard>
  );
}
