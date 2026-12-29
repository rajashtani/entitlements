import React, { useMemo, useState } from 'react';
import type { DualListOption } from '../types/admin';

export interface DualListBuilderProps {
  title?: string;
  availableLabel?: string;
  assignedLabel?: string;
  options: DualListOption[];
  selectedIds: string[];
  onChange: (nextSelectedIds: string[]) => void;
  readOnly?: boolean;
  baselineIds?: string[];
  emptyAvailableText?: string;
  emptyAssignedText?: string;
}

/**
 * Reusable Dual-List Builder (Available vs. Assigned) used across:
 *  1. MFE_ADMIN_BIZ: Static Data items -> Data Group
 *  2. MFE_ADMIN_GIDA: Approved Data Groups -> Firm or User
 *  3. MFE_ADMIN_EXT: Firm Data Group items -> Firm User subset
 *  4. IT_SUPPORT_RO: Read-only inspection
 */
export const DualListBuilder: React.FC<DualListBuilderProps> = ({
  title,
  availableLabel = 'Available Items',
  assignedLabel = 'Assigned Items',
  options,
  selectedIds,
  onChange,
  readOnly = false,
  baselineIds,
  emptyAvailableText = 'No available items',
  emptyAssignedText = 'No assigned items selected',
}) => {
  const [availFilter, setAvailFilter] = useState('');
  const [assignedFilter, setAssignedFilter] = useState('');

  const selectedSet = useMemo(() => new Set(selectedIds), [selectedIds]);
  const baselineSet = useMemo(
    () => (baselineIds ? new Set(baselineIds) : null),
    [baselineIds]
  );

  const availableItems = useMemo(() => {
    const q = availFilter.trim().toLowerCase();
    return options.filter((opt) => {
      if (selectedSet.has(opt.id)) return false;
      if (!q) return true;
      return (
        opt.label.toLowerCase().includes(q) ||
        opt.id.toLowerCase().includes(q) ||
        (opt.sublabel?.toLowerCase().includes(q) ?? false) ||
        (opt.badge?.toLowerCase().includes(q) ?? false)
      );
    });
  }, [options, selectedSet, availFilter]);

  const assignedItems = useMemo(() => {
    const q = assignedFilter.trim().toLowerCase();
    const byId = new Map(options.map((o) => [o.id, o]));
    return selectedIds
      .map((id) => byId.get(id))
      .filter((opt): opt is DualListOption => Boolean(opt))
      .filter((opt) => {
        if (!q) return true;
        return (
          opt.label.toLowerCase().includes(q) ||
          opt.id.toLowerCase().includes(q) ||
          (opt.sublabel?.toLowerCase().includes(q) ?? false) ||
          (opt.badge?.toLowerCase().includes(q) ?? false)
        );
      });
  }, [options, selectedIds, assignedFilter]);

  const removedFromBaseline = useMemo(() => {
    if (!baselineSet) return [];
    return options.filter((opt) => baselineSet.has(opt.id) && !selectedSet.has(opt.id));
  }, [options, baselineSet, selectedSet]);

  const handleAddOne = (id: string) => {
    if (readOnly || selectedSet.has(id)) return;
    onChange([...selectedIds, id]);
  };

  const handleRemoveOne = (id: string) => {
    if (readOnly) return;
    onChange(selectedIds.filter((existing) => existing !== id));
  };

  const handleAddAllFiltered = () => {
    if (readOnly || availableItems.length === 0) return;
    const toAdd = availableItems.map((i) => i.id);
    onChange([...selectedIds, ...toAdd]);
  };

  const handleRemoveAllFiltered = () => {
    if (readOnly || assignedItems.length === 0) return;
    const removeSet = new Set(assignedItems.map((i) => i.id));
    onChange(selectedIds.filter((id) => !removeSet.has(id)));
  };

  const handleKeyAction = (
    e: React.KeyboardEvent<HTMLButtonElement>,
    action: () => void
  ) => {
    if (e.key === 'Enter' || e.key === ' ') {
      e.preventDefault();
      action();
    }
  };

  return (
    <div className="@container space-y-3" data-testid="dual-list-builder">
      {title && (
        <div className="flex items-center justify-between">
          <h4
            className="text-sm font-semibold"
            style={{ color: 'var(--org-text-primary)' }}
          >
            {title}
          </h4>
          {readOnly && (
            <span className="rounded bg-slate-100 px-2 py-0.5 text-xs font-medium text-slate-600">
              Read-Only
            </span>
          )}
        </div>
      )}

      <div className="grid grid-cols-1 gap-4 @xl:grid-cols-2">
        {/* LEFT: AVAILABLE */}
        <div
          className="flex flex-col rounded-lg border"
          style={{
            backgroundColor: 'var(--org-surface-card)',
            borderColor: 'var(--org-border-color)',
          }}
        >
          <div
            className="flex items-center justify-between border-b px-3 py-2"
            style={{
              backgroundColor: 'var(--org-surface-subtle)',
              borderColor: 'var(--org-border-color)',
            }}
          >
            <span className="text-xs font-semibold uppercase tracking-wide text-slate-600">
              {availableLabel} ({availableItems.length})
            </span>
            <button
              type="button"
              disabled={readOnly || availableItems.length === 0}
              onClick={handleAddAllFiltered}
              className="rounded px-2 py-1 text-xs font-semibold text-indigo-700 hover:bg-indigo-50 disabled:cursor-not-allowed disabled:opacity-40"
            >
              Add All &rarr;
            </button>
          </div>

          <div className="border-b p-2" style={{ borderColor: 'var(--org-border-color)' }}>
            <input
              type="text"
              value={availFilter}
              onChange={(e) => setAvailFilter(e.target.value)}
              placeholder="Filter available..."
              aria-label="Filter available items"
              className="w-full rounded-md border border-slate-300 bg-white px-2.5 py-1.5 text-xs text-slate-800 placeholder-slate-400 focus:border-indigo-500 focus:outline-none"
            />
          </div>

          <div className="max-h-60 min-h-40 flex-1 divide-y divide-slate-100 overflow-y-auto p-1">
            {availableItems.length === 0 ? (
              <div className="flex h-32 items-center justify-center px-4 text-center text-xs text-slate-400">
                {emptyAvailableText}
              </div>
            ) : (
              availableItems.map((item) => {
                const wasRemoved = baselineSet?.has(item.id) ?? false;
                return (
                  <button
                    key={item.id}
                    type="button"
                    disabled={readOnly}
                    onClick={() => handleAddOne(item.id)}
                    onKeyDown={(e) => handleKeyAction(e, () => handleAddOne(item.id))}
                    className="flex w-full items-center justify-between gap-2 rounded px-2.5 py-2 text-left text-xs transition hover:bg-slate-50 disabled:cursor-default disabled:hover:bg-transparent"
                  >
                    <div className="min-w-0 flex-1">
                      <div className="flex items-center gap-1.5">
                        <span className="truncate font-medium text-slate-900">
                          {item.label}
                        </span>
                        {item.badge && (
                          <span className="shrink-0 rounded bg-slate-100 px-1.5 py-0.5 text-[10px] font-semibold text-slate-600">
                            {item.badge}
                          </span>
                        )}
                        {wasRemoved && (
                          <span className="shrink-0 rounded bg-rose-100 px-1.5 py-0.5 text-[10px] font-semibold text-rose-700">
                            - REMOVED
                          </span>
                        )}
                      </div>
                      {item.sublabel && (
                        <div className="truncate text-[11px] text-slate-500">
                          {item.sublabel}
                        </div>
                      )}
                    </div>
                    {!readOnly && (
                      <span className="shrink-0 rounded bg-indigo-50 px-2 py-0.5 text-[11px] font-semibold text-indigo-700">
                        + Add
                      </span>
                    )}
                  </button>
                );
              })
            )}
          </div>
        </div>

        {/* RIGHT: ASSIGNED */}
        <div
          className="flex flex-col rounded-lg border"
          style={{
            backgroundColor: 'var(--org-surface-card)',
            borderColor: 'var(--org-border-color)',
          }}
        >
          <div
            className="flex items-center justify-between border-b px-3 py-2"
            style={{
              backgroundColor: 'var(--org-surface-subtle)',
              borderColor: 'var(--org-border-color)',
            }}
          >
            <span className="text-xs font-semibold uppercase tracking-wide text-slate-600">
              {assignedLabel} ({assignedItems.length})
            </span>
            <button
              type="button"
              disabled={readOnly || assignedItems.length === 0}
              onClick={handleRemoveAllFiltered}
              className="rounded px-2 py-1 text-xs font-semibold text-rose-700 hover:bg-rose-50 disabled:cursor-not-allowed disabled:opacity-40"
            >
              &larr; Remove All
            </button>
          </div>

          <div className="border-b p-2" style={{ borderColor: 'var(--org-border-color)' }}>
            <input
              type="text"
              value={assignedFilter}
              onChange={(e) => setAssignedFilter(e.target.value)}
              placeholder="Filter assigned..."
              aria-label="Filter assigned items"
              className="w-full rounded-md border border-slate-300 bg-white px-2.5 py-1.5 text-xs text-slate-800 placeholder-slate-400 focus:border-indigo-500 focus:outline-none"
            />
          </div>

          <div className="max-h-60 min-h-40 flex-1 divide-y divide-slate-100 overflow-y-auto p-1">
            {assignedItems.length === 0 ? (
              <div className="flex h-32 items-center justify-center px-4 text-center text-xs text-slate-400">
                {emptyAssignedText}
              </div>
            ) : (
              assignedItems.map((item) => {
                const isAdded = baselineSet ? !baselineSet.has(item.id) : false;
                return (
                  <button
                    key={item.id}
                    type="button"
                    disabled={readOnly}
                    onClick={() => handleRemoveOne(item.id)}
                    onKeyDown={(e) => handleKeyAction(e, () => handleRemoveOne(item.id))}
                    className="flex w-full items-center justify-between gap-2 rounded px-2.5 py-2 text-left text-xs transition hover:bg-slate-50 disabled:cursor-default disabled:hover:bg-transparent"
                  >
                    <div className="min-w-0 flex-1">
                      <div className="flex items-center gap-1.5">
                        <span className="truncate font-medium text-slate-900">
                          {item.label}
                        </span>
                        {item.badge && (
                          <span className="shrink-0 rounded bg-slate-100 px-1.5 py-0.5 text-[10px] font-semibold text-slate-600">
                            {item.badge}
                          </span>
                        )}
                        {isAdded && (
                          <span className="shrink-0 rounded bg-emerald-100 px-1.5 py-0.5 text-[10px] font-semibold text-emerald-800">
                            + ADDED
                          </span>
                        )}
                      </div>
                      {item.sublabel && (
                        <div className="truncate text-[11px] text-slate-500">
                          {item.sublabel}
                        </div>
                      )}
                    </div>
                    {!readOnly && (
                      <span className="shrink-0 rounded bg-rose-50 px-2 py-0.5 text-[11px] font-semibold text-rose-700">
                        Remove
                      </span>
                    )}
                  </button>
                );
              })
            )}
          </div>
        </div>
      </div>

      {baselineSet && removedFromBaseline.length > 0 && (
        <div className="rounded-md border border-amber-200 bg-amber-50/70 px-3 py-2 text-xs text-amber-900">
          <strong>Pending Removal vs. Active Version ({removedFromBaseline.length}):</strong>{' '}
          {removedFromBaseline.map((r) => r.label).join(', ')}
        </div>
      )}
    </div>
  );
};
