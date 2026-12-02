import React from "react";
import { Pagination as ToolkitPagination } from "eworldes-ui-toolkit-v1.1.0";

/**
 * Standard Pagination component backed by eWorld UI Toolkit Pagination
 */
export default function Pagination({
  currentPage = 1,
  totalPages = 1,
  totalItems = 0,
  pageSize = 10,
  itemLabel = "records",
  onPageChange,
  className = "",
}) {
  const startIndex = totalItems > 0 ? (currentPage - 1) * pageSize + 1 : 0;
  const endIndex = Math.min(currentPage * pageSize, totalItems);

  return (
    <div
      className={`flex flex-col sm:flex-row items-center justify-between gap-3 border-t border-[#E5E7EB] bg-[#FAFAFA] px-4 sm:px-6 py-3.5 w-full max-w-full min-w-0 ${className}`}
    >
      <p className="text-xs text-[#637381] text-center sm:text-left">
        Showing <span className="font-bold text-[#1C252E]">{startIndex}</span> to{" "}
        <span className="font-bold text-[#1C252E]">{endIndex}</span> of{" "}
        <span className="font-bold text-[#1C252E]">{totalItems}</span> {itemLabel}
      </p>

      {totalPages > 1 && (
        <div className="max-w-full overflow-x-auto py-0.5">
          <ToolkitPagination
            count={totalPages}
            page={currentPage}
            onChange={(e, page) => onPageChange && onPageChange(page)}
            color="primary"
            shape="rounded"
            size="small"
          />
        </div>
      )}
    </div>
  );
}
