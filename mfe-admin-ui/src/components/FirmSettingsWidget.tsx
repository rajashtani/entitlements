import React, { useCallback, useMemo, useState } from 'react';
import type { AdminApiClient } from '../api/adminApi';
import type {
  DataGroup,
  DataGroupAssignment,
  DataGroupVisibilityPolicy,
  DualListOption,
  EntitlementDefinition,
  FirmEntitlementsResponse,
  FirmSummary,
} from '../types/admin';
import {
  formatVisibilitySummary,
  getScopeMeta,
  isScopeCompatibleWithPolicy,
} from '../utils/dataGroupPolicy';
import { areStringSetsEqual } from '../utils/collections';
import { DualListBuilder } from './DualListBuilder';
import { MasterDetailSplitLayout } from './MasterDetailSplitLayout';
import { StatusBadge } from './StatusBadge';
import { UnsavedChangesBanner } from './UnsavedChangesBanner';
import { WorkflowEntitlementGrid } from './WorkflowEntitlementGrid';

export interface FirmSettingsWidgetProps {
  api: AdminApiClient;
  mode: 'edit' | 'readonly';
  catalog: EntitlementDefinition[];
  approvedGroups: DataGroup[];
  onDataChanged?: () => Promise<void> | void;
  onNotify?: (banner: { type: 'success' | 'error'; text: string }) => void;
}

const MIN_CHARS = 3;

type FirmDetailTab = 'ceiling' | 'data-groups' | 'settings';

function formatUpdatedAt(iso: string | null): string | null {
  if (!iso) return null;
  const parsed = new Date(iso);
  if (Number.isNaN(parsed.getTime())) return iso;
  return parsed.toLocaleString();
}

/**
 * Shared Firm Search + Entitlement Ceiling, Data Groups & Governance Settings widget.
 * - Explicit Search trigger (Enter key or Search button; min 3 characters; empty initial table for 100+ firms scale)
 * - Persistent sticky-header results table showing Firm ID, Firm Name, Region, EEMS Group, 4-Eyes Policy, Status
 * - Resizable Master-Detail Split Layout + Collapsible Right Detail Panel / Vertical Rail + Dirty-State Protection
 * - Used in editable mode by MFE_ADMIN_GIDA and in read-only mode by IT_SUPPORT_RO
 */
export const FirmSettingsWidget: React.FC<FirmSettingsWidgetProps> = ({
  api,
  mode,
  catalog,
  approvedGroups,
  onDataChanged,
  onNotify,
}) => {
  const isReadOnly = mode === 'readonly';

  // Search state
  const [query, setQuery] = useState('');
  const [results, setResults] = useState<FirmSummary[]>([]);
  const [hasSearched, setHasSearched] = useState(false);
  const [searching, setSearching] = useState(false);
  const [searchError, setSearchError] = useState<string | null>(null);

  // Selected firm & detail state
  const [selectedFirm, setSelectedFirm] = useState<FirmSummary | null>(null);
  const [firmEntitlements, setFirmEntitlements] = useState<FirmEntitlementsResponse | null>(null);
  const [firmVisibilityPolicy, setFirmVisibilityPolicy] =
    useState<DataGroupVisibilityPolicy | null>(null);
  const [checkedFirmCodes, setCheckedFirmCodes] = useState<string[]>([]);
  const [initialCheckedFirmCodes, setInitialCheckedFirmCodes] = useState<string[]>([]);
  const [firmAssignments, setFirmAssignments] = useState<DataGroupAssignment[]>([]);
  const [selectedFirmGroupIds, setSelectedFirmGroupIds] = useState<string[]>([]);
  const [initialFirmGroupIds, setInitialFirmGroupIds] = useState<string[]>([]);
  const [draftMakerCheckerEnabled, setDraftMakerCheckerEnabled] = useState(false);
  const [initialMakerCheckerEnabled, setInitialMakerCheckerEnabled] = useState(false);
  const [activeTab, setActiveTab] = useState<FirmDetailTab>('ceiling');
  const [pendingFirmSwitch, setPendingFirmSwitch] = useState<FirmSummary | null>(null);
  const [pendingCloseConfirm, setPendingCloseConfirm] = useState(false);
  const [loadingDetail, setLoadingDetail] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [localError, setLocalError] = useState<string | null>(null);

  const [isDetailCollapsed, setIsDetailCollapsed] = useState(false);

  const reportError = useCallback(
    (text: string) => {
      if (onNotify) {
        onNotify({ type: 'error', text });
      } else {
        setLocalError(text);
      }
    },
    [onNotify]
  );

  const reportSuccess = useCallback(
    (text: string) => {
      if (onNotify) {
        onNotify({ type: 'success', text });
      }
      setLocalError(null);
    },
    [onNotify]
  );

  const executeSearch = async (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = query.trim();
    setSearchError(null);
    setLocalError(null);

    if (trimmed.length < MIN_CHARS) {
      setSearchError(`Type at least ${MIN_CHARS} characters to search.`);
      setResults([]);
      setHasSearched(false);
      return;
    }

    setSearching(true);
    try {
      const items = await api.searchFirms(trimmed);
      setResults(items);
      setHasSearched(true);
    } catch (err) {
      setResults([]);
      setHasSearched(true);
      setSearchError(err instanceof Error ? err.message : 'Failed to search firms');
    } finally {
      setSearching(false);
    }
  };

  const handleClearSearch = () => {
    setQuery('');
    setResults([]);
    setHasSearched(false);
    setSearchError(null);
  };

  const loadFirmDetails = useCallback(
    async (firm: FirmSummary) => {
      setSelectedFirm(firm);
      setPendingFirmSwitch(null);
      setPendingCloseConfirm(false);
      setIsDetailCollapsed(false);
      setLoadingDetail(true);
      setLocalError(null);
      try {
        const [settings, ent, asns, policy] = await Promise.all([
          api.getFirmSettings(firm.firmId),
          api.getFirmEntitlements(firm.firmId),
          api.listAssignments({ firmId: firm.firmId }),
          api.getDataGroupVisibilityPolicy({ firmId: firm.firmId }),
        ]);
        setSelectedFirm(settings);
        setResults((prev) => prev.map((r) => (r.firmId === settings.firmId ? settings : r)));
        setFirmEntitlements(ent);
        setFirmVisibilityPolicy(policy);

        const ceilingSet = new Set(ent.eemsCeilingCodes);
        const pendingRemovalsSet = new Set(ent.pendingRemovals ?? []);
        const nextCheckedCodes = Array.from(
          new Set([...ent.activeEntitlements, ...ent.pendingAdditions])
        ).filter((code) => ceilingSet.has(code) && !pendingRemovalsSet.has(code));
        setCheckedFirmCodes(nextCheckedCodes);
        setInitialCheckedFirmCodes(nextCheckedCodes);

        const firmLevelAsns = asns.filter((a) => a.targetType === 'FIRM');
        setFirmAssignments(firmLevelAsns);
        const nextGroupIds = Array.from(new Set(firmLevelAsns.map((a) => a.dataGroupId)));
        setSelectedFirmGroupIds(nextGroupIds);
        setInitialFirmGroupIds(nextGroupIds);

        setDraftMakerCheckerEnabled(settings.makerCheckerEnabled);
        setInitialMakerCheckerEnabled(settings.makerCheckerEnabled);
      } catch (err) {
        reportError(err instanceof Error ? err.message : 'Failed to load firm details');
      } finally {
        setLoadingDetail(false);
      }
    },
    [api, reportError]
  );

  const handleSubmitFirmCeiling = async () => {
    if (isReadOnly || !selectedFirm) return;
    setSubmitting(true);
    try {
      await api.updateFirmEntitlements(selectedFirm.firmId, checkedFirmCodes);
      reportSuccess(
        `Submitted firm entitlement ceiling for '${selectedFirm.firmName}' (${selectedFirm.firmId}) to Pending Approvals (SOD-02 required).`
      );
      await Promise.all([loadFirmDetails(selectedFirm), onDataChanged?.()]);
    } catch (err) {
      reportError(err instanceof Error ? err.message : 'Failed to submit firm ceiling');
    } finally {
      setSubmitting(false);
    }
  };

  const handleAssignDataGroupsToFirm = async () => {
    if (isReadOnly || !selectedFirm) return;
    const existingSet = new Set(firmAssignments.map((a) => a.dataGroupId));
    const newlySelected = Array.from(new Set(selectedFirmGroupIds)).filter(
      (id) => !existingSet.has(id)
    );
    if (newlySelected.length === 0) {
      reportError('Select at least one new Data Group to assign.');
      return;
    }
    setSubmitting(true);
    try {
      for (const dgId of newlySelected) {
        await api.assignDataGroup({
          targetType: 'FIRM',
          externalFirm: selectedFirm.firmId,
          dataGroupId: dgId,
        });
      }
      reportSuccess(
        `Submitted ${newlySelected.length} Data Group assignment(s) for '${selectedFirm.firmName}' (${selectedFirm.firmId}) to Pending Approvals.`
      );
      await Promise.all([loadFirmDetails(selectedFirm), onDataChanged?.()]);
    } catch (err) {
      reportError(err instanceof Error ? err.message : 'Failed to assign Data Groups to firm');
    } finally {
      setSubmitting(false);
    }
  };

  const handleSaveFirmSettings = async () => {
    if (isReadOnly || !selectedFirm) return;
    setSubmitting(true);
    try {
      const updated = await api.updateFirmSettings(selectedFirm.firmId, draftMakerCheckerEnabled);
      setSelectedFirm(updated);
      setDraftMakerCheckerEnabled(updated.makerCheckerEnabled);
      setInitialMakerCheckerEnabled(updated.makerCheckerEnabled);
      setFirmEntitlements((prev) =>
        prev ? { ...prev, makerCheckerEnabled: updated.makerCheckerEnabled } : prev
      );
      setResults((prev) => prev.map((r) => (r.firmId === updated.firmId ? updated : r)));
      reportSuccess(
        `Updated '${updated.firmName}' maker_checker_enabled = ${String(updated.makerCheckerEnabled)} (logged to entitlement_audit_log).`
      );
      await onDataChanged?.();
    } catch (err) {
      reportError(err instanceof Error ? err.message : 'Failed to update firm settings');
    } finally {
      setSubmitting(false);
    }
  };

  const assignmentStatusByGroupId = useMemo(() => {
    const map = new Map<string, string>();
    for (const a of firmAssignments) {
      map.set(a.dataGroupId, a.status);
    }
    return map;
  }, [firmAssignments]);

  const firmGroupOptions = useMemo((): DualListOption[] => {
    if (!selectedFirm) return [];

    const groupById = new Map(approvedGroups.map((g) => [g.id, g]));

    if (isReadOnly) {
      const seen = new Set<string>();
      const opts: DualListOption[] = [];
      for (const a of firmAssignments) {
        if (seen.has(a.dataGroupId)) continue;
        seen.add(a.dataGroupId);
        const g = groupById.get(a.dataGroupId);
        opts.push({
          id: a.dataGroupId,
          label: g ? `${g.name} (v${g.version})` : a.dataGroupName,
          sublabel: g
            ? `${g.items.length} items · ${a.status}`
            : `ID: ${a.dataGroupId} · ${a.status}`,
          badge: g ? (g.isReusable ? 'TEMPLATE' : 'FIRM-SPECIFIC') : undefined,
        });
      }
      return opts;
    }

    const firmIdLower = selectedFirm.firmId.toLowerCase();
    const assignedIds = new Set(firmAssignments.map((a) => a.dataGroupId));
    const eligibleOptions: DualListOption[] = approvedGroups
      .filter((g) => {
        const firmMatch =
          g.isReusable || (g.targetFirmId ?? '').trim().toLowerCase() === firmIdLower;
        if (!firmMatch) return false;
        if (assignedIds.has(g.id)) return true;
        return isScopeCompatibleWithPolicy(g.dataScope, firmVisibilityPolicy);
      })
      .map((g) => {
        const asnStatus = assignmentStatusByGroupId.get(g.id);
        const scopeLabel = getScopeMeta(g.dataScope).shortLabel;
        return {
          id: g.id,
          label: `${g.name} (v${g.version})`,
          sublabel: `${g.items.length} items · ${scopeLabel}${asnStatus ? ` · ${asnStatus}` : ''}`,
          badge: g.isReusable ? 'TEMPLATE' : 'FIRM-SPECIFIC',
        };
      });

    const includedIds = new Set(eligibleOptions.map((o) => o.id));
    for (const a of firmAssignments) {
      if (!includedIds.has(a.dataGroupId)) {
        includedIds.add(a.dataGroupId);
        const g = groupById.get(a.dataGroupId);
        eligibleOptions.push({
          id: a.dataGroupId,
          label: g ? `${g.name} (v${g.version})` : a.dataGroupName,
          sublabel: g
            ? `${g.items.length} items · ${a.status}`
            : `ID: ${a.dataGroupId} · ${a.status}`,
          badge: g ? (g.isReusable ? 'TEMPLATE' : 'FIRM-SPECIFIC') : undefined,
        });
      }
    }

    return eligibleOptions;
  }, [approvedGroups, selectedFirm, isReadOnly, firmAssignments, assignmentStatusByGroupId]);

  const handleToggleFirmCode = useCallback((code: string, checked: boolean) => {
    setCheckedFirmCodes((prev) =>
      checked ? (prev.includes(code) ? prev : [...prev, code]) : prev.filter((c) => c !== code)
    );
  }, []);

  const isCeilingDirty = useMemo(
    () =>
      !isReadOnly &&
      selectedFirm != null &&
      !areStringSetsEqual(checkedFirmCodes, initialCheckedFirmCodes),
    [isReadOnly, selectedFirm, checkedFirmCodes, initialCheckedFirmCodes]
  );

  const isDataGroupsDirty = useMemo(
    () =>
      !isReadOnly &&
      selectedFirm != null &&
      !areStringSetsEqual(selectedFirmGroupIds, initialFirmGroupIds),
    [isReadOnly, selectedFirm, selectedFirmGroupIds, initialFirmGroupIds]
  );

  const isSettingsDirty = useMemo(
    () =>
      !isReadOnly &&
      selectedFirm != null &&
      draftMakerCheckerEnabled !== initialMakerCheckerEnabled,
    [isReadOnly, selectedFirm, draftMakerCheckerEnabled, initialMakerCheckerEnabled]
  );

  const hasUnsavedChanges = isCeilingDirty || isDataGroupsDirty || isSettingsDirty;

  const dirtyTabNames = useMemo(() => {
    const names: string[] = [];
    if (isCeilingDirty) names.push('Entitlement Ceiling');
    if (isDataGroupsDirty) names.push('Data Groups');
    if (isSettingsDirty) names.push('Firm Settings');
    return names;
  }, [isCeilingDirty, isDataGroupsDirty, isSettingsDirty]);

  const firmDataGroupCount = useMemo(
    () => new Set(firmAssignments.map((a) => a.dataGroupId)).size,
    [firmAssignments]
  );

  const pendingDataGroupCount = useMemo(
    () =>
      new Set(
        firmAssignments
          .filter((a) => a.status === 'PENDING_APPROVAL')
          .map((a) => a.dataGroupId)
      ).size,
    [firmAssignments]
  );

  const pendingCeilingCount = useMemo(() => {
    if (!firmEntitlements) return 0;
    return new Set([
      ...firmEntitlements.pendingAdditions,
      ...(firmEntitlements.pendingRemovals ?? []),
    ]).size;
  }, [firmEntitlements]);

  const outOfCeilingCodes = useMemo(() => {
    if (!firmEntitlements) return [];
    const ceilingSet = new Set(firmEntitlements.eemsCeilingCodes);
    return Array.from(
      new Set([
        ...firmEntitlements.activeEntitlements,
        ...firmEntitlements.pendingAdditions,
        ...(firmEntitlements.pendingRemovals ?? []),
      ])
    )
      .filter((code) => !ceilingSet.has(code))
      .sort();
  }, [firmEntitlements]);

  const clearSelectedFirm = useCallback(() => {
    setSelectedFirm(null);
    setFirmEntitlements(null);
    setCheckedFirmCodes([]);
    setInitialCheckedFirmCodes([]);
    setFirmAssignments([]);
    setSelectedFirmGroupIds([]);
    setInitialFirmGroupIds([]);
    setDraftMakerCheckerEnabled(false);
    setInitialMakerCheckerEnabled(false);
    setPendingFirmSwitch(null);
    setPendingCloseConfirm(false);
    setIsDetailCollapsed(false);
  }, []);

  const handleRequestCloseDetail = useCallback(() => {
    if (hasUnsavedChanges) {
      setPendingFirmSwitch(null);
      setPendingCloseConfirm(true);
      setIsDetailCollapsed(false);
      return;
    }
    clearSelectedFirm();
  }, [hasUnsavedChanges, clearSelectedFirm]);

  const handleSelectFirm = useCallback(
    (firm: FirmSummary) => {
      if (firm.firmId === selectedFirm?.firmId) {
        if (isDetailCollapsed) {
          setIsDetailCollapsed(false);
        }
        return;
      }
      if (hasUnsavedChanges) {
        setPendingCloseConfirm(false);
        setPendingFirmSwitch(firm);
        setIsDetailCollapsed(false);
        return;
      }
      setPendingFirmSwitch(null);
      setPendingCloseConfirm(false);
      void loadFirmDetails(firm);
    },
    [selectedFirm, isDetailCollapsed, hasUnsavedChanges, loadFirmDetails]
  );

  const hasDetailPane = Boolean(selectedFirm || loadingDetail);
  const formattedUpdatedAt = selectedFirm ? formatUpdatedAt(selectedFirm.updatedAt) : null;

  return (
    <div className="space-y-4" data-testid="firm-settings-widget">
      {pendingFirmSwitch && (
        <UnsavedChangesBanner
          message={
            <>
              You have unsaved changes in <strong>{dirtyTabNames.join(', ')}</strong> for{' '}
              <code className="font-mono font-semibold">{selectedFirm?.firmId}</code>. Switch to{' '}
              <code className="font-mono font-semibold">{pendingFirmSwitch.firmId}</code> and
              discard those edits?
            </>
          }
          confirmLabel="Discard & Switch"
          onStay={() => setPendingFirmSwitch(null)}
          onConfirm={() => void loadFirmDetails(pendingFirmSwitch)}
        />
      )}

      {pendingCloseConfirm && (
        <UnsavedChangesBanner
          message={
            <>
              You have unsaved changes in <strong>{dirtyTabNames.join(', ')}</strong> for{' '}
              <code className="font-mono font-semibold">{selectedFirm?.firmId}</code>. Close the
              details panel and discard those edits?
            </>
          }
          confirmLabel="Discard & Close"
          onStay={() => setPendingCloseConfirm(false)}
          onConfirm={clearSelectedFirm}
        />
      )}

      <MasterDetailSplitLayout
        hasDetailPane={hasDetailPane}
        isDetailCollapsed={isDetailCollapsed}
        onCollapsedChange={setIsDetailCollapsed}
        onRequestCloseDetail={handleRequestCloseDetail}
        collapsedLabel={selectedFirm?.firmId ?? ''}
        hasUnsavedChanges={hasUnsavedChanges}
        splitterAriaLabel="Resize firm search and details panels"
        expandAriaLabel="Expand firm details panel"
        expandTitle="Expand firm details"
        closeAriaLabel="Close firm details panel"
        closeTitle="Close firm details"
        containerTestId="firm-settings-split-container"
        leftPaneTestId="firm-search-left-pane"
        splitterTestId="firm-detail-splitter"
        collapsedRailTestId="firm-detail-collapsed-rail"
        expandBtnTestId="expand-firm-detail-btn"
        closeCollapsedBtnTestId="close-collapsed-firm-detail-btn"
        leftPane={
          <>
          <form onSubmit={(e) => void executeSearch(e)} className="shrink-0 space-y-2">
            <label className="block text-xs font-semibold uppercase tracking-wide text-slate-600">
              Search External Client Firms by Firm ID or Firm Name (Min 3 Chars)
            </label>
            <div className="flex flex-wrap items-center gap-2">
              <input
                type="text"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder="e.g., FIRM_, Global, Apex, Liberty, Euro..."
                aria-label="Search firms"
                className="min-w-48 flex-1 rounded-lg border border-slate-300 bg-white px-3.5 py-2 text-sm text-slate-900 placeholder-slate-400 shadow-xs focus:border-indigo-600 focus:outline-none"
              />
              <button
                type="submit"
                disabled={searching}
                className="rounded-lg px-4 py-2 text-xs font-semibold text-white shadow-xs transition disabled:opacity-50"
                style={{ backgroundColor: 'var(--org-brand-primary)' }}
              >
                {searching ? 'Searching...' : 'Search'}
              </button>
              {query && (
                <button
                  type="button"
                  onClick={handleClearSearch}
                  className="rounded-lg border border-slate-300 bg-white px-3.5 py-2 text-xs font-semibold text-slate-700 hover:bg-slate-50"
                >
                  Clear
                </button>
              )}
            </div>
            {searchError && <p className="text-xs font-medium text-rose-700">{searchError}</p>}
            {localError && <p className="text-xs font-medium text-rose-700">{localError}</p>}
          </form>

          {/* Persistent 6-Column Search Results List (Horizontal + Vertical Scroll) */}
          {hasSearched && (
            <div className="mt-4 max-h-[calc(100vh-19rem)] min-h-0 flex-1 overflow-auto rounded-lg border border-slate-200">
              {results.length === 0 ? (
                <div className="px-4 py-6 text-center text-xs text-slate-500">
                  No matching firms found for &ldquo;{query.trim()}&rdquo;.
                </div>
              ) : (
                <table className="min-w-full divide-y divide-slate-200 text-left text-xs">
                  <thead className="sticky top-0 z-10 bg-slate-50 text-slate-600 shadow-[0_1px_0_0_rgb(226,232,240)]">
                    <tr>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">Firm ID</th>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">Firm Name</th>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">Region</th>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">EEMS Group</th>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">4-Eyes Policy</th>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">Status</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100 bg-white">
                    {results.map((f) => {
                      const isSelected = selectedFirm?.firmId === f.firmId;
                      return (
                        <tr
                          key={f.firmId}
                          aria-selected={isSelected}
                          onClick={() => handleSelectFirm(f)}
                          className={`cursor-pointer transition ${
                            isSelected ? 'bg-indigo-50/80' : 'hover:bg-slate-50'
                          }`}
                        >
                          <td className="whitespace-nowrap px-3 py-2.5 font-mono font-semibold text-indigo-700">
                            {f.firmId}
                          </td>
                          <td className="whitespace-nowrap px-3 py-2.5 font-medium text-slate-900">
                            {f.firmName}
                          </td>
                          <td className="whitespace-nowrap px-3 py-2.5 font-medium text-slate-700">
                            {f.region}
                          </td>
                          <td className="whitespace-nowrap px-3 py-2.5 font-mono text-slate-700">
                            {f.eemsGroup}
                          </td>
                          <td className="whitespace-nowrap px-3 py-2.5">
                            <StatusBadge
                              status={f.makerCheckerEnabled ? 'ACTIVE' : 'INFO'}
                              label={f.makerCheckerEnabled ? '4-Eyes ON' : '4-Eyes OFF'}
                            />
                          </td>
                          <td className="whitespace-nowrap px-3 py-2.5">
                            {f.active ? (
                              <StatusBadge status="ACTIVE" label="ACTIVE" />
                            ) : (
                              <StatusBadge status="DISABLED" />
                            )}
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              )}
            </div>
          )}
          </>
        }
        rightPane={
          <>
        {/* RIGHT PANE: Expanded Loading State */}
        {loadingDetail && (
          <div
            className="flex min-w-0 flex-1 items-start justify-between gap-3 rounded-xl border p-5 text-xs text-slate-500 shadow-xs"
            style={{
              backgroundColor: 'var(--org-surface-card)',
              borderColor: 'var(--org-border-color)',
            }}
            data-testid="firm-detail-right-pane"
          >
            <span>
              Loading settings, ceilings, and Data Groups for{' '}
              <code>{selectedFirm?.firmId}</code>...
            </span>
            <button
              type="button"
              onClick={() => setIsDetailCollapsed(true)}
              aria-expanded={true}
              aria-label="Collapse firm details panel"
              className="rounded-lg border border-slate-200 bg-slate-50 px-2.5 py-1 text-xs font-semibold text-slate-600 hover:bg-slate-100"
            >
              Collapse &raquo;
            </button>
          </div>
        )}

        {/* RIGHT PANE: Expanded Selected Firm Details */}
        {selectedFirm && firmEntitlements && !loadingDetail && !isDetailCollapsed && (
          <div
            className="@container flex min-w-0 flex-1 flex-col overflow-hidden rounded-xl border shadow-xs lg:max-h-[calc(100vh-12rem)]"
            style={{
              backgroundColor: 'var(--org-surface-card)',
              borderColor: 'var(--org-border-color)',
            }}
            data-testid="firm-detail-right-pane"
          >
            {/* Pinned Firm Summary Header */}
            <div className="shrink-0 border-b border-slate-200 p-5">
              <div className="flex flex-wrap items-start justify-between gap-3">
                <div className="min-w-0 flex-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <h3 className="text-base font-semibold text-slate-900">
                      {selectedFirm.firmName} (<code>{selectedFirm.firmId}</code>)
                    </h3>
                    <span className="rounded bg-indigo-50 px-2 py-0.5 text-xs font-semibold text-indigo-700">
                      {selectedFirm.region}
                    </span>
                    <code className="rounded bg-slate-100 px-2 py-0.5 font-mono text-[11px] font-semibold text-slate-700">
                      EEMS: {selectedFirm.eemsGroup}
                    </code>
                    <StatusBadge
                      status={selectedFirm.makerCheckerEnabled ? 'ACTIVE' : 'INFO'}
                      label={selectedFirm.makerCheckerEnabled ? '4-Eyes ON' : '4-Eyes OFF'}
                    />
                    {!selectedFirm.active && <StatusBadge status="DISABLED" />}
                  </div>
                  <p className="mt-1 text-xs text-slate-600">
                    EEMS Delegable Ceiling:{' '}
                    <strong>{firmEntitlements.eemsCeilingCodes.length}</strong> capabilities
                    {selectedFirm.updatedBy && (
                      <>
                        {' '}
                        &middot; Updated by <code>{selectedFirm.updatedBy}</code>
                      </>
                    )}
                    {formattedUpdatedAt && <> ({formattedUpdatedAt})</>}
                  </p>
                </div>

                {/* Right Panel Header Actions: Read-Only Badge, Collapse, Close */}
                <div className="flex shrink-0 items-center gap-1.5">
                  {isReadOnly && (
                    <span className="rounded bg-slate-100 px-2.5 py-1 text-xs font-medium text-slate-600">
                      Read-Only View
                    </span>
                  )}
                  <button
                    type="button"
                    onClick={() => setIsDetailCollapsed(true)}
                    aria-expanded={true}
                    aria-label="Collapse firm details panel"
                    title="Collapse details panel"
                    data-testid="collapse-firm-detail-btn"
                    className="inline-flex items-center gap-1 rounded-lg border border-slate-200 bg-slate-50 px-2.5 py-1 text-xs font-semibold text-slate-700 transition hover:border-slate-300 hover:bg-slate-100"
                  >
                    <span>Collapse</span>
                    <span aria-hidden="true">&raquo;</span>
                  </button>
                  <button
                    type="button"
                    onClick={handleRequestCloseDetail}
                    aria-label="Close firm details panel"
                    title="Close details and clear selection"
                    data-testid="close-firm-detail-btn"
                    className="inline-flex h-7 w-7 items-center justify-center rounded-lg border border-slate-200 bg-white text-sm font-semibold text-slate-500 transition hover:border-rose-200 hover:bg-rose-50 hover:text-rose-700"
                  >
                    &times;
                  </button>
                </div>
              </div>

              {/* Tab Bar */}
              <div
                role="tablist"
                aria-label="Firm settings and ceiling details"
                className="mt-4 flex flex-wrap gap-2"
              >
                <button
                  type="button"
                  role="tab"
                  id="tab-firm-ceiling"
                  aria-selected={activeTab === 'ceiling'}
                  aria-controls="panel-firm-ceiling"
                  onClick={() => setActiveTab('ceiling')}
                  className={`inline-flex items-center gap-2 rounded-lg px-3.5 py-2 text-xs font-semibold transition ${
                    activeTab === 'ceiling'
                      ? 'bg-slate-900 text-white'
                      : 'bg-slate-100 text-slate-700 hover:bg-slate-200'
                  }`}
                >
                  <span>Entitlement Ceiling</span>
                  <span
                    className={`rounded-full px-1.5 py-0.5 text-[10px] font-bold ${
                      activeTab === 'ceiling'
                        ? 'bg-white/20 text-white'
                        : 'bg-slate-200 text-slate-700'
                    }`}
                  >
                    {firmEntitlements.activeEntitlements.length}
                  </span>
                  {pendingCeilingCount > 0 && (
                    <span className="rounded-full bg-amber-100 px-1.5 py-0.5 text-[10px] font-bold text-amber-800">
                      {pendingCeilingCount} pending
                    </span>
                  )}
                  {outOfCeilingCodes.length > 0 && (
                    <span
                      className="rounded-full bg-rose-100 px-1.5 py-0.5 text-[10px] font-bold text-rose-800"
                      title="Active or pending entitlements outside current EEMS group ceiling"
                    >
                      {outOfCeilingCodes.length} drift
                    </span>
                  )}
                  {isCeilingDirty && (
                    <span
                      className="h-2 w-2 rounded-full bg-amber-400"
                      title="Unsaved changes"
                      aria-label="Unsaved changes"
                    />
                  )}
                </button>

                <button
                  type="button"
                  role="tab"
                  id="tab-firm-data-groups"
                  aria-selected={activeTab === 'data-groups'}
                  aria-controls="panel-firm-data-groups"
                  onClick={() => setActiveTab('data-groups')}
                  className={`inline-flex items-center gap-2 rounded-lg px-3.5 py-2 text-xs font-semibold transition ${
                    activeTab === 'data-groups'
                      ? 'bg-slate-900 text-white'
                      : 'bg-slate-100 text-slate-700 hover:bg-slate-200'
                  }`}
                >
                  <span>Data Groups</span>
                  <span
                    className={`rounded-full px-1.5 py-0.5 text-[10px] font-bold ${
                      activeTab === 'data-groups'
                        ? 'bg-white/20 text-white'
                        : 'bg-slate-200 text-slate-700'
                    }`}
                  >
                    {firmDataGroupCount}
                  </span>
                  {pendingDataGroupCount > 0 && (
                    <span className="rounded-full bg-amber-100 px-1.5 py-0.5 text-[10px] font-bold text-amber-800">
                      {pendingDataGroupCount} pending
                    </span>
                  )}
                  {isDataGroupsDirty && (
                    <span
                      className="h-2 w-2 rounded-full bg-amber-400"
                      title="Unsaved changes"
                      aria-label="Unsaved changes"
                    />
                  )}
                </button>

                <button
                  type="button"
                  role="tab"
                  id="tab-firm-settings"
                  aria-selected={activeTab === 'settings'}
                  aria-controls="panel-firm-settings"
                  onClick={() => setActiveTab('settings')}
                  className={`inline-flex items-center gap-2 rounded-lg px-3.5 py-2 text-xs font-semibold transition ${
                    activeTab === 'settings'
                      ? 'bg-slate-900 text-white'
                      : 'bg-slate-100 text-slate-700 hover:bg-slate-200'
                  }`}
                >
                  <span>Firm Settings</span>
                  <span
                    className={`rounded-full px-1.5 py-0.5 text-[10px] font-bold ${
                      activeTab === 'settings'
                        ? 'bg-white/20 text-white'
                        : 'bg-slate-200 text-slate-700'
                    }`}
                  >
                    {selectedFirm.makerCheckerEnabled ? 'ON' : 'OFF'}
                  </span>
                  {isSettingsDirty && (
                    <span
                      className="h-2 w-2 rounded-full bg-amber-400"
                      title="Unsaved changes"
                      aria-label="Unsaved changes"
                    />
                  )}
                </button>
              </div>
            </div>

            {/* Scrollable Active Tab Panel */}
            <div className="min-h-0 flex-1 overflow-y-auto p-5">
              {activeTab === 'ceiling' && (
                <div role="tabpanel" id="panel-firm-ceiling" aria-labelledby="tab-firm-ceiling">
                  <div className="flex flex-wrap items-start justify-between gap-3">
                    <div>
                      <h4 className="text-sm font-semibold text-slate-900">
                        Firm Fine-Grained Entitlement Ceiling (<code>firm_entitlements</code>)
                      </h4>
                      <p className="mt-0.5 text-xs text-slate-500">
                        {isReadOnly
                          ? `Read-only view of active, pending, and EEMS-bounded ceiling capabilities for ${selectedFirm.firmName}.`
                          : `Bounded strictly by EEMS Group ${firmEntitlements.eemsGroup} MFE-delegable ceiling (${firmEntitlements.eemsCeilingCodes.length} permitted capabilities).`}
                      </p>
                    </div>
                    {!isReadOnly && (
                      <button
                        type="button"
                        disabled={submitting}
                        onClick={() => void handleSubmitFirmCeiling()}
                        className="rounded-lg px-4 py-2 text-xs font-semibold text-white disabled:opacity-50"
                        style={{ backgroundColor: 'var(--org-brand-primary)' }}
                      >
                        Submit Ceiling for GIDA 4-Eyes Approval
                      </button>
                    )}
                  </div>

                  {firmEntitlements.pendingMakerId && (
                    <p className="mt-2 text-xs text-amber-800">
                      Pending ceiling changes submitted by maker{' '}
                      <code className="font-mono font-semibold">
                        {firmEntitlements.pendingMakerId}
                      </code>
                      .
                    </p>
                  )}

                  {outOfCeilingCodes.length > 0 && (
                    <div className="mt-3 rounded-lg border border-amber-200 bg-amber-50 px-3 py-2 text-xs text-amber-950">
                      <span className="font-semibold">
                        Blocked by EEMS Drift ({outOfCeilingCodes.length}):
                      </span>{' '}
                      These active or pending entitlements fall outside the firm&apos;s current
                      EEMS group ceiling (<code>{firmEntitlements.eemsGroup}</code>) and are
                      highlighted inline below:{' '}
                      <span className="inline-flex flex-wrap gap-1 align-middle">
                        {outOfCeilingCodes.map((code) => (
                          <code
                            key={code}
                            className="rounded border border-amber-300 bg-white px-1.5 py-0.5 font-mono text-[11px] font-semibold text-amber-900"
                          >
                            {code}
                          </code>
                        ))}
                      </span>
                    </div>
                  )}

                  <WorkflowEntitlementGrid
                    catalog={catalog}
                    eligibleCodes={firmEntitlements.eemsCeilingCodes}
                    activeCodes={firmEntitlements.activeEntitlements}
                    checkedCodes={
                      isReadOnly ? firmEntitlements.activeEntitlements : checkedFirmCodes
                    }
                    pendingAdditions={firmEntitlements.pendingAdditions}
                    pendingRemovals={firmEntitlements.pendingRemovals}
                    showIneligible
                    ineligibleBadgeLabel="Blocked by EEMS"
                    driftBadgeLabel="Blocked by EEMS (Drift)"
                    readOnly={isReadOnly}
                    disabled={submitting}
                    useContainerQuery
                    testId={
                      isReadOnly
                        ? 'it-support-firm-workflow-entitlements'
                        : 'firm-ceiling-workflow-entitlements'
                    }
                    onToggleCode={handleToggleFirmCode}
                  />
                </div>
              )}

              {activeTab === 'data-groups' && (
                <div
                  role="tabpanel"
                  id="panel-firm-data-groups"
                  aria-labelledby="tab-firm-data-groups"
                >
                  {firmVisibilityPolicy && (
                    <div
                      data-testid="firm-dg-visibility-banner"
                      className="mb-3 rounded-lg border border-indigo-100 bg-indigo-50/60 px-3 py-2 text-[11px] text-indigo-900"
                    >
                      <strong>Regional Policy ({firmVisibilityPolicy.region}</strong>
                      {firmVisibilityPolicy.legalEntityCode
                        ? ` · ${firmVisibilityPolicy.legalEntityCode}`
                        : ''}
                      <strong>):</strong> {formatVisibilitySummary(firmVisibilityPolicy)}
                    </div>
                  )}
                  <div className="mb-3 flex flex-wrap items-center justify-between gap-3">
                    <div>
                      <h4 className="text-sm font-semibold text-slate-900">
                        {isReadOnly
                          ? 'Firm Data Group Assignments'
                          : 'Assign Approved Data Groups to Client Firm'}
                      </h4>
                      <p className="text-xs text-slate-500">
                        {isReadOnly
                          ? 'Read-only view of Data Groups assigned or pending for this firm.'
                          : 'Shows Generic Templates plus Data Groups scoped specifically to this Client firm.'}
                      </p>
                    </div>
                    {!isReadOnly && (
                      <button
                        type="button"
                        disabled={submitting || firmGroupOptions.length === 0}
                        onClick={() => void handleAssignDataGroupsToFirm()}
                        className="rounded-lg px-4 py-2 text-xs font-semibold text-white disabled:opacity-50"
                        style={{ backgroundColor: 'var(--org-brand-primary)' }}
                      >
                        Submit Firm Data Group Assignment
                      </button>
                    )}
                  </div>

                  {!isReadOnly && firmAssignments.length > 0 && (
                    <p className="mb-2 text-[11px] text-slate-500">
                      Note: Only newly added Data Groups are submitted; removing already-assigned
                      groups from the right list does not revoke them yet.
                    </p>
                  )}

                  <DualListBuilder
                    availableLabel={
                      isReadOnly
                        ? 'Available Data Groups'
                        : 'Eligible Approved Data Groups'
                    }
                    assignedLabel={`Assigned / Pending for ${selectedFirm.firmName}`}
                    options={firmGroupOptions}
                    selectedIds={selectedFirmGroupIds}
                    onChange={isReadOnly ? () => {} : setSelectedFirmGroupIds}
                    readOnly={isReadOnly}
                    emptyAvailableText={
                      isReadOnly
                        ? 'All assigned groups are shown on the right'
                        : 'No additional eligible Data Groups available'
                    }
                    emptyAssignedText="No Data Groups assigned to this firm"
                  />
                </div>
              )}

              {activeTab === 'settings' && (
                <div
                  role="tabpanel"
                  id="panel-firm-settings"
                  aria-labelledby="tab-firm-settings"
                  className="space-y-4"
                >
                  <div className="flex flex-wrap items-start justify-between gap-3">
                    <div>
                      <h4 className="text-sm font-semibold text-slate-900">
                        Firm Maker/Checker Governance (<code>firm_settings</code>)
                      </h4>
                      <p className="mt-0.5 text-xs text-slate-500">
                        Controls whether <code>MFE_ADMIN_EXT</code> mutations inside{' '}
                        <strong>{selectedFirm.firmId}</strong> require local 4-eyes approval (
                        <code>SOD-02</code>) or activate immediately.
                      </p>
                    </div>
                    {!isReadOnly && (
                      <button
                        type="button"
                        disabled={submitting || !isSettingsDirty}
                        onClick={() => void handleSaveFirmSettings()}
                        className="rounded-lg px-4 py-2 text-xs font-semibold text-white disabled:opacity-50"
                        style={{ backgroundColor: 'var(--org-brand-primary)' }}
                      >
                        Save Firm Settings
                      </button>
                    )}
                  </div>

                  <div className="rounded-xl border border-slate-200 bg-slate-50/70 p-4">
                    <label
                      className={`flex items-start gap-3 ${
                        isReadOnly || submitting ? 'cursor-default' : 'cursor-pointer'
                      }`}
                    >
                      <input
                        type="checkbox"
                        disabled={isReadOnly || submitting}
                        checked={
                          isReadOnly ? selectedFirm.makerCheckerEnabled : draftMakerCheckerEnabled
                        }
                        onChange={(e) => {
                          if (!isReadOnly) {
                            setDraftMakerCheckerEnabled(e.target.checked);
                          }
                        }}
                        className="mt-0.5 h-4 w-4 rounded border-slate-300"
                      />
                      <div className="space-y-1">
                        <div className="flex flex-wrap items-center gap-2 text-xs font-semibold text-slate-900">
                          <span>
                            Firm Maker/Checker (<code>maker_checker_enabled</code>):{' '}
                            {(
                              isReadOnly
                                ? selectedFirm.makerCheckerEnabled
                                : draftMakerCheckerEnabled
                            )
                              ? 'ENABLED'
                              : 'DISABLED'}
                          </span>
                          {isReadOnly && (
                            <span className="font-normal text-slate-500">(Read-Only)</span>
                          )}
                          {isSettingsDirty && (
                            <span className="rounded bg-amber-100 px-1.5 py-0.5 text-[10px] font-bold text-amber-800">
                              Unsaved change
                            </span>
                          )}
                        </div>
                        <p className="text-xs text-slate-600">
                          {(
                            isReadOnly
                              ? selectedFirm.makerCheckerEnabled
                              : draftMakerCheckerEnabled
                          )
                            ? 'When ENABLED, external user entitlement delegations and Data Group subset changes by MFE_ADMIN_EXT enter PENDING_APPROVAL and must be approved by a distinct firm checker (SOD-02).'
                            : 'When DISABLED, external user entitlement delegations and Data Group subset changes by MFE_ADMIN_EXT activate immediately upon submission and are recorded to entitlement_audit_log.'}
                        </p>
                      </div>
                    </label>
                  </div>

                  {/* Governance Metadata Summary */}
                  <div className="grid grid-cols-1 gap-3 @md:grid-cols-2">
                    <div className="rounded-lg border border-slate-200 bg-white px-3.5 py-2.5 text-xs">
                      <div className="font-semibold uppercase tracking-wide text-slate-500">
                        Upstream EEMS Group
                      </div>
                      <div className="mt-1 font-mono font-semibold text-slate-900">
                        {selectedFirm.eemsGroup}
                      </div>
                    </div>
                    <div className="rounded-lg border border-slate-200 bg-white px-3.5 py-2.5 text-xs">
                      <div className="font-semibold uppercase tracking-wide text-slate-500">
                        Region &amp; Status
                      </div>
                      <div className="mt-1 flex items-center gap-2 font-semibold text-slate-900">
                        <span>{selectedFirm.region}</span>
                        <StatusBadge
                          status={selectedFirm.active ? 'ACTIVE' : 'DISABLED'}
                          label={selectedFirm.active ? 'ACTIVE' : 'DISABLED'}
                        />
                      </div>
                    </div>
                    <div className="rounded-lg border border-slate-200 bg-white px-3.5 py-2.5 text-xs">
                      <div className="font-semibold uppercase tracking-wide text-slate-500">
                        Last Updated By
                      </div>
                      <div className="mt-1 font-mono text-slate-800">
                        {selectedFirm.updatedBy || 'N/A'}
                      </div>
                    </div>
                    <div className="rounded-lg border border-slate-200 bg-white px-3.5 py-2.5 text-xs">
                      <div className="font-semibold uppercase tracking-wide text-slate-500">
                        Last Updated At
                      </div>
                      <div className="mt-1 text-slate-800">{formattedUpdatedAt ?? 'N/A'}</div>
                    </div>
                  </div>
                </div>
              )}
            </div>
          </div>
        )}
          </>
        }
      />
    </div>
  );
};
