import React from "react";
import {
  Select as ToolkitSelect,
  MenuItem,
  FormControl,
  InputLabel,
  FormHelperText,
} from "eworldes-ui-toolkit-v1.1.0";

/**
 * Standard Dropdown component backed by eWorld UI Toolkit Select
 */
export default function Dropdown({
  label,
  value,
  onChange,
  options = [],
  placeholder = "Select...",
  placeholderValue = "ALL",
  size = "md",
  disabled = false,
  error,
  className = "",
  id,
  name,
  ...props
}) {
  const formattedOptions = options.map((opt) => {
    if (typeof opt === "object" && opt !== null) {
      return {
        value: opt.value ?? opt.id,
        label: opt.label ?? opt.name ?? opt.value,
      };
    }
    return { value: opt, label: String(opt) };
  });

  const labelId = (label && (id || name)) ? `${id || name}-label` : undefined;

  return (
    <FormControl
      fullWidth
      size={size === "sm" ? "small" : "medium"}
      error={Boolean(error)}
      disabled={disabled}
      className={className}
      sx={{
        "& .MuiOutlinedInput-root": {
          borderRadius: "10px",
          bgcolor: "#FFFFFF",
          "& fieldset": { borderColor: "#E5E7EB" },
          "&:hover fieldset": { borderColor: "#0065BD" },
          "&.Mui-focused fieldset": { borderColor: "#0065BD" },
        },
      }}
    >
      {label && <InputLabel id={labelId}>{label}</InputLabel>}
      <ToolkitSelect
        labelId={labelId}
        id={id || name}
        name={name}
        value={value ?? ""}
        label={label}
        onChange={(e) => onChange && onChange(e.target.value, e)}
        {...props}
      >
        {placeholder && (
          <MenuItem value={placeholderValue}>
            <em>{placeholder}</em>
          </MenuItem>
        )}
        {formattedOptions.map((opt) => (
          <MenuItem key={opt.value} value={opt.value}>
            {opt.label}
          </MenuItem>
        ))}
      </ToolkitSelect>
      {error && typeof error === "string" && (
        <FormHelperText>{error}</FormHelperText>
      )}
    </FormControl>
  );
}
