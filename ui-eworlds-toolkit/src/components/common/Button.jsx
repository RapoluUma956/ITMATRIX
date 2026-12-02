import React from "react";
import { Button as ToolkitButton, CircularProgress } from "eworldes-ui-toolkit-v1.1.0";

export default function Button({
  children,
  variant = "primary",
  size = "md",
  icon = null,
  iconPosition = "left",
  isLoading = false,
  disabled = false,
  className = "",
  type = "button",
  onClick,
  sx = {},
  ...props
}) {
  let muiVariant = "contained";
  let muiColor = "primary";

  if (variant === "primary") {
    muiVariant = "contained";
    muiColor = "primary";
  } else if (variant === "secondary") {
    muiVariant = "outlined";
    muiColor = "primary";
  } else if (variant === "outline") {
    muiVariant = "outlined";
    muiColor = "inherit";
  } else if (variant === "ghost") {
    muiVariant = "text";
    muiColor = "inherit";
  } else if (variant === "danger") {
    muiVariant = "contained";
    muiColor = "error";
  } else if (variant === "success") {
    muiVariant = "contained";
    muiColor = "success";
  } else if (["contained", "outlined", "text"].includes(variant)) {
    muiVariant = variant;
  }

  const muiSize = size === "sm" ? "small" : size === "lg" ? "large" : "medium";

  const startIcon = isLoading ? (
    <CircularProgress size={16} color="inherit" />
  ) : icon && iconPosition === "left" ? (
    icon
  ) : undefined;

  const endIcon = !isLoading && icon && iconPosition === "right" ? icon : undefined;

  return (
    <ToolkitButton
      type={type}
      variant={muiVariant}
      color={muiColor}
      size={muiSize}
      disabled={disabled || isLoading}
      onClick={onClick}
      startIcon={startIcon}
      endIcon={endIcon}
      className={className}
      sx={{
        textTransform: "none",
        fontWeight: 600,
        borderRadius: "8px",
        ...sx,
      }}
      {...props}
    >
      {children}
    </ToolkitButton>
  );
}
