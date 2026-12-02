import React from "react";
import { Card as ToolkitCard, CardHeader, CardContent } from "eworldes-ui-toolkit-v1.1.0";

export default function Card({
  children,
  title,
  subtitle,
  action,
  headerBorder = true,
  hoverable = false,
  className = "",
  bodyClassName = "",
  sx = {},
  ...props
}) {
  return (
    <ToolkitCard
      className={className}
      sx={{
        borderRadius: "12px",
        boxShadow: "0 1px 3px 0 rgba(0, 0, 0, 0.05), 0 1px 2px -1px rgba(0, 0, 0, 0.05)",
        border: "1px solid #E5E7EB",
        bgcolor: "#FFFFFF",
        transition: hoverable ? "all 0.2s ease" : undefined,
        "&:hover": hoverable
          ? { transform: "translateY(-2px)", boxShadow: "0 4px 6px -1px rgba(0, 0, 0, 0.1)" }
          : undefined,
        ...sx,
      }}
      {...props}
    >
      {(title || subtitle || action) && (
        <CardHeader
          title={title}
          subheader={subtitle}
          action={action}
          sx={{
            px: 3,
            py: 2,
            borderBottom: headerBorder ? "1px solid #F3F4F6" : "none",
            "& .MuiCardHeader-title": {
              fontSize: "1rem",
              fontWeight: 700,
              color: "#1C252E",
            },
            "& .MuiCardHeader-subheader": {
              fontSize: "0.75rem",
              color: "#637381",
              mt: 0.5,
            },
          }}
        />
      )}
      <CardContent
        className={bodyClassName}
        sx={{
          p: 3,
          "&:last-child": { pb: 3 },
        }}
      >
        {children}
      </CardContent>
    </ToolkitCard>
  );
}