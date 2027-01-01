import React, { useCallback, useRef, useState } from 'react';

export interface MasterDetailSplitLayoutProps {
  hasDetailPane: boolean;
  isDetailCollapsed: boolean;
  onCollapsedChange: (collapsed: boolean) => void;
  onRequestCloseDetail: () => void;
  collapsedLabel: string;
  collapsedLabelMono?: boolean;
  hasUnsavedChanges?: boolean;
  defaultLeftPct?: number;
  minLeftPct?: number;
  maxLeftPct?: number;
  splitterAriaLabel: string;
  expandAriaLabel: string;
  expandTitle?: string;
  closeAriaLabel: string;
  closeTitle?: string;
  containerTestId?: string;
  leftPaneTestId?: string;
  splitterTestId?: string;
  collapsedRailTestId?: string;
  expandBtnTestId?: string;
  closeCollapsedBtnTestId?: string;
  leftPane: React.ReactNode;
  rightPane: React.ReactNode;
}

/**
 * Shared resizable Master-Detail Split Layout with pointer/keyboard splitter,
 * double-click reset, and collapsible slim w-11 vertical rail.
 */
export const MasterDetailSplitLayout: React.FC<MasterDetailSplitLayoutProps> = ({
  hasDetailPane,
  isDetailCollapsed,
  onCollapsedChange,
  onRequestCloseDetail,
  collapsedLabel,
  collapsedLabelMono = true,
  hasUnsavedChanges = false,
  defaultLeftPct = 40,
  minLeftPct = 25,
  maxLeftPct = 70,
  splitterAriaLabel,
  expandAriaLabel,
  expandTitle = 'Expand details',
  closeAriaLabel,
  closeTitle = 'Close details',
  containerTestId,
  leftPaneTestId,
  splitterTestId,
  collapsedRailTestId,
  expandBtnTestId,
  closeCollapsedBtnTestId,
  leftPane,
  rightPane,
}) => {
  const [leftWidthPct, setLeftWidthPct] = useState(defaultLeftPct);
  const [isDragging, setIsDragging] = useState(false);
  const splitContainerRef = useRef<HTMLDivElement | null>(null);

  const clampLeftPct = useCallback(
    (pct: number) => Math.min(maxLeftPct, Math.max(minLeftPct, pct)),
    [minLeftPct, maxLeftPct]
  );

  const updateSplitFromClientX = useCallback(
    (clientX: number) => {
      const container = splitContainerRef.current;
      if (!container) return;
      const rect = container.getBoundingClientRect();
      if (rect.width <= 0) return;
      setLeftWidthPct(clampLeftPct(((clientX - rect.left) / rect.width) * 100));
    },
    [clampLeftPct]
  );

  const handleSplitterPointerDown = useCallback(
    (e: React.PointerEvent<HTMLDivElement>) => {
      if (e.button !== 0) return;
      e.preventDefault();
      e.currentTarget.setPointerCapture(e.pointerId);
      setIsDragging(true);
      updateSplitFromClientX(e.clientX);
    },
    [updateSplitFromClientX]
  );

  const handleSplitterPointerMove = useCallback(
    (e: React.PointerEvent<HTMLDivElement>) => {
      if (!isDragging) return;
      updateSplitFromClientX(e.clientX);
    },
    [isDragging, updateSplitFromClientX]
  );

  const handleSplitterPointerUp = useCallback(
    (e: React.PointerEvent<HTMLDivElement>) => {
      if (!isDragging) return;
      if (e.currentTarget.hasPointerCapture(e.pointerId)) {
        e.currentTarget.releasePointerCapture(e.pointerId);
      }
      setIsDragging(false);
    },
    [isDragging]
  );

  const handleSplitterKeyDown = useCallback(
    (e: React.KeyboardEvent<HTMLDivElement>) => {
      const step = e.shiftKey ? 5 : 2;
      if (e.key === 'ArrowLeft') {
        e.preventDefault();
        setLeftWidthPct((prev) => clampLeftPct(prev - step));
      } else if (e.key === 'ArrowRight') {
        e.preventDefault();
        setLeftWidthPct((prev) => clampLeftPct(prev + step));
      } else if (e.key === 'Home') {
        e.preventDefault();
        setLeftWidthPct(minLeftPct);
      } else if (e.key === 'End') {
        e.preventDefault();
        setLeftWidthPct(maxLeftPct);
      } else if (e.key === 'Enter') {
        e.preventDefault();
        onCollapsedChange(!isDetailCollapsed);
      }
    },
    [clampLeftPct, minLeftPct, maxLeftPct, isDetailCollapsed, onCollapsedChange]
  );

  return (
    <div
      ref={splitContainerRef}
      style={{ '--left-split-pct': `${leftWidthPct}%` } as React.CSSProperties}
      className={`flex flex-col items-stretch ${
        hasDetailPane ? 'gap-4 lg:flex-row lg:gap-0' : ''
      } ${isDragging ? 'select-none' : ''}`}
      data-testid={containerTestId}
    >
      <div
        className={`flex min-w-0 flex-col rounded-xl border p-5 shadow-xs ${
          hasDetailPane && !isDetailCollapsed
            ? 'w-full lg:max-h-[calc(100vh-12rem)] lg:w-[var(--left-split-pct)] lg:shrink-0'
            : 'w-full flex-1'
        }`}
        style={{
          backgroundColor: 'var(--org-surface-card)',
          borderColor: 'var(--org-border-color)',
        }}
        data-testid={leftPaneTestId}
      >
        {leftPane}
      </div>

      {hasDetailPane && !isDetailCollapsed && (
        <div
          role="separator"
          aria-orientation="vertical"
          aria-label={splitterAriaLabel}
          aria-valuenow={Math.round(leftWidthPct)}
          aria-valuemin={minLeftPct}
          aria-valuemax={maxLeftPct}
          tabIndex={0}
          title="Drag to resize panels (double-click to reset)"
          data-testid={splitterTestId}
          onPointerDown={handleSplitterPointerDown}
          onPointerMove={handleSplitterPointerMove}
          onPointerUp={handleSplitterPointerUp}
          onPointerCancel={handleSplitterPointerUp}
          onDoubleClick={() => setLeftWidthPct(defaultLeftPct)}
          onKeyDown={handleSplitterKeyDown}
          className="group relative hidden w-4 shrink-0 cursor-col-resize items-center justify-center focus:outline-none lg:flex"
        >
          <div
            className={`h-full w-px transition-colors ${
              isDragging
                ? 'bg-indigo-500'
                : 'bg-slate-200 group-hover:bg-indigo-400 group-focus-visible:bg-indigo-500'
            }`}
          />
          <div
            className={`absolute flex h-10 w-2.5 items-center justify-center rounded-full border shadow-2xs transition-colors ${
              isDragging
                ? 'border-indigo-500 bg-indigo-50 text-indigo-700'
                : 'border-slate-300 bg-white text-slate-400 group-hover:border-indigo-400 group-hover:text-indigo-600 group-focus-visible:border-indigo-500 group-focus-visible:ring-2 group-focus-visible:ring-indigo-500/30'
            }`}
          >
            <span className="h-4 w-0.5 rounded-full bg-current" />
          </div>
        </div>
      )}

      {hasDetailPane && isDetailCollapsed && (
        <div
          className="flex items-center justify-between gap-2 rounded-xl border px-3 py-2.5 shadow-xs lg:ml-3 lg:w-11 lg:shrink-0 lg:flex-col lg:justify-start lg:px-1.5 lg:py-3"
          style={{
            backgroundColor: 'var(--org-surface-card)',
            borderColor: 'var(--org-border-color)',
          }}
          data-testid={collapsedRailTestId}
        >
          <button
            type="button"
            onClick={() => onCollapsedChange(false)}
            aria-expanded={false}
            aria-label={expandAriaLabel}
            title={expandTitle}
            data-testid={expandBtnTestId}
            className="inline-flex h-7 w-7 items-center justify-center rounded-lg border border-slate-200 bg-slate-50 text-xs font-bold text-slate-700 transition hover:border-indigo-300 hover:bg-indigo-50 hover:text-indigo-700"
          >
            &laquo;
          </button>

          <button
            type="button"
            onClick={() => onCollapsedChange(false)}
            title={`Expand details for ${collapsedLabel}${
              hasUnsavedChanges ? ' (unsaved changes)' : ''
            }`}
            className="flex flex-1 items-center gap-2 overflow-hidden py-1 text-left lg:flex-col lg:py-2"
          >
            {hasUnsavedChanges && (
              <span
                className="h-2.5 w-2.5 shrink-0 rounded-full bg-amber-400 ring-2 ring-amber-100"
                title="Unsaved changes"
                aria-label="Unsaved changes"
              />
            )}
            <span
              className={`truncate text-xs font-semibold text-slate-700 lg:max-h-56 lg:[writing-mode:vertical-rl] ${
                collapsedLabelMono ? 'font-mono' : ''
              }`}
            >
              {collapsedLabel}
            </span>
          </button>

          <button
            type="button"
            onClick={onRequestCloseDetail}
            aria-label={closeAriaLabel}
            title={closeTitle}
            data-testid={closeCollapsedBtnTestId}
            className="inline-flex h-7 w-7 items-center justify-center rounded-lg text-sm font-semibold text-slate-400 transition hover:bg-rose-50 hover:text-rose-700"
          >
            &times;
          </button>
        </div>
      )}

      {!isDetailCollapsed && rightPane}
    </div>
  );
};
