import React from "react";
import {
  TextField as ToolkitTextField,
  InputAdornment,
  IconButton,
} from "eworldes-ui-toolkit-v1.1.0";

/**
 * Standard SearchBar component backed by eWorld UI Toolkit TextField
 */
export default function SearchBar({
  value = "",
  onChange,
  onClear,
  placeholder = "Search...",
  variant = "long",
  size = "md",
  className = "",
  autoFocus = false,
  disabled = false,
}) {
  const handleClear = () => {
    if (onClear) onClear();
    else if (onChange) onChange("");
  };

  const variantWidthStyles = {
    long: "w-full",
    short: "w-48 sm:w-60 focus-within:w-72 sm:focus-within:w-80 transition-all duration-200",
    responsive: "w-full md:w-80 lg:w-96",
  };

  return (
    <div
      className={`relative flex items-center ${
        variantWidthStyles[variant] || "w-full"
      } ${className}`}
    >
      <ToolkitTextField
        fullWidth
        size={size === "sm" ? "small" : "medium"}
        value={value}
        disabled={disabled}
        autoFocus={autoFocus}
        onChange={(e) => onChange && onChange(e.target.value, e)}
        placeholder={placeholder}
        InputProps={{
          startAdornment: (
            <InputAdornment position="start">
              <svg
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                strokeWidth="2"
                strokeLinecap="round"
                strokeLinejoin="round"
                style={{ width: 18, height: 18, color: "#637381" }}
              >
                <circle cx="11" cy="11" r="8" />
                <line x1="21" y1="21" x2="16.65" y2="16.65" />
              </svg>
            </InputAdornment>
          ),
          endAdornment:
            value && !disabled ? (
              <InputAdornment position="end">
                <IconButton
                  size="small"
                  onClick={handleClear}
                  edge="end"
                  aria-label="clear search"
                  sx={{ color: "#637381", "&:hover": { color: "#1C252E" } }}
                >
                  <svg
                    viewBox="0 0 24 24"
                    fill="none"
                    stroke="currentColor"
                    strokeWidth="2"
                    style={{ width: 14, height: 14 }}
                  >
                    <line x1="18" y1="6" x2="6" y2="18" />
                    <line x1="6" y1="6" x2="18" y2="18" />
                  </svg>
                </IconButton>
              </InputAdornment>
            ) : null,
          sx: {
            bgcolor: "#FFFFFF",
            borderRadius: "10px",
            fontSize: size === "sm" ? "0.75rem" : "0.875rem",
            "& fieldset": { borderColor: "#E5E7EB" },
            "&:hover fieldset": { borderColor: "#0065BD" },
            "&.Mui-focused fieldset": { borderColor: "#0065BD" },
          },
        }}
      />
    </div>
  );
}
