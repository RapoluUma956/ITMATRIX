import { Outlet, useLocation, useNavigate } from "react-router-dom";
import { useState, useEffect, useCallback, useMemo } from "react";
import { createTheme } from "@mui/material/styles";

import {
  AppLayout as ToolkitAppLayout,
  AppLayoutProvider,
  themes,
} from "eworldes-ui-toolkit-v1.1.0";

import navigation from "./navigation.jsx";
import AppHeader from "./AppHeader.jsx";
import { usePermission } from "../../hooks/usePermission";

// App Logo Icon
const AppLogo = () => (
  <img src="/ITMATRIX_logo.png" alt="ITMATRIX Logo" className="h-8 w-auto max-w-[120px] object-contain" />
);

const toolkitAppTheme = createTheme(themes?.light || {}, {
  palette: {
    mode: "light",
    primary: {
      main: "#0065BD",
      light: "#005AA3",
      dark: "#005494",
      contrastText: "#FFFFFF",
    },
    secondary: {
      main: "#E0E0E0",
      light: "#DBDBDB",
      dark: "#939393",
      contrastText: "#1C252E",
    },
    error: {
      main: "#C62828",
      light: "#E57373",
      dark: "#B71C1C",
      contrastText: "#FFFFFF",
    },
    warning: {
      main: "#FF9800",
      light: "#FFB74D",
      dark: "#F57C00",
      contrastText: "#1C252E",
    },
    success: {
      main: "#4CAF50",
      light: "#81C784",
      dark: "#388E3C",
      contrastText: "#FFFFFF",
    },
    background: {
      default: "#FAFAFA",
      paper: "#FFFFFF",
    },
    text: {
      primary: "#1C252E",
      secondary: "#637381",
    },
    divider: "#E5E7EB",
  },
  typography: {
    fontFamily: '"Manrope", "Segoe UI", system-ui, -apple-system, sans-serif',
    button: {
      textTransform: "none",
      fontWeight: 600,
    },
  },
  shape: {
    borderRadius: 8,
  },
  components: {
    MuiAppBar: {
      styleOverrides: {
        root: {
          backgroundColor: "#FFFFFF !important",
          color: "#1C252E !important",
          boxShadow: "none !important",
          borderBottom: "1px solid #E5E7EB !important",
        },
      },
    },
    MuiDrawer: {
      styleOverrides: {
        paper: {
          backgroundColor: "#FFFFFF",
          borderRight: "1px solid #E5E7EB",
        },
      },
    },
    MuiListItemButton: {
      styleOverrides: {
        root: {
          borderRadius: 8,
          margin: "4px 8px",
          padding: "8px 12px",
          color: "#1C252E",
          "&:hover": {
            backgroundColor: "#EBF3FB",
          },
          "&.Mui-selected": {
            backgroundColor: "#0065BD !important",
            color: "#FFFFFF !important",
            "& .MuiTypography-root": {
              color: "#FFFFFF !important",
              fontWeight: 700,
            },
            "& .MuiListItemIcon-root": {
              color: "#FFFFFF !important",
            },
            "& .MuiListItemIcon-root svg": {
              color: "#FFFFFF !important",
              stroke: "#FFFFFF",
            },
            "&:hover": {
              backgroundColor: "#005494 !important",
            },
          },
        },
      },
    },
  },
});

export default function AppLayout() {
  const location = useLocation();
  const navigate = useNavigate();
  const { canRead } = usePermission();

  // Filter navigation items dynamically based on RBAC permissions
  const filteredNavigation = useMemo(() => {
    return navigation.filter((item) => {
      if (!item.permissionCode) return true;
      return canRead(item.permissionCode);
    });
  }, [canRead]);

  // Persist sidebar collapsed state across page reloads
  const [initialSidebarCollapsed] = useState(() => {
    return localStorage.getItem("asset_management_sidebar_collapsed") === "true";
  });

  // Intercept sidebar link clicks so React Router performs client-side SPA navigation without full page reload
  useEffect(() => {
    const handleNavClick = (e) => {
      const anchor = e.target.closest(".MuiDrawer-paper a[href]");
      if (anchor) {
        const href = anchor.getAttribute("href");
        if (href && href.startsWith("/") && !href.startsWith("//")) {
          e.preventDefault();
          navigate(href);
        }
      }
    };
    document.addEventListener("click", handleNavClick);
    return () => document.removeEventListener("click", handleNavClick);
  }, [navigate]);

  // Keep localStorage in sync whenever the hamburger toggle button is clicked
  const handleToggle = useCallback(() => {
    const btn = document.querySelector('button[aria-label*="navigation menu"]');
    const label = btn?.getAttribute("aria-label") || "";
    if (label.includes("Collapse")) {
      localStorage.setItem("asset_management_sidebar_collapsed", "true");
    } else if (label.includes("Expand")) {
      localStorage.setItem("asset_management_sidebar_collapsed", "false");
    }

    setTimeout(() => {
      const drawers = document.querySelectorAll(".MuiDrawer-paper");
      const visibleDrawer = Array.from(drawers).find((d) => d.offsetWidth > 0);
      if (visibleDrawer) {
        const isCollapsed = visibleDrawer.offsetWidth <= 100;
        localStorage.setItem("asset_management_sidebar_collapsed", String(isCollapsed));
      }
    }, 350);
  }, []);

  const router = {
    pathname: location.pathname,
    searchParams: new URLSearchParams(location.search),
    navigate: (url) => navigate(url),
  };

  const branding = {
    appTitle: "ITMATRIX",
    appLogo: <AppLogo />,
    appHomeUrl: "/dashboard",
  };

  return (
    <AppLayoutProvider
      theme={toolkitAppTheme}
      navigation={filteredNavigation}
      router={router}
      branding={branding}
    >
      <ToolkitAppLayout
        defaultSidebarCollapsed={initialSidebarCollapsed}
        navExpandedToggleHandler={handleToggle}
        sidebarExpandedWidth={260}
        toolbarView={<AppHeader />}
      >
        <div className="app-content-background min-h-screen p-3 sm:p-4 md:p-6 w-full max-w-full min-w-0 overflow-x-hidden">
          <Outlet />
        </div>
      </ToolkitAppLayout>
    </AppLayoutProvider>
  );
}
