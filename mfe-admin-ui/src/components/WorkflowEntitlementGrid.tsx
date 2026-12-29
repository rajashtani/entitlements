import React, { useMemo } from 'react';
import type { EntitlementDefinition } from '../types/admin';
import { StatusBadge } from './StatusBadge';

const FALLBACK_WORKFLOW_NAME = 'Other / Uncategorized';

export interface WorkflowEntitlementGridProps {
  /** Canonical entitlement catalog definitions */
  catalog: EntitlementDefinition[];
  /** Codes eligible to be assigned in this context (EEMS ceiling, user EEMS modules, or Firm ceiling) */
  eligibleCodes: string[];
  /** Currently checked codes (proposed target state in edit mode; active codes in readOnly mode) */
  checkedCodes: string[];
  /** Codes with status PENDING_APPROVAL (+ PENDING) */
  pendingAdditions?: string[];
  /** Codes with status PENDING_REVOKE (- PENDING REVOKE) */
  pendingRemovals?: string[];
  /** Codes currently active on the target entity (used to detect drift even when unchecked due to pending removal) */
  activeCodes?: string[];
  /**
   * Whether to display non-eligible items that are not drifted.
   * - true: Full catalog shown; non-eligible items appear disabled with `ineligibleBadgeLabel`.
   * - false: Non-eligible items are hidden unless drifted; workflows with 0 visible items are omitted.
   */
  showIneligible: boolean;
  /** Badge text for non-eligible items when shown (e.g., 'Blocked by EEMS', 'Outside Firm Ceiling') */
  ineligibleBadgeLabel?: string;
  /** Badge text for drifted items (active/pending on target, but no longer in eligibleCodes) */
  driftBadgeLabel?: string;
  /** Read-only inspection mode (all checkboxes disabled) */
  readOnly?: boolean;
  /** Disables editing in edit mode (e.g., while submitting, isolated admin role, or disabled user) */
  disabled?: boolean;
  /** Use CSS @container query (`@lg:grid-cols-2`) for resizable split panes instead of viewport (`md:grid-cols-2`) */
  useContainerQuery?: boolean;
  /** Shown when zero workflow groups have visible items */
  emptyText?: string;
  /** Optional data-testid attribute for the root element */
  testId?: string;
  /** Toggle callback for edit mode */
  onToggleCode?: (code: string, checked: boolean) => void;
}

export const WorkflowEntitlementGrid: React.FC<WorkflowEntitlementGridProps> = ({
  catalog,
  eligibleCodes,
  checkedCodes,
  pendingAdditions = [],
  pendingRemovals = [],
  activeCodes = [],
  showIneligible,
  ineligibleBadgeLabel = 'Blocked by EEMS',
  driftBadgeLabel = 'Out of EEMS Scope',
  readOnly = false,
  disabled = false,
  useContainerQuery = false,
  emptyText = 'No eligible workflow entitlements available.',
  testId = 'workflow-entitlement-grid',
  onToggleCode,
}) => {
  const eligibleSet = useMemo(() => new Set(eligibleCodes), [eligibleCodes]);
  const checkedSet = useMemo(() => new Set(checkedCodes), [checkedCodes]);
  const pendingAddSet = useMemo(() => new Set(pendingAdditions), [pendingAdditions]);
  const pendingRemSet = useMemo(() => new Set(pendingRemovals), [pendingRemovals]);
  const activeSet = useMemo(() => new Set(activeCodes), [activeCodes]);

  const groupedWorkflows = useMemo(() => {
    const knownCodes = new Set<string>();
    const allDefinitions: EntitlementDefinition[] = [];

    for (const def of catalog) {
      knownCodes.add(def.code);
      allDefinitions.push(def);
    }

    // Fallback synthesis so uncataloged eligible, active, or pending codes never disappear silently
    const candidateExtraCodes = new Set<string>([
      ...eligibleCodes,
      ...activeCodes,
      ...checkedCodes,
      ...pendingAdditions,
      ...pendingRemovals,
    ]);

    for (const code of Array.from(candidateExtraCodes).sort()) {
      if (!knownCodes.has(code)) {
        knownCodes.add(code);
        allDefinitions.push({
          entitlementId: code,
          workflowId: '',
          workflowCode: '',
          workflowName: FALLBACK_WORKFLOW_NAME,
          code,
          action: null,
          description: '',
          active: true,
        });
      }
    }

    const map = new Map<string, EntitlementDefinition[]>();
    for (const def of allDefinitions) {
      const withinEligible = eligibleSet.has(def.code);
      const hasStateOnTarget =
        activeSet.has(def.code) ||
        checkedSet.has(def.code) ||
        pendingAddSet.has(def.code) ||
        pendingRemSet.has(def.code);
      const isDrifted = !withinEligible && hasStateOnTarget;

      if (!showIneligible && !withinEligible && !isDrifted) {
        continue;
      }

      const wfName = def.workflowName?.trim() || FALLBACK_WORKFLOW_NAME;
      const list = map.get(wfName) ?? [];
      list.push(def);
      map.set(wfName, list);
    }

    return Array.from(map.entries());
  }, [
    catalog,
    eligibleCodes,
    activeCodes,
    checkedCodes,
    pendingAdditions,
    pendingRemovals,
    eligibleSet,
    activeSet,
    checkedSet,
    pendingAddSet,
    pendingRemSet,
    showIneligible,
  ]);

  if (groupedWorkflows.length === 0) {
    return (
      <p
        className="mt-4 rounded-lg border border-dashed border-slate-200 bg-slate-50 px-3.5 py-3 text-xs text-slate-500"
        data-testid={`${testId}-empty`}
      >
        {emptyText}
      </p>
    );
  }

  const gridClass = useContainerQuery
    ? 'mt-4 grid grid-cols-1 gap-4 @lg:grid-cols-2'
    : 'mt-4 grid grid-cols-1 gap-4 md:grid-cols-2';

  return (
    <div className={gridClass} data-testid={testId}>
      {groupedWorkflows.map(([workflowName, defs]) => {
        const checkedInGroup = defs.filter((d) => checkedSet.has(d.code)).length;
        const eligibleInGroup = defs.filter((d) => eligibleSet.has(d.code)).length;
        const countSummary = readOnly
          ? `${checkedInGroup} / ${defs.length} active`
          : showIneligible
            ? `${checkedInGroup} / ${eligibleInGroup} eligible`
            : `${checkedInGroup} / ${defs.length} selected`;

        return (
          <div
            key={workflowName}
            className="rounded-lg border border-slate-200 bg-slate-50/50 p-3.5"
            data-testid={`workflow-card-${workflowName}`}
          >
            <div className="flex items-center justify-between gap-2">
              <div className="text-xs font-semibold text-slate-800">{workflowName}</div>
              <span className="rounded-full bg-slate-200/80 px-2 py-0.5 text-[10px] font-semibold text-slate-700">
                {countSummary}
              </span>
            </div>

            <div className="mt-2 space-y-1.5">
              {defs.map((def) => {
                const withinEligible = eligibleSet.has(def.code);
                const isChecked = checkedSet.has(def.code);
                const isPendingAdd = pendingAddSet.has(def.code);
                const isPendingRem = pendingRemSet.has(def.code);
                const hasStateOnTarget =
                  activeSet.has(def.code) || isChecked || isPendingAdd || isPendingRem;
                const isDrifted = !withinEligible && hasStateOnTarget;
                const rowDisabled = readOnly || disabled || !withinEligible;

                return (
                  <label
                    key={def.code}
                    className={`flex items-start justify-between gap-2 rounded px-2 py-1.5 text-xs transition ${
                      !withinEligible && !isDrifted
                        ? 'cursor-not-allowed text-slate-400'
                        : rowDisabled
                          ? 'text-slate-600'
                          : 'cursor-pointer text-slate-800 hover:bg-white/80'
                    }`}
                  >
                    <span className="flex min-w-0 items-start gap-2">
                      <input
                        type="checkbox"
                        className="mt-0.5 shrink-0"
                        disabled={rowDisabled}
                        checked={isChecked}
                        onChange={(e) => {
                          if (!rowDisabled && onToggleCode) {
                            onToggleCode(def.code, e.target.checked);
                          }
                        }}
                      />
                      <span className="min-w-0">
                        <code className="block break-all font-mono text-[11px] font-semibold">
                          {def.code}
                        </code>
                        {def.description && (
                          <span
                            className={`block text-[11px] ${
                              !withinEligible && !isDrifted ? 'text-slate-400' : 'text-slate-500'
                            }`}
                          >
                            {def.description}
                          </span>
                        )}
                      </span>
                    </span>

                    <span className="flex shrink-0 flex-wrap items-center justify-end gap-1">
                      {isDrifted && (
                        <span className="rounded border border-amber-300 bg-amber-50 px-1.5 py-0.5 text-[10px] font-semibold text-amber-900">
                          {driftBadgeLabel}
                        </span>
                      )}
                      {!withinEligible && !isDrifted && (
                        <span className="rounded bg-slate-200 px-1.5 py-0.5 text-[10px] font-medium text-slate-600">
                          {ineligibleBadgeLabel}
                        </span>
                      )}
                      {isPendingAdd && (
                        <StatusBadge status="PENDING_APPROVAL" label="+ PENDING" />
                      )}
                      {isPendingRem && (
                        <StatusBadge status="DISABLED" label="- PENDING REVOKE" />
                      )}
                    </span>
                  </label>
                );
              })}
            </div>
          </div>
        );
      })}
    </div>
  );
};
