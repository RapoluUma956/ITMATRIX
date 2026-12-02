import React from "react";
import {
  Dialog as ToolkitDialog,
  DialogTitle,
  DialogContent,
  DialogActions,
} from "eworldes-ui-toolkit-v1.1.0";

export default function Modal({
  isOpen = false,
  onClose,
  title,
  subtitle,
  children,
  footer,
  size = "md", // "sm" | "md" | "lg" | "xl" | "full"
  closeOnBackdrop = true,
  closeOnEscape = true,
  showCloseButton = true,
  className = "",
}) {
  const maxWidthMap = {
    sm: "xs",
    md: "sm",
    lg: "md",
    xl: "lg",
    full: "xl",
  };

  const handleClose = (e, reason) => {
    if (reason === "backdropClick" && !closeOnBackdrop) return;
    if (reason === "escapeKeyDown" && !closeOnEscape) return;
    onClose && onClose();
  };

  return (
    <ToolkitDialog
      open={isOpen}
      onClose={handleClose}
      onBackdropClick={() => {
        if (closeOnBackdrop && onClose) {
          onClose();
        }
      }}
      maxWidth={maxWidthMap[size] || "sm"}
      fullWidth
      PaperProps={{
        sx: {
          borderRadius: { xs: "12px", sm: "16px" },
          boxShadow:
            "0 20px 25px -5px rgba(0, 0, 0, 0.1), 0 8px 10px -6px rgba(0, 0, 0, 0.1)",
          border: "1px solid #E5E7EB",
          overflow: "hidden",
          m: { xs: 1.5, sm: 2 },
          maxWidth: { xs: "calc(100vw - 24px)", sm: undefined },
          maxHeight: "calc(100vh - 32px)",
        },
        className,
      }}
    >
      {(title || showCloseButton) && (
        <DialogTitle
          sx={{
            m: 0,
            p: 2.5,
            display: "flex",
            alignItems: "flex-start",
            justifyContent: "space-between",
            borderBottom: "1px solid #F3F4F6",
            bgcolor: "#FAFAFA",
          }}
        >
          <div>
            {title && (
              <div
                style={{
                  fontSize: "1.125rem",
                  fontWeight: 700,
                  color: "#1C252E",
                }}
              >
                {title}
              </div>
            )}
            {subtitle && (
              <div
                style={{
                  fontSize: "0.75rem",
                  color: "#637381",
                  marginTop: "2px",
                }}
              >
                {subtitle}
              </div>
            )}
          </div>
          {showCloseButton && (
            <button
              type="button"
              aria-label="Close dialog"
              onClick={(e) => {
                e.stopPropagation();
                onClose && onClose();
              }}
              className="flex h-8 w-8 items-center justify-center rounded-lg text-[#9CA3AF] transition-colors hover:bg-gray-200/60 hover:text-[#1C252E] focus:outline-none cursor-pointer"
            >
              <svg
                className="h-5 w-5"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                strokeWidth="2"
              >
                <line x1="18" y1="6" x2="6" y2="18" />
                <line x1="6" y1="6" x2="18" y2="18" />
              </svg>
            </button>
          )}
        </DialogTitle>
      )}

      <DialogContent sx={{ p: { xs: 2, sm: 3 }, pt: { xs: "16px !important", sm: "20px !important" }, overflowY: "auto", maxHeight: "calc(85vh - 120px)" }}>
        {children}
      </DialogContent>

      {footer && (
        <DialogActions
          sx={{
            p: { xs: 2, sm: 2.5 },
            borderTop: "1px solid #F3F4F6",
            bgcolor: "#FAFAFA",
            gap: 1.5,
            flexWrap: "wrap",
          }}
        >
          {footer}
        </DialogActions>
      )}
    </ToolkitDialog>
  );
}
