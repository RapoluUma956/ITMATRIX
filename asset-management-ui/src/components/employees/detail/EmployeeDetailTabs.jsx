import React from "react";

export const TABS = [
  {
    id: "device",
    label: "Device Details",
    countKey: "device",
    icon: (
      <svg className="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
        <rect x="2" y="3" width="20" height="14" rx="2" />
        <line x1="8" y1="21" x2="16" y2="21" />
        <line x1="12" y1="17" x2="12" y2="21" />
      </svg>
    ),
  },
  {
    id: "accessories",
    label: "Accessories",
    countKey: "accessories",
    icon: (
      <svg className="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
        <path d="M21 16V8a2 2 0 0 0-1-1.73l-7-4a2 2 0 0 0-2 0l-7 4A2 2 0 0 0 3 8v8a2 2 0 0 0 1 1.73l7 4a2 2 0 0 0 2 0l7-4A2 2 0 0 0 21 16z" />
        <polyline points="3.27 6.96 12 12.01 20.73 6.96" />
        <line x1="12" y1="22.08" x2="12" y2="12" />
      </svg>
    ),
  },
  {
    id: "software",
    label: "Software",
    countKey: "softwares",
    icon: (
      <svg className="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
        <polyline points="16 18 22 12 16 6" />
        <polyline points="8 6 2 12 8 18" />
      </svg>
    ),
  },
  {
    id: "vulnerabilities",
    label: "Vulnerabilities",
    countKey: "vulnerabilities",
    icon: (
      <svg className="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
        <path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z" />
        <line x1="12" y1="8" x2="12" y2="12" />
        <line x1="12" y1="16" x2="12.01" y2="16" />
      </svg>
    ),
  },
  {
    id: "licences",
    label: "Licences",
    countKey: "licenses",
    icon: (
      <svg
        className="h-4 w-4"
        viewBox="0 0 16 16"
        fill="currentColor"
        data-filled="true"
        xmlns="http://www.w3.org/2000/svg"
        style={{ stroke: "none" }}
      >
        <g fillRule="evenodd" clipRule="evenodd">
          <path d="M9.16 3.657A2.236 2.236 0 0110.752 3a2.248 2.248 0 11-2.078 3.11l-.001-.002a2.243 2.243 0 01.489-2.451zm1.06 1.061a.737.737 0 01.815-.16.748.748 0 01-.284 1.44.748.748 0 01-.532-1.278l.001-.002z" />
          <path d="M10.354 0a5.68 5.68 0 00-4.906 2.846 5.68 5.68 0 00-.466 4.555L.22 12.162a.75.75 0 00-.22.53v2.558c0 .414.336.75.75.75h2.547a.75.75 0 00.53-.22l.655-.655a1.072 1.072 0 00.311-.784v-.64h.548c.31 0 .618-.123.843-.355l.008-.008c.204-.216.324-.498.33-.801v-.556h.676c.288 0 .566-.117.767-.327l.638-.637a5.664 5.664 0 004.55-.468 5.683 5.683 0 002.798-4.152v-.001a5.68 5.68 0 00-1.602-4.742A5.619 5.619 0 0010.354 0zm-.548 1.536a4.12 4.12 0 013.482 1.178 4.18 4.18 0 011.176 3.483 4.183 4.183 0 01-2.054 3.05 4.163 4.163 0 01-3.671.221.75.75 0 00-.143-.043l-.023-.005a.806.806 0 00-.714.219l-.842.842H5.973a.951.951 0 00-.95.951v.768h-.779a.951.951 0 00-.95.952v1.04l-.308.308H1.5v-1.497L6.355 8.15c.22-.22.311-.567.174-.888a4.178 4.178 0 01.221-3.67 4.18 4.18 0 013.053-2.054h.003z" />
        </g>
      </svg>
    ),
  },
];

export default function EmployeeDetailTabs({
  activeTab = "device",
  onTabChange,
  counts = {},
}) {
  return (
    <div className="border-b border-[#DCE5E1] bg-white rounded-2xl p-1.5 shadow-2xs max-w-full overflow-hidden">
      <nav className="flex items-center gap-1.5 overflow-x-auto max-w-full pb-0.5 sm:flex-wrap whitespace-nowrap" aria-label="Employee Tabs">
        {TABS.map((tab) => {
          const isActive = activeTab === tab.id;
          const count = counts[tab.countKey];

          return (
            <button
              key={tab.id}
              type="button"
              onClick={() => onTabChange(tab.id)}
              className={`group flex items-center gap-2.5 rounded-xl px-4 py-2.5 text-sm font-semibold transition-all duration-150 cursor-pointer ${
                isActive
                  ? "bg-[#1976D2] text-white shadow-sm ring-1 ring-[#1976D2]"
                  : "text-[#5C7370] hover:bg-[#F1F5F9] hover:text-[#03312E]"
              }`}
            >
              <span
                className={`transition-colors ${
                  isActive ? "text-white" : "text-[#64748B] group-hover:text-[#03312E]"
                }`}
              >
                {tab.icon}
              </span>

              <span>{tab.label}</span>

              {count !== undefined && (
                <span
                  className={`inline-flex items-center justify-center rounded-full px-2 py-0.5 text-xs font-bold font-mono transition-colors ${
                    isActive
                      ? "bg-white/20 text-white"
                      : tab.id === "vulnerabilities" && count > 0
                      ? "bg-rose-100 text-rose-700"
                      : "bg-[#EBF0EE] text-[#5C7370] group-hover:bg-[#DCE5E1]"
                  }`}
                >
                  {count}
                </span>
              )}
            </button>
          );
        })}
      </nav>
    </div>
  );
}
