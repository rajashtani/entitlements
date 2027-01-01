import React, { useCallback, useMemo, useRef, useState } from 'react';
import type { AdminApiClient } from '../api/adminApi';
import type {
  DataGroup,
  DataGroupAssignment,
  DataGroupVisibilityPolicy,
  DualListOption,
  EntitlementDefinition,
  UserEntitlementsResponse,
  UserSearchResult,
} from '../types/admin';
import {
  formatVisibilitySummary,
  getScopeMeta,
  isScopeCompatibleWithPolicy,
} from '../utils/dataGroupPolicy';
import { DualListBuilder } from './DualListBuilder';
import { StatusBadge } from './StatusBadge';
import { WorkflowEntitlementGrid } from './WorkflowEntitlementGrid';

export interface UserEntitlementDataGroupWidgetProps {
  api: AdminApiClient;
  mode: 'edit' | 'readonly';
  catalog: EntitlementDefinition[];
  approvedGroups: DataGroup[];
  onDataChanged?: () => Promise<void> | void;
  onNotify?: (banner: { type: 'success' | 'error'; text: string }) => void;
}

const MIN_CHARS = 3;
const ISOLATED_INTERNAL_ROLES = new Set(['MFE_ADMIN_BIZ', 'MFE_ADMIN_GIDA', 'IT_SUPPORT_RO']);
const DEFAULT_LEFT_PCT = 40;
const MIN_LEFT_PCT = 25;
const MAX_LEFT_PCT = 70;

type UserDetailTab = 'data-groups' | 'fine-grained' | 'eems';

function areStringSetsEqual(a: string[], b: string[]): boolean {
  const setA = Array.from(new Set(a)).sort();
  const setB = Array.from(new Set(b)).sort();
  if (setA.length !== setB.length) return false;
  for (let i = 0; i < setA.length; i += 1) {
    if (setA[i] !== setB[i]) return false;
  }
  return true;
}

/**
 * Shared User Search + Entitlements & Data Groups widget.
 * - Explicit Search trigger (Enter key or Search button; min 3 characters)
 * - Persistent results table showing Login ID, Name, Email, Firm Name/Unit, Type, Region, Status
 * - Used in editable mode by MFE_ADMIN_GIDA and in read-only mode (DualListBuilder readOnly) by IT_SUPPORT_RO
 */
export const UserEntitlementDataGroupWidget: React.FC<UserEntitlementDataGroupWidgetProps> = ({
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
  const [results, setResults] = useState<UserSearchResult[]>([]);
  const [hasSearched, setHasSearched] = useState(false);
  const [searching, setSearching] = useState(false);
  const [searchError, setSearchError] = useState<string | null>(null);

  // Selected user & detail state
  const [selectedUser, setSelectedUser] = useState<UserSearchResult | null>(null);
  const [userEntitlementDetail, setUserEntitlementDetail] =
    useState<UserEntitlementsResponse | null>(null);
  const [userVisibilityPolicy, setUserVisibilityPolicy] =
    useState<DataGroupVisibilityPolicy | null>(null);
  const [checkedUserCodes, setCheckedUserCodes] = useState<string[]>([]);
  const [initialCheckedUserCodes, setInitialCheckedUserCodes] = useState<string[]>([]);
  const [userAssignments, setUserAssignments] = useState<DataGroupAssignment[]>([]);
  const [selectedUserGroupIds, setSelectedUserGroupIds] = useState<string[]>([]);
  const [initialUserGroupIds, setInitialUserGroupIds] = useState<string[]>([]);
  const [activeTab, setActiveTab] = useState<UserDetailTab>('data-groups');
  const [pendingUserSwitch, setPendingUserSwitch] = useState<UserSearchResult | null>(null);
  const [pendingCloseConfirm, setPendingCloseConfirm] = useState(false);
  const [loadingDetail, setLoadingDetail] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [localError, setLocalError] = useState<string | null>(null);

  // Master-detail split & collapsible right panel state (in-memory)
  const splitContainerRef = useRef<HTMLDivElement | null>(null);
  const [leftWidthPct, setLeftWidthPct] = useState<number>(DEFAULT_LEFT_PCT);
  const [isDetailCollapsed, setIsDetailCollapsed] = useState(false);
  const [isDragging, setIsDragging] = useState(false);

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
      const items = await api.searchUsers(trimmed);
      setResults(items);
      setHasSearched(true);
    } catch (err) {
      setResults([]);
      setHasSearched(true);
      setSearchError(err instanceof Error ? err.message : 'Failed to search users');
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

  const loadUserDetails = useCallback(
    async (user: UserSearchResult) => {
      setSelectedUser(user);
      setPendingUserSwitch(null);
      setPendingCloseConfirm(false);
      setIsDetailCollapsed(false);
      setLoadingDetail(true);
      setLocalError(null);
      try {
        const [ent, asns, policy] = await Promise.all([
          api.getUserEntitlements(user.loginId),
          api.listAssignments({ userId: user.loginId }),
          api.getDataGroupVisibilityPolicy({ userId: user.loginId }),
        ]);
        setUserEntitlementDetail(ent);
        setUserVisibilityPolicy(policy);
        const assignableSet = new Set(ent.assignableCodes);
        const pendingRemovalsSet = new Set(ent.pendingRemovals ?? []);
        const nextCheckedCodes = Array.from(
          new Set([...ent.activeEntitlements, ...ent.pendingEntitlements])
        ).filter((code) => assignableSet.has(code) && !pendingRemovalsSet.has(code));
        setCheckedUserCodes(nextCheckedCodes);
        setInitialCheckedUserCodes(nextCheckedCodes);
        const userLevelAsns = asns.filter((a) => a.targetType === 'USER');
        setUserAssignments(userLevelAsns);
        const nextGroupIds = Array.from(new Set(userLevelAsns.map((a) => a.dataGroupId)));
        setSelectedUserGroupIds(nextGroupIds);
        setInitialUserGroupIds(nextGroupIds);
      } catch (err) {
        reportError(err instanceof Error ? err.message : 'Failed to load user details');
      } finally {
        setLoadingDetail(false);
      }
    },
    [api, reportError]
  );

  const handleAssignDataGroupsToUser = async () => {
    if (isReadOnly || !selectedUser) return;
    const existingSet = new Set(userAssignments.map((a) => a.dataGroupId));
    const newlySelected = Array.from(new Set(selectedUserGroupIds)).filter(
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
          targetType: 'USER',
          userId: selectedUser.loginId,
          dataGroupId: dgId,
        });
      }
      reportSuccess(
        `Submitted ${newlySelected.length} Data Group assignment(s) for user '${selectedUser.loginId}' to Pending Approvals.`
      );
      await Promise.all([loadUserDetails(selectedUser), onDataChanged?.()]);
    } catch (err) {
      reportError(err instanceof Error ? err.message : 'Failed to assign Data Group to user');
    } finally {
      setSubmitting(false);
    }
  };

  const handleSubmitInternalUserEntitlements = async () => {
    if (isReadOnly || !selectedUser) return;
    setSubmitting(true);
    try {
      await api.updateUserEntitlements(selectedUser.loginId, checkedUserCodes);
      reportSuccess(
        `Submitted internal fine-grained entitlements for '${selectedUser.loginId}' to Pending Approvals (SOD-02 required).`
      );
      await Promise.all([loadUserDetails(selectedUser), onDataChanged?.()]);
    } catch (err) {
      reportError(
        err instanceof Error ? err.message : 'Failed to submit internal user entitlements'
      );
    } finally {
      setSubmitting(false);
    }
  };

  const assignmentStatusByGroupId = useMemo(() => {
    const map = new Map<string, string>();
    for (const a of userAssignments) {
      map.set(a.dataGroupId, a.status);
    }
    return map;
  }, [userAssignments]);

  const userGroupOptions = useMemo((): DualListOption[] => {
    if (!selectedUser) return [];

    if (isReadOnly) {
      const groupById = new Map(approvedGroups.map((g) => [g.id, g]));
      const seen = new Set<string>();
      const opts: DualListOption[] = [];
      for (const a of userAssignments) {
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

    const userFirmLower = (selectedUser.externalFirm ?? '').trim().toLowerCase();
    const assignedIds = new Set(userAssignments.map((a) => a.dataGroupId));
    return approvedGroups
      .filter((g) => {
        const firmMatch =
          g.isReusable ||
          Boolean(userFirmLower && (g.targetFirmId ?? '').trim().toLowerCase() === userFirmLower);
        if (!firmMatch) return false;
        if (assignedIds.has(g.id)) return true;
        return isScopeCompatibleWithPolicy(g.dataScope, userVisibilityPolicy);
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
  }, [
    approvedGroups,
    selectedUser,
    isReadOnly,
    userAssignments,
    assignmentStatusByGroupId,
    userVisibilityPolicy,
  ]);

  const isIsolatedRole = Boolean(
    selectedUser?.role && ISOLATED_INTERNAL_ROLES.has(selectedUser.role.toUpperCase())
  );

  const handleToggleUserCode = useCallback((code: string, checked: boolean) => {
    setCheckedUserCodes((prev) =>
      checked ? (prev.includes(code) ? prev : [...prev, code]) : prev.filter((c) => c !== code)
    );
  }, []);

  const isDataGroupsDirty = useMemo(
    () =>
      !isReadOnly &&
      selectedUser != null &&
      !areStringSetsEqual(selectedUserGroupIds, initialUserGroupIds),
    [isReadOnly, selectedUser, selectedUserGroupIds, initialUserGroupIds]
  );

  const isFineGrainedDirty = useMemo(
    () =>
      !isReadOnly &&
      selectedUser?.userType === 'Internal' &&
      !isIsolatedRole &&
      !areStringSetsEqual(checkedUserCodes, initialCheckedUserCodes),
    [isReadOnly, selectedUser, isIsolatedRole, checkedUserCodes, initialCheckedUserCodes]
  );

  const hasUnsavedChanges = isDataGroupsDirty || isFineGrainedDirty;

  const dirtyTabNames = useMemo(() => {
    const names: string[] = [];
    if (isDataGroupsDirty) names.push('Data Groups');
    if (isFineGrainedDirty) names.push('Fine-Grained');
    return names;
  }, [isDataGroupsDirty, isFineGrainedDirty]);

  const dataGroupCount = useMemo(
    () => new Set(userAssignments.map((a) => a.dataGroupId)).size,
    [userAssignments]
  );

  const pendingFineGrainedCount = useMemo(() => {
    if (!userEntitlementDetail) return 0;
    return new Set([
      ...userEntitlementDetail.pendingEntitlements,
      ...(userEntitlementDetail.pendingRemovals ?? []),
    ]).size;
  }, [userEntitlementDetail]);

  const outOfScopeCodes = useMemo(() => {
    if (!userEntitlementDetail || selectedUser?.userType !== 'Internal') return [];
    const assignableSet = new Set(userEntitlementDetail.assignableCodes);
    return Array.from(
      new Set([
        ...userEntitlementDetail.activeEntitlements,
        ...userEntitlementDetail.pendingEntitlements,
        ...(userEntitlementDetail.pendingRemovals ?? []),
      ])
    )
      .filter((code) => !assignableSet.has(code))
      .sort();
  }, [userEntitlementDetail, selectedUser]);

  const eemsGroups = useMemo(
    () => userEntitlementDetail?.eemsGroups ?? selectedUser?.eemsGroups ?? [],
    [userEntitlementDetail, selectedUser]
  );

  const eemsEntitlementEntries = useMemo(() => {
    if (!userEntitlementDetail?.eemsEntitlements) return [];
    return Object.entries(userEntitlementDetail.eemsEntitlements).sort(([a], [b]) =>
      a.localeCompare(b)
    );
  }, [userEntitlementDetail]);

  const clearSelectedUser = useCallback(() => {
    setSelectedUser(null);
    setUserEntitlementDetail(null);
    setCheckedUserCodes([]);
    setInitialCheckedUserCodes([]);
    setUserAssignments([]);
    setSelectedUserGroupIds([]);
    setInitialUserGroupIds([]);
    setPendingUserSwitch(null);
    setPendingCloseConfirm(false);
    setIsDetailCollapsed(false);
  }, []);

  const handleRequestCloseDetail = useCallback(() => {
    if (hasUnsavedChanges) {
      setPendingUserSwitch(null);
      setPendingCloseConfirm(true);
      setIsDetailCollapsed(false);
      return;
    }
    clearSelectedUser();
  }, [hasUnsavedChanges, clearSelectedUser]);

  const handleSelectUser = useCallback(
    (user: UserSearchResult) => {
      if (user.loginId === selectedUser?.loginId) {
        if (isDetailCollapsed) {
          setIsDetailCollapsed(false);
        }
        return;
      }
      if (hasUnsavedChanges) {
        setPendingCloseConfirm(false);
        setPendingUserSwitch(user);
        setIsDetailCollapsed(false);
        return;
      }
      setPendingUserSwitch(null);
      setPendingCloseConfirm(false);
      void loadUserDetails(user);
    },
    [selectedUser, isDetailCollapsed, hasUnsavedChanges, loadUserDetails]
  );

  const clampLeftPct = useCallback(
    (pct: number) => Math.min(MAX_LEFT_PCT, Math.max(MIN_LEFT_PCT, pct)),
    []
  );

  const updateSplitFromClientX = useCallback(
    (clientX: number) => {
      const container = splitContainerRef.current;
      if (!container) return;
      const rect = container.getBoundingClientRect();
      if (rect.width <= 0) return;
      const rawPct = ((clientX - rect.left) / rect.width) * 100;
      setLeftWidthPct(clampLeftPct(rawPct));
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
        setLeftWidthPct(MIN_LEFT_PCT);
      } else if (e.key === 'End') {
        e.preventDefault();
        setLeftWidthPct(MAX_LEFT_PCT);
      } else if (e.key === 'Enter') {
        e.preventDefault();
        setIsDetailCollapsed((prev) => !prev);
      }
    },
    [clampLeftPct]
  );

  const hasDetailPane = Boolean(selectedUser || loadingDetail);

  return (
    <div className="space-y-4" data-testid="user-entitlement-dg-widget">
      {/* Unsaved Changes Confirmation Banner (User Switch) */}
      {pendingUserSwitch && (
        <div
          role="alert"
          className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-amber-300 bg-amber-50 px-4 py-3 text-xs text-amber-950 shadow-xs"
        >
          <span>
            You have unsaved changes in{' '}
            <strong>{dirtyTabNames.join(' and ')}</strong> for{' '}
            <code className="font-mono font-semibold">{selectedUser?.loginId}</code>. Switch to{' '}
            <code className="font-mono font-semibold">{pendingUserSwitch.loginId}</code> and discard
            those edits?
          </span>
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => setPendingUserSwitch(null)}
              className="rounded-lg border border-amber-300 bg-white px-3 py-1.5 font-semibold text-amber-900 hover:bg-amber-100"
            >
              Stay
            </button>
            <button
              type="button"
              onClick={() => void loadUserDetails(pendingUserSwitch)}
              className="rounded-lg bg-amber-700 px-3 py-1.5 font-semibold text-white hover:bg-amber-800"
            >
              Discard &amp; Switch
            </button>
          </div>
        </div>
      )}

      {/* Unsaved Changes Confirmation Banner (Close Detail Panel) */}
      {pendingCloseConfirm && (
        <div
          role="alert"
          className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-amber-300 bg-amber-50 px-4 py-3 text-xs text-amber-950 shadow-xs"
        >
          <span>
            You have unsaved changes in{' '}
            <strong>{dirtyTabNames.join(' and ')}</strong> for{' '}
            <code className="font-mono font-semibold">{selectedUser?.loginId}</code>. Close the
            details panel and discard those edits?
          </span>
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => setPendingCloseConfirm(false)}
              className="rounded-lg border border-amber-300 bg-white px-3 py-1.5 font-semibold text-amber-900 hover:bg-amber-100"
            >
              Stay
            </button>
            <button
              type="button"
              onClick={clearSelectedUser}
              className="rounded-lg bg-amber-700 px-3 py-1.5 font-semibold text-white hover:bg-amber-800"
            >
              Discard &amp; Close
            </button>
          </div>
        </div>
      )}

      {/* Master-Detail Split Workspace */}
      <div
        ref={splitContainerRef}
        style={{ '--left-split-pct': `${leftWidthPct}%` } as React.CSSProperties}
        className={`flex flex-col items-stretch ${
          hasDetailPane ? 'gap-4 lg:flex-row lg:gap-0' : ''
        } ${isDragging ? 'select-none' : ''}`}
        data-testid="user-entitlement-split-container"
      >
        {/* LEFT PANE: Search Form & Persistent 8-Column Results Table */}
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
          data-testid="user-search-left-pane"
        >
          <form onSubmit={(e) => void executeSearch(e)} className="shrink-0 space-y-2">
            <label className="block text-xs font-semibold uppercase tracking-wide text-slate-600">
              Search Users by Login ID, First Name, Last Name, Email, or Firm Name (Min 3 Chars)
            </label>
            <div className="flex flex-wrap items-center gap-2">
              <input
                type="text"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder="e.g., ops_clerk, Jane, Smith, @apex.com, Global..."
                aria-label="Search users"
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

          {/* Persistent 8-Column Search Results List (Horizontal + Vertical Scroll) */}
          {hasSearched && (
            <div className="mt-4 min-h-0 flex-1 overflow-auto rounded-lg border border-slate-200 max-h-[calc(100vh-19rem)]">
              {results.length === 0 ? (
                <div className="px-4 py-6 text-center text-xs text-slate-500">
                  No matching users found for &ldquo;{query.trim()}&rdquo;.
                </div>
              ) : (
                <table className="min-w-full divide-y divide-slate-200 text-left text-xs">
                  <thead className="sticky top-0 z-10 bg-slate-50 text-slate-600 shadow-[0_1px_0_0_rgb(226,232,240)]">
                    <tr>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">Login ID</th>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">First Name</th>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">Last Name</th>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">Email</th>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">
                        Firm Name / Unit
                      </th>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">Type</th>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">Region</th>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">Status</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100 bg-white">
                    {results.map((u) => {
                      const isSelected = selectedUser?.loginId === u.loginId;
                      const firmDisplay = u.firmName
                        ? u.externalFirm
                          ? `${u.firmName} (${u.externalFirm})`
                          : u.firmName
                        : u.externalFirm ?? u.functionalUnit ?? 'N/A';
                      return (
                        <tr
                          key={u.loginId}
                          aria-selected={isSelected}
                          onClick={() => handleSelectUser(u)}
                          className={`cursor-pointer transition ${
                            isSelected ? 'bg-indigo-50/80' : 'hover:bg-slate-50'
                          }`}
                        >
                          <td className="whitespace-nowrap px-3 py-2.5 font-mono font-semibold text-indigo-700">
                            {u.loginId}
                          </td>
                          <td className="whitespace-nowrap px-3 py-2.5 text-slate-900">
                            {u.firstName}
                          </td>
                          <td className="whitespace-nowrap px-3 py-2.5 text-slate-900">
                            {u.lastName}
                          </td>
                          <td className="whitespace-nowrap px-3 py-2.5 text-slate-600">
                            {u.email}
                          </td>
                          <td className="whitespace-nowrap px-3 py-2.5 text-slate-700">
                            {firmDisplay}
                          </td>
                          <td className="whitespace-nowrap px-3 py-2.5">
                            <StatusBadge
                              status={u.userType === 'Internal' ? 'INFO' : 'ACTIVE'}
                              label={u.userType}
                            />
                          </td>
                          <td className="whitespace-nowrap px-3 py-2.5 font-medium text-slate-700">
                            {u.region}
                          </td>
                          <td className="whitespace-nowrap px-3 py-2.5">
                            {u.isDisabled ? (
                              <StatusBadge status="DISABLED" />
                            ) : (
                              <StatusBadge status="ACTIVE" label="ACTIVE" />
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
        </div>

        {/* VERTICAL SPLITTER HANDLE (Desktop lg+ when detail panel is open & expanded) */}
        {hasDetailPane && !isDetailCollapsed && (
          <div
            role="separator"
            aria-orientation="vertical"
            aria-label="Resize user search and details panels"
            aria-valuenow={Math.round(leftWidthPct)}
            aria-valuemin={MIN_LEFT_PCT}
            aria-valuemax={MAX_LEFT_PCT}
            tabIndex={0}
            title="Drag to resize panels (double-click to reset)"
            data-testid="user-detail-splitter"
            onPointerDown={handleSplitterPointerDown}
            onPointerMove={handleSplitterPointerMove}
            onPointerUp={handleSplitterPointerUp}
            onPointerCancel={handleSplitterPointerUp}
            onDoubleClick={() => setLeftWidthPct(DEFAULT_LEFT_PCT)}
            onKeyDown={handleSplitterKeyDown}
            className="group relative hidden w-4 shrink-0 cursor-col-resize items-center justify-center focus:outline-none lg:flex"
          >
            {/* Full-height subtle guide line */}
            <div
              className={`h-full w-px transition-colors ${
                isDragging
                  ? 'bg-indigo-500'
                  : 'bg-slate-200 group-hover:bg-indigo-400 group-focus-visible:bg-indigo-500'
              }`}
            />
            {/* Center pill grip */}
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

        {/* RIGHT PANE: Collapsed Vertical Rail */}
        {hasDetailPane && isDetailCollapsed && (
          <div
            className="flex items-center justify-between gap-2 rounded-xl border px-3 py-2.5 shadow-xs lg:ml-3 lg:w-11 lg:shrink-0 lg:flex-col lg:justify-start lg:px-1.5 lg:py-3"
            style={{
              backgroundColor: 'var(--org-surface-card)',
              borderColor: 'var(--org-border-color)',
            }}
            data-testid="user-detail-collapsed-rail"
          >
            <button
              type="button"
              onClick={() => setIsDetailCollapsed(false)}
              aria-expanded={false}
              aria-label="Expand user details panel"
              title="Expand user details"
              data-testid="expand-user-detail-btn"
              className="inline-flex h-7 w-7 items-center justify-center rounded-lg border border-slate-200 bg-slate-50 text-xs font-bold text-slate-700 transition hover:border-indigo-300 hover:bg-indigo-50 hover:text-indigo-700"
            >
              &laquo;
            </button>

            <button
              type="button"
              onClick={() => setIsDetailCollapsed(false)}
              title={`Expand details for ${selectedUser?.loginId ?? ''}${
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
              <span className="truncate font-mono text-xs font-semibold text-slate-700 lg:max-h-56 lg:[writing-mode:vertical-rl]">
                {selectedUser?.loginId}
              </span>
            </button>

            <button
              type="button"
              onClick={handleRequestCloseDetail}
              aria-label="Close user details panel"
              title="Close user details"
              data-testid="close-collapsed-user-detail-btn"
              className="inline-flex h-7 w-7 items-center justify-center rounded-lg text-sm font-semibold text-slate-400 transition hover:bg-rose-50 hover:text-rose-700"
            >
              &times;
            </button>
          </div>
        )}

        {/* RIGHT PANE: Expanded Loading State */}
        {loadingDetail && !isDetailCollapsed && (
          <div
            className="flex min-w-0 flex-1 items-start justify-between gap-3 rounded-xl border p-5 text-xs text-slate-500 shadow-xs"
            style={{
              backgroundColor: 'var(--org-surface-card)',
              borderColor: 'var(--org-border-color)',
            }}
            data-testid="user-detail-right-pane"
          >
            <span>
              Loading entitlements and Data Groups for <code>{selectedUser?.loginId}</code>...
            </span>
            <button
              type="button"
              onClick={() => setIsDetailCollapsed(true)}
              aria-expanded={true}
              aria-label="Collapse user details panel"
              className="rounded-lg border border-slate-200 bg-slate-50 px-2.5 py-1 text-xs font-semibold text-slate-600 hover:bg-slate-100"
            >
              Collapse &raquo;
            </button>
          </div>
        )}

        {/* RIGHT PANE: Expanded Selected User Details */}
        {selectedUser && userEntitlementDetail && !loadingDetail && !isDetailCollapsed && (
          <div
            className="@container flex min-w-0 flex-1 flex-col overflow-hidden rounded-xl border shadow-xs lg:max-h-[calc(100vh-12rem)]"
            style={{
              backgroundColor: 'var(--org-surface-card)',
              borderColor: 'var(--org-border-color)',
            }}
            data-testid="user-detail-right-pane"
          >
            {/* Pinned User Summary Header */}
            <div className="shrink-0 border-b border-slate-200 p-5">
              <div className="flex flex-wrap items-start justify-between gap-3">
                <div className="min-w-0 flex-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <h3 className="text-base font-semibold text-slate-900">
                      {selectedUser.firstName} {selectedUser.lastName} (
                      <code>{selectedUser.loginId}</code>)
                    </h3>
                    <StatusBadge
                      status={selectedUser.userType === 'Internal' ? 'INFO' : 'ACTIVE'}
                      label={selectedUser.userType}
                    />
                    {selectedUser.role && (
                      <span className="rounded bg-slate-100 px-2 py-0.5 font-mono text-[11px] font-semibold text-slate-700">
                        {selectedUser.role}
                      </span>
                    )}
                    {userEntitlementDetail.isDisabled && <StatusBadge status="DISABLED" />}
                  </div>
                  <p className="mt-1 text-xs text-slate-600">
                    {selectedUser.email} &middot; Region: <strong>{selectedUser.region}</strong>{' '}
                    &middot;{' '}
                    {selectedUser.externalFirm
                      ? `Firm: ${selectedUser.firmName ? `${selectedUser.firmName} (${selectedUser.externalFirm})` : selectedUser.externalFirm}`
                      : `FunctionalUnit: ${selectedUser.functionalUnit ?? 'N/A'}`}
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
                    aria-label="Collapse user details panel"
                    title="Collapse details panel"
                    data-testid="collapse-user-detail-btn"
                    className="inline-flex items-center gap-1 rounded-lg border border-slate-200 bg-slate-50 px-2.5 py-1 text-xs font-semibold text-slate-700 transition hover:border-slate-300 hover:bg-slate-100"
                  >
                    <span>Collapse</span>
                    <span aria-hidden="true">&raquo;</span>
                  </button>
                  <button
                    type="button"
                    onClick={handleRequestCloseDetail}
                    aria-label="Close user details panel"
                    title="Close details and clear selection"
                    data-testid="close-user-detail-btn"
                    className="inline-flex h-7 w-7 items-center justify-center rounded-lg border border-slate-200 bg-white text-sm font-semibold text-slate-500 transition hover:border-rose-200 hover:bg-rose-50 hover:text-rose-700"
                  >
                    &times;
                  </button>
                </div>
              </div>

              {/* Tab Bar */}
              <div
                role="tablist"
                aria-label="User entitlement details"
                className="mt-4 flex flex-wrap gap-2"
              >
                <button
                  type="button"
                  role="tab"
                  id="tab-data-groups"
                  aria-selected={activeTab === 'data-groups'}
                  aria-controls="panel-data-groups"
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
                    {dataGroupCount}
                  </span>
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
                  id="tab-fine-grained"
                  aria-selected={activeTab === 'fine-grained'}
                  aria-controls="panel-fine-grained"
                  onClick={() => setActiveTab('fine-grained')}
                  className={`inline-flex items-center gap-2 rounded-lg px-3.5 py-2 text-xs font-semibold transition ${
                    activeTab === 'fine-grained'
                      ? 'bg-slate-900 text-white'
                      : 'bg-slate-100 text-slate-700 hover:bg-slate-200'
                  }`}
                >
                  <span>Fine-Grained</span>
                  <span
                    className={`rounded-full px-1.5 py-0.5 text-[10px] font-bold ${
                      activeTab === 'fine-grained'
                        ? 'bg-white/20 text-white'
                        : 'bg-slate-200 text-slate-700'
                    }`}
                  >
                    {userEntitlementDetail.activeEntitlements.length}
                  </span>
                  {pendingFineGrainedCount > 0 && (
                    <span className="rounded-full bg-amber-100 px-1.5 py-0.5 text-[10px] font-bold text-amber-800">
                      {pendingFineGrainedCount} pending
                    </span>
                  )}
                  {outOfScopeCodes.length > 0 && (
                    <span
                      className="rounded-full bg-rose-100 px-1.5 py-0.5 text-[10px] font-bold text-rose-800"
                      title="Active or pending entitlements outside current EEMS scope"
                    >
                      {outOfScopeCodes.length} drift
                    </span>
                  )}
                  {isFineGrainedDirty && (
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
                  id="tab-eems"
                  aria-selected={activeTab === 'eems'}
                  aria-controls="panel-eems"
                  onClick={() => setActiveTab('eems')}
                  className={`inline-flex items-center gap-2 rounded-lg px-3.5 py-2 text-xs font-semibold transition ${
                    activeTab === 'eems'
                      ? 'bg-slate-900 text-white'
                      : 'bg-slate-100 text-slate-700 hover:bg-slate-200'
                  }`}
                >
                  <span>EEMS (Read-Only)</span>
                  <span
                    className={`rounded-full px-1.5 py-0.5 text-[10px] font-bold ${
                      activeTab === 'eems'
                        ? 'bg-white/20 text-white'
                        : 'bg-slate-200 text-slate-700'
                    }`}
                  >
                    {eemsGroups.length}
                  </span>
                </button>
              </div>
            </div>

            {/* Scrollable Active Tab Panel */}
            <div className="min-h-0 flex-1 overflow-y-auto p-5">
              {activeTab === 'data-groups' && (
                <div role="tabpanel" id="panel-data-groups" aria-labelledby="tab-data-groups">
                  {userVisibilityPolicy && (
                    <div
                      data-testid="user-dg-visibility-banner"
                      className="mb-3 rounded-lg border border-indigo-100 bg-indigo-50/60 px-3 py-2 text-[11px] text-indigo-900"
                    >
                      <strong>
                        Regional Policy ({userVisibilityPolicy.region} · {userVisibilityPolicy.userType}
                      </strong>
                      {userVisibilityPolicy.legalEntityCode
                        ? ` · ${userVisibilityPolicy.legalEntityCode}`
                        : ''}
                      <strong>):</strong> {formatVisibilitySummary(userVisibilityPolicy)}
                    </div>
                  )}
                  <div className="mb-3 flex flex-wrap items-center justify-between gap-3">
                    <div>
                      <h4 className="text-sm font-semibold text-slate-900">
                        User Data Group Assignment
                      </h4>
                      <p className="text-xs text-slate-500">
                        {isReadOnly
                          ? 'Read-only view of Data Groups assigned or pending for this user.'
                          : selectedUser.userType === 'Internal'
                            ? 'Assigning Generic Template Data Groups to Internal user.'
                            : `Assigning Generic Template or ${selectedUser.externalFirm ?? 'firm'}-scoped Data Groups to user.`}
                      </p>
                    </div>
                    {!isReadOnly && (
                      <button
                        type="button"
                        disabled={submitting || userGroupOptions.length === 0}
                        onClick={() => void handleAssignDataGroupsToUser()}
                        className="rounded-lg px-4 py-2 text-xs font-semibold text-white disabled:opacity-50"
                        style={{ backgroundColor: 'var(--org-brand-primary)' }}
                      >
                        Submit User Data Group Assignment
                      </button>
                    )}
                  </div>

                  {!isReadOnly && userAssignments.length > 0 && (
                    <p className="mb-2 text-[11px] text-slate-500">
                      Note: Only newly added Data Groups are submitted; removing already-assigned
                      groups from the right list does not revoke them yet.
                    </p>
                  )}

                  <DualListBuilder
                    availableLabel={
                      isReadOnly ? 'Available Data Groups' : 'Eligible Approved Data Groups'
                    }
                    assignedLabel={`Assigned / Pending for ${selectedUser.loginId}`}
                    options={userGroupOptions}
                    selectedIds={selectedUserGroupIds}
                    onChange={isReadOnly ? () => {} : setSelectedUserGroupIds}
                    readOnly={isReadOnly}
                    emptyAvailableText={
                      isReadOnly
                        ? 'All assigned groups are shown on the right'
                        : 'No additional eligible Data Groups available'
                    }
                    emptyAssignedText="No Data Groups assigned to this user"
                  />
                </div>
              )}

              {activeTab === 'fine-grained' && (
                <div role="tabpanel" id="panel-fine-grained" aria-labelledby="tab-fine-grained">
                  {selectedUser.userType === 'Internal' ? (
                    <>
                      <div className="flex flex-wrap items-center justify-between gap-3">
                        <div>
                          <h4 className="text-sm font-semibold text-slate-900">
                            Internal User Fine-Grained Entitlements (<code>user_entitlements</code>)
                          </h4>
                          <p className="text-xs text-slate-500">
                            {isReadOnly
                              ? 'Read-only view of assignable and active workflow entitlements.'
                              : isIsolatedRole
                                ? `SOD-03 Isolation: Transactional entitlements cannot be granted to ${selectedUser.role}.`
                                : 'Day-to-day GIDA administration of canonical workflow actions for internal personnel (Mandatory SOD-02).'}
                          </p>
                        </div>
                        {!isReadOnly && (
                          <button
                            type="button"
                            disabled={submitting || isIsolatedRole}
                            onClick={() => void handleSubmitInternalUserEntitlements()}
                            className="rounded-lg px-4 py-2 text-xs font-semibold text-white disabled:opacity-50"
                            style={{ backgroundColor: 'var(--org-brand-primary)' }}
                          >
                            Submit Internal Entitlements for Approval
                          </button>
                        )}
                      </div>

                      <p className="mt-3 text-xs text-slate-600">
                        Eligible entitlements are gated by the user&apos;s EEMS modules.{' '}
                        <button
                          type="button"
                          onClick={() => setActiveTab('eems')}
                          className="font-semibold text-indigo-700 underline-offset-2 hover:underline"
                        >
                          View EEMS (Read-Only) &rarr;
                        </button>
                      </p>

                      {outOfScopeCodes.length > 0 && (
                        <div className="mt-3 rounded-lg border border-amber-200 bg-amber-50 px-3 py-2 text-xs text-amber-950">
                          <span className="font-semibold">
                            Out of current EEMS scope ({outOfScopeCodes.length}):
                          </span>{' '}
                          These active or pending entitlements are outside the user&apos;s current
                          assignable EEMS modules and are highlighted inline as disabled items in
                          their workflow card below:{' '}
                          <span className="inline-flex flex-wrap gap-1 align-middle">
                            {outOfScopeCodes.map((code) => (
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
                        eligibleCodes={userEntitlementDetail.assignableCodes}
                        activeCodes={userEntitlementDetail.activeEntitlements}
                        checkedCodes={
                          isReadOnly ? userEntitlementDetail.activeEntitlements : checkedUserCodes
                        }
                        pendingAdditions={userEntitlementDetail.pendingEntitlements}
                        pendingRemovals={userEntitlementDetail.pendingRemovals ?? []}
                        showIneligible={false}
                        driftBadgeLabel="Out of EEMS Scope"
                        readOnly={isReadOnly}
                        disabled={submitting || isIsolatedRole}
                        useContainerQuery
                        emptyText="No assignable workflow entitlements for this user's EEMS modules."
                        testId="internal-user-workflow-entitlements"
                        onToggleCode={handleToggleUserCode}
                      />
                    </>
                  ) : (
                    <div>
                      <h4 className="text-sm font-semibold text-slate-900">
                        External User Fine-Grained Entitlements (Managed by{' '}
                        <code>MFE_ADMIN_EXT</code>)
                      </h4>
                      <p className="mt-1 text-xs text-slate-500">
                        {isReadOnly
                          ? 'Read-only view of active, pending, and firm-ceiling entitlements for this external user.'
                          : "GIDA sets the firm's ceiling under Firm Setup; the client firm's MFE_ADMIN_EXT delegates individual user entitlements within that ceiling."}
                      </p>
                      {userEntitlementDetail.activeEntitlements.length === 0 &&
                        pendingFineGrainedCount === 0 && (
                          <p className="mt-2 text-xs text-slate-500">
                            Currently on <strong>Baseline View only</strong> (no active or pending
                            elevations within the firm&apos;s ceiling).
                          </p>
                        )}
                      <WorkflowEntitlementGrid
                        catalog={catalog}
                        eligibleCodes={userEntitlementDetail.assignableCodes}
                        activeCodes={userEntitlementDetail.activeEntitlements}
                        checkedCodes={userEntitlementDetail.activeEntitlements}
                        pendingAdditions={userEntitlementDetail.pendingEntitlements}
                        pendingRemovals={userEntitlementDetail.pendingRemovals ?? []}
                        showIneligible
                        ineligibleBadgeLabel="Outside Firm Ceiling"
                        driftBadgeLabel="Outside Firm Ceiling (Drift)"
                        readOnly
                        useContainerQuery
                        testId="external-user-workflow-entitlements"
                      />
                    </div>
                  )}
                </div>
              )}

              {activeTab === 'eems' && (
                <div
                  role="tabpanel"
                  id="panel-eems"
                  aria-labelledby="tab-eems"
                  className="space-y-5"
                >
                  <div>
                    <h4 className="text-sm font-semibold text-slate-900">
                      EEMS Assigned Entitlements (Read-Only)
                    </h4>
                    <p className="mt-1 text-xs text-slate-500">
                      Upstream groups and module actions provided by EEMS. These cannot be edited or
                      submitted for Maker-Checker approval here.
                    </p>
                  </div>

                  {/* Assigned EEMS Groups */}
                  <div>
                    <h5 className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-600">
                      Assigned EEMS Groups ({eemsGroups.length})
                    </h5>
                    {eemsGroups.length === 0 ? (
                      <p className="rounded-lg border border-dashed border-slate-200 bg-slate-50 px-3 py-2.5 text-xs text-slate-500">
                        No EEMS groups assigned to this user.
                      </p>
                    ) : (
                      <div className="flex flex-wrap gap-2">
                        {eemsGroups.map((group) => (
                          <code
                            key={group}
                            className="rounded border border-slate-200 bg-slate-50 px-2.5 py-1 font-mono text-xs font-semibold text-slate-800"
                          >
                            {group}
                          </code>
                        ))}
                      </div>
                    )}
                  </div>

                  {/* Resolved EEMS Modules & Actions */}
                  <div>
                    <h5 className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-600">
                      Resolved EEMS Modules &amp; Actions ({eemsEntitlementEntries.length})
                    </h5>
                    {eemsEntitlementEntries.length === 0 ? (
                      <p className="rounded-lg border border-dashed border-slate-200 bg-slate-50 px-3 py-2.5 text-xs text-slate-500">
                        No EEMS module actions returned for this user.
                        {selectedUser.userType === 'Internal' &&
                          ' Note: When no EEMS modules are present, the backend currently falls back to exposing all catalog entitlements as assignable.'}
                      </p>
                    ) : (
                      <div className="overflow-x-auto rounded-lg border border-slate-200">
                        <table className="min-w-full divide-y divide-slate-200 text-left text-xs">
                          <thead className="bg-slate-50 text-slate-600">
                            <tr>
                              <th className="px-3 py-2 font-semibold">Module</th>
                              <th className="px-3 py-2 font-semibold">Actions</th>
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-slate-100 bg-white">
                            {eemsEntitlementEntries.map(([moduleName, actions]) => (
                              <tr key={moduleName}>
                                <td className="whitespace-nowrap px-3 py-2 font-mono font-semibold text-slate-800">
                                  {moduleName}
                                </td>
                                <td className="px-3 py-2">
                                  {actions.length === 0 ? (
                                    <span className="text-slate-400">None</span>
                                  ) : (
                                    <div className="flex flex-wrap gap-1.5">
                                      {actions.map((action) => (
                                        <code
                                          key={`${moduleName}-${action}`}
                                          className="rounded border border-indigo-200 bg-indigo-50 px-2 py-0.5 font-mono text-[11px] font-medium text-indigo-800"
                                        >
                                          {action}
                                        </code>
                                      ))}
                                    </div>
                                  )}
                                </td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    )}
                  </div>
                </div>
              )}
            </div>
          </div>
        )}
      </div>
    </div>
  );
};
