import React, { useState, useMemo } from "react";
import {
  Table as ToolkitTable,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  TableSortLabel,
  Paper,
} from "eworldes-ui-toolkit-v1.1.0";
import Pagination from "./Pagination";

function isEmptySortValue(val) {
  if (val === null || val === undefined) return true;
  if (typeof val === "string") {
    const trimmed = val.trim().toLowerCase();
    return trimmed === "" || trimmed === "—" || trimmed === "-" || trimmed === "n/a";
  }
  return typeof val === "number" && Number.isNaN(val);
}

/**
 * Helper to extract sortable value from row.
 */
function getSortValue(row, col) {
  let val =
    typeof col.sortValue === "function" ? col.sortValue(row) : row?.[col.key];
  if (isEmptySortValue(val)) return null;
  if (val instanceof Date) {
    const t = val.getTime();
    return Number.isNaN(t) ? null : t;
  }
  if (typeof val === "boolean") return val ? 1 : 0;
  if (typeof val === "string") return val.trim().toLowerCase();
  return val;
}

/**
 * Common Reusable DataTable Component backed by eWorld UI Toolkit Table Components
 */
export default function DataTable({
  columns = [],
  data = [],
  keyField = "id",
  pageSize = 10,
  currentPage: controlledPage,
  totalPages: controlledTotalPages,
  totalItems: controlledTotalItems,
  onPageChange: controlledOnPageChange,
  // Sorting props
  sortBy: controlledSortBy,
  sortDir: controlledSortDir,
  onSortChange: controlledOnSortChange,
  defaultSortBy = null,
  defaultSortDir = "asc",
  // Other props
  pagination = true,
  showSerialNo = false,
  serialNoHeader = "#",
  onRowClick,
  showRowArrow = false,
  emptyMessage = "No results found",
  emptySubtitle = "Try checking your spelling or search for something else.",
  emptyAction,
  loading = false,
  itemLabel = "records",
  minWidth = 650,
  className = "",
  renderExpandedRow,
  expandedRowKeys = {},
}) {
  // Internal pagination state for client-side pagination
  const [internalPage, setInternalPage] = useState(1);

  // Internal sort state for client-side sorting
  const [internalSortBy, setInternalSortBy] = useState(defaultSortBy);
  const [internalSortDir, setInternalSortDir] = useState(defaultSortDir);

  const isControlledSort =
    controlledSortBy !== undefined && controlledOnSortChange !== undefined;
  const currentSortBy = isControlledSort ? controlledSortBy : internalSortBy;
  const currentSortDir = isControlledSort ? controlledSortDir : internalSortDir;

  const handleHeaderClick = (col) => {
    const isSortable = col.sortable !== false && col.key !== "actions";
    if (!isSortable) return;

    let nextDir = "asc";
    if (currentSortBy === col.key) {
      if (currentSortDir === "asc") {
        nextDir = "desc";
      } else if (currentSortDir === "desc") {
        nextDir = "asc";
      }
    }

    if (isControlledSort) {
      controlledOnSortChange(col.key, nextDir);
    } else {
      setInternalSortBy(col.key);
      setInternalSortDir(nextDir);
      setInternalPage(1);
    }
  };

  // Determine whether pagination is controlled externally
  const isControlledPage =
    controlledPage !== undefined && controlledOnPageChange !== undefined;
  const currentPage = isControlledPage ? controlledPage : internalPage;

  // Client-side sort data if sorting internally
  const sortedData = useMemo(() => {
    if (isControlledSort || !currentSortBy) {
      return data;
    }
    const col = columns.find((c) => c.key === currentSortBy);
    if (!col) return data;

    const copy = [...data];
    copy.sort((a, b) => {
      const valA = getSortValue(a, col);
      const valB = getSortValue(b, col);

      if (valA === valB) return 0;
      if (valA === null) return 1;
      if (valB === null) return -1;

      if (typeof valA === "number" && typeof valB === "number") {
        return currentSortDir === "asc" ? valA - valB : valB - valA;
      }
      return currentSortDir === "asc"
        ? String(valA).localeCompare(String(valB), undefined, {
            numeric: true,
            sensitivity: "base",
          })
        : String(valB).localeCompare(String(valA), undefined, {
            numeric: true,
            sensitivity: "base",
          });
    });
    return copy;
  }, [data, currentSortBy, currentSortDir, columns, isControlledSort]);

  const totalItems =
    controlledTotalItems !== undefined
      ? controlledTotalItems
      : sortedData.length;
  const totalPages =
    controlledTotalPages !== undefined
      ? controlledTotalPages
      : Math.ceil(totalItems / pageSize) || 1;

  const handlePageChange = (newPage) => {
    if (isControlledPage) {
      controlledOnPageChange(newPage);
    } else {
      setInternalPage(newPage);
    }
  };

  // Slice data if uncontrolled client-side pagination
  const displayData = useMemo(() => {
    if (isControlledPage) {
      return sortedData;
    }
    const start = (currentPage - 1) * pageSize;
    return sortedData.slice(start, start + pageSize);
  }, [isControlledPage, sortedData, currentPage, pageSize]);

  const pageOffset = (currentPage - 1) * pageSize;
  const isClickable = Boolean(onRowClick);

  return (
    <Paper
      className={`w-full max-w-full overflow-hidden ${className}`}
      sx={{
        borderRadius: "12px",
        border: "1px solid #E5E7EB",
        boxShadow: "0 1px 3px 0 rgba(0, 0, 0, 0.05)",
        bgcolor: "#FFFFFF",
        width: "100%",
        maxWidth: "100%",
        minWidth: 0,
      }}
    >
      <TableContainer
        sx={{
          overflowX: "auto",
          width: "100%",
          maxWidth: "100%",
          WebkitOverflowScrolling: "touch",
        }}
      >
        <ToolkitTable sx={{ minWidth, width: "100%" }}>
        {/* Table Header */}
        <TableHead sx={{ bgcolor: "#FAFAFA" }}>
          <TableRow>
            {showSerialNo && (
              <TableCell
                align="center"
                sx={{
                  width: 56,
                  fontWeight: 700,
                  fontSize: "0.75rem",
                  textTransform: "uppercase",
                  color: "#637381",
                  borderColor: "#E5E7EB",
                  py: 1.75,
                  whiteSpace: "nowrap",
                }}
              >
                {serialNoHeader}
              </TableCell>
            )}

            {columns.map((col, idx) => {
              const isSortable =
                col.sortable !== false && col.key !== "actions";
              const isCurrentSort = currentSortBy === col.key;

              return (
                <TableCell
                  key={col.key || idx}
                  align={col.align || "left"}
                  className={col.headerClassName || ""}
                  sx={{
                    fontWeight: 700,
                    fontSize: "0.75rem",
                    textTransform: "uppercase",
                    color: "#637381",
                    borderColor: "#E5E7EB",
                    py: 1.75,
                    whiteSpace: "nowrap",
                    width: col.width || undefined,
                    minWidth: col.minWidth || undefined,
                  }}
                >
                  {isSortable ? (
                    <TableSortLabel
                      active={isCurrentSort}
                      direction={isCurrentSort ? currentSortDir : "asc"}
                      onClick={() => handleHeaderClick(col)}
                      sx={{
                        fontWeight: 700,
                        fontSize: "0.75rem",
                        textTransform: "uppercase",
                        whiteSpace: "nowrap",
                        color: "#637381 !important",
                        "&.Mui-active": { color: "#0065BD !important" },
                        "& .MuiTableSortLabel-icon": {
                          color: "#0065BD !important",
                        },
                      }}
                    >
                      {col.header}
                    </TableSortLabel>
                  ) : (
                    col.header
                  )}
                </TableCell>
              );
            })}

            {(showRowArrow || isClickable) && (
              <TableCell
                align="right"
                sx={{ width: 48, borderColor: "#E5E7EB", py: 1.75 }}
              >
                <span className="sr-only">Action</span>
              </TableCell>
            )}
          </TableRow>
        </TableHead>

        {/* Table Body */}
        <TableBody>
          {loading ? (
            // Skeleton Loader Rows
            Array.from({ length: pageSize }).map((_, rIdx) => (
              <TableRow key={`skeleton-${rIdx}`} className="animate-pulse">
                {showSerialNo && (
                  <TableCell align="center" sx={{ borderColor: "#F3F4F6", py: 2 }}>
                    <div className="mx-auto h-4 w-6 rounded bg-slate-100" />
                  </TableCell>
                )}
                {columns.map((col, cIdx) => (
                  <TableCell key={`skeleton-col-${cIdx}`} sx={{ borderColor: "#F3F4F6", py: 2 }}>
                    <div className="h-4 w-3/4 rounded bg-slate-100" />
                  </TableCell>
                ))}
                {(showRowArrow || isClickable) && (
                  <TableCell align="right" sx={{ borderColor: "#F3F4F6", py: 2 }}>
                    <div className="ml-auto h-4 w-4 rounded bg-slate-100" />
                  </TableCell>
                )}
              </TableRow>
            ))
          ) : displayData.length === 0 ? (
            // Empty State
            <TableRow>
              <TableCell
                colSpan={
                  columns.length +
                  (showSerialNo ? 1 : 0) +
                  (showRowArrow || isClickable ? 1 : 0)
                }
                sx={{ py: 8, textAlign: "center", borderColor: "#F3F4F6" }}
              >
                <div className="mx-auto flex h-14 w-14 items-center justify-center rounded-2xl bg-slate-100 text-[#0065BD] mb-3">
                  <svg
                    className="h-7 w-7"
                    viewBox="0 0 24 24"
                    fill="none"
                    stroke="currentColor"
                    strokeWidth="1.5"
                  >
                    <circle cx="11" cy="11" r="8" />
                    <line x1="21" y1="21" x2="16.65" y2="16.65" />
                  </svg>
                </div>
                <div style={{ fontSize: "1rem", fontWeight: 700, color: "#1C252E" }}>
                  {emptyMessage}
                </div>
                {emptySubtitle && (
                  <div style={{ fontSize: "0.8125rem", color: "#637381", marginTop: "4px" }}>
                    {emptySubtitle}
                  </div>
                )}
                {emptyAction && <div className="mt-4">{emptyAction}</div>}
              </TableCell>
            </TableRow>
          ) : (
            // Data Rows
            displayData.map((row, index) => {
              const serialNo = pageOffset + index + 1;
              const rowKey = row[keyField] ?? row.id ?? row._id ?? index;
              const isRowExpanded = Boolean(expandedRowKeys[rowKey]);

              return (
                <React.Fragment key={rowKey}>
                  <TableRow
                    hover
                    onClick={() => isClickable && onRowClick(row, index)}
                    sx={{
                      cursor: isClickable ? "pointer" : "default",
                      transition: "background-color 0.15s ease",
                      "&:last-child td, &:last-child th": {
                        borderBottom: pagination && totalItems > 0 ? "1px solid #E5E7EB" : 0,
                      },
                    }}
                  >
                    {showSerialNo && (
                      <TableCell
                        align="center"
                        sx={{
                          py: 2,
                          borderColor: "#F3F4F6",
                          fontSize: "0.75rem",
                          fontWeight: 600,
                          color: "#637381",
                        }}
                      >
                        <span className="inline-block rounded bg-slate-100 px-2 py-0.5 font-mono text-xs font-semibold text-[#1C252E]">
                          {serialNo}
                        </span>
                      </TableCell>
                    )}

                    {columns.map((col, cIdx) => {
                      const cellValue = row[col.key];
                      const renderedContent = col.render
                        ? col.render(row, index, serialNo)
                        : cellValue;

                      return (
                        <TableCell
                          key={col.key || cIdx}
                          align={col.align || "left"}
                          className={col.cellClassName || ""}
                          sx={{
                            py: 2,
                            borderColor: "#F3F4F6",
                            fontSize: "0.8125rem",
                            color: "#1C252E",
                            width: col.width || undefined,
                            minWidth: col.minWidth || undefined,
                          }}
                        >
                          {renderedContent}
                        </TableCell>
                      );
                    })}

                    {(showRowArrow || isClickable) && (
                      <TableCell align="right" sx={{ py: 2, borderColor: "#F3F4F6" }}>
                        <div className="inline-flex items-center justify-center text-[#94A3B8]">
                          <svg className="h-4 w-4" viewBox="0 0 20 20" fill="currentColor">
                            <path
                              fillRule="evenodd"
                              d="M7.21 14.77a.75.75 0 01.02-1.06L11.168 10 7.23 6.29a.75.75 0 111.04-1.08l4.5 4.25a.75.75 0 010 1.08l-4.5 4.25a.75.75 0 01-1.06-.02z"
                              clipRule="evenodd"
                            />
                          </svg>
                        </div>
                      </TableCell>
                    )}
                  </TableRow>

                  {renderExpandedRow && isRowExpanded && (
                    <TableRow sx={{ bgcolor: "#FAFAFA" }}>
                      <TableCell
                        colSpan={
                          columns.length +
                          (showSerialNo ? 1 : 0) +
                          (showRowArrow || isClickable ? 1 : 0)
                        }
                        sx={{ p: 3, borderColor: "#F3F4F6" }}
                      >
                        {renderExpandedRow(row, index)}
                      </TableCell>
                    </TableRow>
                  )}
                </React.Fragment>
              );
            })
          )}
        </TableBody>
      </ToolkitTable>
      </TableContainer>

      {/* Pagination Footer - fixed width inside Paper card */}
      {pagination && totalItems > 0 && (
        <Pagination
          currentPage={currentPage}
          totalPages={totalPages}
          totalItems={totalItems}
          pageSize={pageSize}
          itemLabel={itemLabel}
          onPageChange={handlePageChange}
        />
      )}
    </Paper>
  );
}
