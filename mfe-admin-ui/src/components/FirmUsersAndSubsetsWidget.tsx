import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { AdminApiClient } from '../api/adminApi';
import type {
  DataGroup,
  DataGroupAssignment,
  DataGroupVisibilityPolicy,
  DualListOption,
  EntitlementDefinition,
  FirmEntitlementsResponse,
  FirmSummary,
  StaticDataType,
  UserEntitlementsResponse,
  UserSearchResult,
} from '../types/admin';
import {
  allowedTypesForScope,
  formatVisibilitySummary,
} from '../utils/dataGroupPolicy';
import {
  DATA_GROUP_ENTITIES,
  DataGroupEntityTab,
  getEntityMeta,
} from './DataGroupEntityTab';
import { StatusBadge } from './StatusBadge';
import { WorkflowEntitlementGrid } from './WorkflowEntitlementGrid';

export interface FirmUsersAndSubsetsWidgetProps {
  api: AdminApiClient;
  loginId: string;
  externalFirm: string;
  firmUsers: UserSearchResult[];
  loadingUsers?: boolean;
  firmSettings: FirmSummary | null;
  firmCeiling: FirmEntitlementsResponse | null;
  firmGroups: DataGroup[];
  catalog: EntitlementDefinition[];
  mode?: 'edit' | 'readonly';
  submittingExternal?: boolean;
  onRequestDisableUser?: (user: UserSearchResult) => void;
  onDataChanged?: () => Promise<void> | void;
  onNotify?: (banner: { type: 'success' | 'error'; text: string }) => void;
}

const MIN_CHARS = 3;
const DEFAULT_LEFT_PCT = 40;
const MIN_LEFT_PCT = 25;
const MAX_LEFT_PCT = 70;

export type FirmUserDetailTab = 'entitlements' | 'subsets' | 'access';

function areStringSetsEqual(a: string[], b: string[]): boolean {
  const setA = Array.from(new Set(a)).sort();
  const setB = Array.from(new Set(b)).sort();
  if (setA.length !== setB.length) return false;
  for (let i = 0; i < setA.length; i += 1) {
    if (setA[i] !== setB[i]) return false;
  }
  return true;
}

function normalizeAssignmentSubsetIds(
  group: DataGroup,
  assignment: DataGroupAssignment
): string[] {
  const validGroupIds = new Set(group.items.map((it) => it.staticDataId));
  if (assignment.subsetItemIds.length > 0) {
    return Array.from(
      new Set(assignment.subsetItemIds.filter((itemId) => validGroupIds.has(itemId)))
    );
  }
  return group.items.map((it) => it.staticDataId);
}

function resolveGroupSubsetItems(
  group: DataGroup,
  userAssignments: DataGroupAssignment[]
): string[] {
  const matching = userAssignments.filter((a) => a.dataGroupId === group.id);
  if (matching.length === 0) return [];

  // Prefer PENDING_APPROVAL proposal if present; otherwise fall back to ACTIVE assignment
  const preferred =
    matching.find((a) => a.status === 'PENDING_APPROVAL') ??
    matching.find((a) => a.status === 'ACTIVE') ??
    matching[matching.length - 1];

  return normalizeAssignmentSubsetIds(group, preferred);
}

function buildSubsetsByGroupMap(
  firmGroups: DataGroup[],
  userAssignments: DataGroupAssignment[]
): Record<string, string[]> {
  const map: Record<string, string[]> = {};
  for (const group of firmGroups) {
    map[group.id] = resolveGroupSubsetItems(group, userAssignments);
  }
  return map;
}

/**
 * Tenant-scoped Firm Users & Subsets Master-Detail widget for MFE_ADMIN_EXT.
 * - Pre-loaded firm user roster on load (Option B) with explicit Search (min 3 chars) + Clear
 * - Persistent sticky-header results table showing Login ID, Name, Email, Entitlements, Status
 * - Resizable Master-Detail Split Layout (default 40% left, 25%–70% bounds) with pointer + keyboard splitter
 * - Collapsible Right Detail Panel / Slim w-11 Vertical Rail + Container-Query Sub-Tabs + Dirty-State Protection
 */
export const FirmUsersAndSubsetsWidget: React.FC<FirmUsersAndSubsetsWidgetProps> = ({
  api,
  loginId,
  externalFirm,
  firmUsers,
  loadingUsers = false,
  firmSettings,
  firmCeiling,
  firmGroups,
  catalog,
  mode = 'edit',
  submittingExternal = false,
  onRequestDisableUser,
  onDataChanged,
  onNotify,
}) => {
  const isReadOnly = mode === 'readonly';
  const firmDisplayName = firmSettings?.firmName ?? externalFirm;
  const makerCheckerOn = firmSettings?.makerCheckerEnabled ?? false;

  // Search & pre-loaded roster state (Option B)
  const [query, setQuery] = useState('');
  const [activeSearchQuery, setActiveSearchQuery] = useState<string | null>(null);
  const [searchResults, setSearchResults] = useState<UserSearchResult[]>([]);
  const [searching, setSearching] = useState(false);
  const [searchError, setSearchError] = useState<string | null>(null);
  const [localError, setLocalError] = useState<string | null>(null);

  // Selected user, loaded details & baseline/draft state
  const [selectedUser, setSelectedUser] = useState<UserSearchResult | null>(null);
  const [userDetail, setUserDetail] = useState<UserEntitlementsResponse | null>(null);
  const [checkedUserCodes, setCheckedUserCodes] = useState<string[]>([]);
  const [initialCheckedUserCodes, setInitialCheckedUserCodes] = useState<string[]>([]);
  const [userAssignments, setUserAssignments] = useState<DataGroupAssignment[]>([]);
  const [selectedDataGroupId, setSelectedDataGroupId] = useState<string>('');
  const [activeSubsetEntityTab, setActiveSubsetEntityTab] = useState<StaticDataType>('PRODUCT');
  const [firmVisibilityPolicy, setFirmVisibilityPolicy] =
    useState<DataGroupVisibilityPolicy | null>(null);
  const [draftSubsetsByGroupId, setDraftSubsetsByGroupId] = useState<Record<string, string[]>>({});
  const [initialSubsetsByGroupId, setInitialSubsetsByGroupId] = useState<Record<string, string[]>>(
    {}
  );
  const [activeTab, setActiveTab] = useState<FirmUserDetailTab>('entitlements');
  const [pendingUserSwitch, setPendingUserSwitch] = useState<UserSearchResult | null>(null);
  const [pendingCloseConfirm, setPendingCloseConfirm] = useState(false);
  const [loadingDetail, setLoadingDetail] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const loadSeqRef = useRef(0);

  // Master-detail split & collapsible right panel state (in-memory)
  const splitContainerRef = useRef<HTMLDivElement | null>(null);
  const [leftWidthPct, setLeftWidthPct] = useState<number>(DEFAULT_LEFT_PCT);
  const [isDetailCollapsed, setIsDetailCollapsed] = useState(false);
  const [isDragging, setIsDragging] = useState(false);

  const isBusy = submitting || submittingExternal;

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

  const clearSelectedUser = useCallback(() => {
    loadSeqRef.current += 1;
    setSelectedUser(null);
    setUserDetail(null);
    setCheckedUserCodes([]);
    setInitialCheckedUserCodes([]);
    setUserAssignments([]);
    setDraftSubsetsByGroupId({});
    setInitialSubsetsByGroupId({});
    setPendingUserSwitch(null);
    setPendingCloseConfirm(false);
    setLoadingDetail(false);
    setIsDetailCollapsed(false);
  }, []);

  // Load flag-driven External regional visibility policy for the tenant firm
  useEffect(() => {
    if (!externalFirm) {
      setFirmVisibilityPolicy(null);
      return;
    }
    let cancelled = false;
    api
      .getDataGroupVisibilityPolicy({ firmId: externalFirm })
      .then((policy) => {
        if (!cancelled) setFirmVisibilityPolicy(policy);
      })
      .catch(() => {
        if (!cancelled) setFirmVisibilityPolicy(null);
      });
    return () => {
      cancelled = true;
    };
  }, [api, externalFirm]);

  // Reset transient search and selection state when tenant firm changes
  useEffect(() => {
    setQuery('');
    setActiveSearchQuery(null);
    setSearchResults([]);
    setSearchError(null);
    setLocalError(null);
    setSelectedDataGroupId('');
    setActiveTab('entitlements');
    clearSelectedUser();
  }, [externalFirm, clearSelectedUser]);

  // Keep selectedUser metadata (and disabled lockout status) synchronized when firmUsers refreshes
  useEffect(() => {
    if (!selectedUser) return;
    const refreshed = firmUsers.find((u) => u.loginId === selectedUser.loginId);
    if (refreshed && refreshed !== selectedUser) {
      setSelectedUser(refreshed);
      if (refreshed.isDisabled) {
        setUserDetail((prev) =>
          prev && !prev.isDisabled ? { ...prev, isDisabled: true } : prev
        );
        setCheckedUserCodes(initialCheckedUserCodes);
        setDraftSubsetsByGroupId(initialSubsetsByGroupId);
      }
    }
  }, [firmUsers, selectedUser, initialCheckedUserCodes, initialSubsetsByGroupId]);

  // Ensure selectedDataGroupId stays valid when firmGroups loads or changes
  useEffect(() => {
    if (firmGroups.length === 0) {
      if (selectedDataGroupId !== '') {
        setSelectedDataGroupId('');
      }
      return;
    }
    if (!selectedDataGroupId || !firmGroups.some((g) => g.id === selectedDataGroupId)) {
      setSelectedDataGroupId(firmGroups[0].id);
    }
  }, [firmGroups, selectedDataGroupId]);

  // Overlay latest firmUsers records onto active search results so badges/status never go stale
  const displayedUsers = useMemo((): UserSearchResult[] => {
    if (activeSearchQuery === null) {
      return firmUsers;
    }
    const byLoginId = new Map(firmUsers.map((u) => [u.loginId, u]));
    return searchResults.map((r) => byLoginId.get(r.loginId) ?? r);
  }, [activeSearchQuery, firmUsers, searchResults]);

  const eligibleCeilingCodes = useMemo(
    () => firmCeiling?.activeEntitlements ?? userDetail?.assignableCodes ?? [],
    [firmCeiling, userDetail]
  );

  const firmAllowedDefinitionsCount = useMemo(() => {
    const allowedSet = new Set(eligibleCeilingCodes);
    return catalog.filter((d) => allowedSet.has(d.code)).length;
  }, [catalog, eligibleCeilingCodes]);

  const loadUserDetails = useCallback(
    async (user: UserSearchResult) => {
      const seq = ++loadSeqRef.current;
      setSelectedUser(user);
      setPendingUserSwitch(null);
      setPendingCloseConfirm(false);
      setIsDetailCollapsed(false);
      setLoadingDetail(true);
      setLocalError(null);

      try {
        const [ent, asns] = await Promise.all([
          api.getUserEntitlements(user.loginId),
          api.listAssignments({ userId: user.loginId }),
        ]);
        if (seq !== loadSeqRef.current) return;

        setUserDetail(ent);

        const ceilingSet = new Set(firmCeiling?.activeEntitlements ?? ent.assignableCodes);
        const pendingRemovalsSet = new Set(ent.pendingRemovals ?? []);
        const nextCheckedCodes = Array.from(
          new Set([...ent.activeEntitlements, ...ent.pendingEntitlements])
        ).filter((code) => ceilingSet.has(code) && !pendingRemovalsSet.has(code));
        setCheckedUserCodes(nextCheckedCodes);
        setInitialCheckedUserCodes(nextCheckedCodes);

        const userLevelAsns = asns.filter((a) => a.targetType === 'USER');
        setUserAssignments(userLevelAsns);

        const subsetsMap = buildSubsetsByGroupMap(firmGroups, userLevelAsns);
        setInitialSubsetsByGroupId(subsetsMap);
        setDraftSubsetsByGroupId(subsetsMap);

        setSelectedDataGroupId((prev) => {
          if (prev && firmGroups.some((g) => g.id === prev)) {
            return prev;
          }
          const firstAssignedGroup = firmGroups.find((g) =>
            userLevelAsns.some((a) => a.dataGroupId === g.id)
          );
          return firstAssignedGroup?.id ?? firmGroups[0]?.id ?? '';
        });
      } catch (err) {
        if (seq !== loadSeqRef.current) return;
        reportError(err instanceof Error ? err.message : 'Failed to load firm user details');
      } finally {
        if (seq === loadSeqRef.current) {
          setLoadingDetail(false);
        }
      }
    },
    [api, firmCeiling, firmGroups, reportError]
  );

  const executeSearch = async (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = query.trim();
    setSearchError(null);
    setLocalError(null);

    if (trimmed.length < MIN_CHARS) {
      setSearchError(`Type at least ${MIN_CHARS} characters to search.`);
      return;
    }

    setSearching(true);
    try {
      const items = await api.searchUsers(trimmed);
      setSearchResults(items);
      setActiveSearchQuery(trimmed);
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Failed to search firm users';
      setSearchResults([]);
      setActiveSearchQuery(trimmed);
      setSearchError(message);
      reportError(message);
    } finally {
      setSearching(false);
    }
  };

  const handleClearSearch = useCallback(() => {
    setQuery('');
    setSearchResults([]);
    setActiveSearchQuery(null);
    setSearchError(null);
  }, []);

  const isUserDisabled = Boolean(userDetail?.isDisabled ?? selectedUser?.isDisabled);
  const isEffectiveReadOnly = isReadOnly || isUserDisabled;
  const isSelectedSelf = Boolean(
    selectedUser && selectedUser.loginId.toLowerCase() === loginId.toLowerCase()
  );

  const handleToggleUserCode = useCallback((code: string, checked: boolean) => {
    setCheckedUserCodes((prev) =>
      checked ? (prev.includes(code) ? prev : [...prev, code]) : prev.filter((c) => c !== code)
    );
  }, []);

  const handleChangeSelectedGroupEntitySubset = useCallback(
    (entityType: StaticDataType, nextEntitySelectedIds: string[]) => {
      if (isEffectiveReadOnly || !selectedDataGroupId) return;
      const group = firmGroups.find((g) => g.id === selectedDataGroupId);
      if (!group) return;
      const entityPoolIds = new Set(
        group.items
          .filter((it) => it.staticDataType === entityType)
          .map((it) => it.staticDataId)
      );
      setDraftSubsetsByGroupId((prev) => {
        const currentAll = prev[selectedDataGroupId] ?? [];
        const preservedOtherEntities = currentAll.filter((id) => !entityPoolIds.has(id));
        return {
          ...prev,
          [selectedDataGroupId]: [...preservedOtherEntities, ...nextEntitySelectedIds],
        };
      });
    },
    [isEffectiveReadOnly, selectedDataGroupId, firmGroups]
  );

  const handleResetCurrentGroupDraft = useCallback(() => {
    if (!selectedDataGroupId) return;
    setDraftSubsetsByGroupId((prev) => ({
      ...prev,
      [selectedDataGroupId]: initialSubsetsByGroupId[selectedDataGroupId] ?? [],
    }));
  }, [selectedDataGroupId, initialSubsetsByGroupId]);

  const handleSaveUserEntitlements = async () => {
    if (isEffectiveReadOnly || !selectedUser) return;
    setSubmitting(true);
    try {
      const updated = await api.updateUserEntitlements(selectedUser.loginId, checkedUserCodes);
      setUserDetail(updated);

      const ceilingSet = new Set(firmCeiling?.activeEntitlements ?? updated.assignableCodes);
      const pendingRemovalsSet = new Set(updated.pendingRemovals ?? []);
      const nextCheckedCodes = Array.from(
        new Set([...updated.activeEntitlements, ...updated.pendingEntitlements])
      ).filter((code) => ceilingSet.has(code) && !pendingRemovalsSet.has(code));

      setCheckedUserCodes(nextCheckedCodes);
      setInitialCheckedUserCodes(nextCheckedCodes);

      reportSuccess(
        makerCheckerOn
          ? `Submitted entitlements for '${selectedUser.loginId}' to Pending Approvals (requires a second MFE_ADMIN_EXT in ${externalFirm}).`
          : `Immediately activated entitlements for '${selectedUser.loginId}' (maker_checker_enabled = false).`
      );
      await onDataChanged?.();
    } catch (err) {
      reportError(err instanceof Error ? err.message : 'Failed to update user entitlements');
    } finally {
      setSubmitting(false);
    }
  };

  const handleSaveSubsetAssignment = async () => {
    if (isEffectiveReadOnly || !selectedUser || !selectedDataGroupId) return;
    const targetGroupId = selectedDataGroupId;
    const rawSubsetIds = draftSubsetsByGroupId[targetGroupId] ?? [];
    const visibleTypeSet = new Set(visibleSubsetEntities.map((m) => m.staticDataType));
    const visibleItemIds = new Set(
      (activeSubsetGroup?.items ?? [])
        .filter((it) => visibleTypeSet.has(it.staticDataType))
        .map((it) => it.staticDataId)
    );
    const subsetIds = rawSubsetIds.filter((id) => visibleItemIds.has(id));
    if (subsetIds.length === 0) return;

    setSubmitting(true);
    try {
      const asn = await api.assignDataGroup({
        targetType: 'USER',
        userId: selectedUser.loginId,
        dataGroupId: targetGroupId,
        subsetItemIds: subsetIds,
      });

      const [freshAsns] = await Promise.all([
        api.listAssignments({ userId: selectedUser.loginId }),
        onDataChanged?.(),
      ]);
      const userLevelAsns = freshAsns.filter((a) => a.targetType === 'USER');
      setUserAssignments(userLevelAsns);

      const freshMap = buildSubsetsByGroupMap(firmGroups, userLevelAsns);
      setInitialSubsetsByGroupId(freshMap);
      // Reset only the saved group's draft so any unsaved edits on other Data Groups remain preserved
      setDraftSubsetsByGroupId((prev) => ({
        ...prev,
        [targetGroupId]: freshMap[targetGroupId] ?? [],
      }));

      reportSuccess(
        asn.status === 'ACTIVE'
          ? `Immediately activated Data Group subset (${asn.subsetItemIds.length} items) for '${selectedUser.loginId}'.`
          : `Submitted Data Group subset (${asn.subsetItemIds.length} items) for '${selectedUser.loginId}' to Pending Approvals.`
      );
    } catch (err) {
      reportError(err instanceof Error ? err.message : 'Failed to save Data Group subset');
    } finally {
      setSubmitting(false);
    }
  };

  const isEntitlementsDirty = useMemo(
    () =>
      !isEffectiveReadOnly &&
      selectedUser != null &&
      userDetail != null &&
      !areStringSetsEqual(checkedUserCodes, initialCheckedUserCodes),
    [isEffectiveReadOnly, selectedUser, userDetail, checkedUserCodes, initialCheckedUserCodes]
  );

  const isSubsetsDirty = useMemo(() => {
    if (isEffectiveReadOnly || !selectedUser || !userDetail) return false;
    return firmGroups.some(
      (g) =>
        !areStringSetsEqual(
          draftSubsetsByGroupId[g.id] ?? [],
          initialSubsetsByGroupId[g.id] ?? []
        )
    );
  }, [
    isEffectiveReadOnly,
    selectedUser,
    userDetail,
    firmGroups,
    draftSubsetsByGroupId,
    initialSubsetsByGroupId,
  ]);

  const hasUnsavedChanges = isEntitlementsDirty || isSubsetsDirty;

  const dirtyTabNames = useMemo(() => {
    const names: string[] = [];
    if (isEntitlementsDirty) names.push('Workflow Entitlements');
    if (isSubsetsDirty) names.push('Data Group Subsets');
    return names;
  }, [isEntitlementsDirty, isSubsetsDirty]);

  const assignedSubsetGroupCount = useMemo(
    () => new Set(userAssignments.map((a) => a.dataGroupId)).size,
    [userAssignments]
  );

  const pendingSubsetGroupCount = useMemo(
    () =>
      new Set(
        userAssignments
          .filter((a) => a.status === 'PENDING_APPROVAL')
          .map((a) => a.dataGroupId)
      ).size,
    [userAssignments]
  );

  const pendingEntitlementCount = useMemo(() => {
    if (!userDetail) return 0;
    return new Set([
      ...userDetail.pendingEntitlements,
      ...(userDetail.pendingRemovals ?? []),
    ]).size;
  }, [userDetail]);

  const outOfCeilingCodes = useMemo(() => {
    if (!userDetail) return [];
    const ceilingSet = new Set(eligibleCeilingCodes);
    return Array.from(
      new Set([
        ...userDetail.activeEntitlements,
        ...userDetail.pendingEntitlements,
        ...(userDetail.pendingRemovals ?? []),
      ])
    )
      .filter((code) => !ceilingSet.has(code))
      .sort();
  }, [userDetail, eligibleCeilingCodes]);

  const activeSubsetGroup = useMemo(
    () => firmGroups.find((g) => g.id === selectedDataGroupId) ?? null,
    [firmGroups, selectedDataGroupId]
  );

  const visibleSubsetEntities = useMemo(() => {
    const scopeAllowed = activeSubsetGroup
      ? new Set(allowedTypesForScope(activeSubsetGroup.dataScope))
      : null;
    const regionAllowed = firmVisibilityPolicy
      ? new Set(firmVisibilityPolicy.visibleStaticDataTypes)
      : null;
    return DATA_GROUP_ENTITIES.filter((meta) => {
      if (regionAllowed && !regionAllowed.has(meta.staticDataType)) return false;
      if (scopeAllowed && !scopeAllowed.has(meta.staticDataType)) return false;
      return true;
    });
  }, [activeSubsetGroup, firmVisibilityPolicy]);

  useEffect(() => {
    if (visibleSubsetEntities.length === 0) return;
    if (!visibleSubsetEntities.some((m) => m.staticDataType === activeSubsetEntityTab)) {
      setActiveSubsetEntityTab(visibleSubsetEntities[0].staticDataType);
    }
  }, [visibleSubsetEntities, activeSubsetEntityTab]);

  const subsetOptionsByType = useMemo((): Record<StaticDataType, DualListOption[]> => {
    const map: Record<StaticDataType, DualListOption[]> = {
      PRODUCT: [],
      ISSUING_AGENCY: [],
      DEALER: [],
    };
    if (!activeSubsetGroup) return map;
    for (const it of activeSubsetGroup.items) {
      if (
        it.staticDataType === 'PRODUCT' ||
        it.staticDataType === 'ISSUING_AGENCY' ||
        it.staticDataType === 'DEALER'
      ) {
        map[it.staticDataType].push({
          id: it.staticDataId,
          label: it.name,
          sublabel: `${it.code} · ${it.staticDataId}`,
        });
      }
    }
    return map;
  }, [activeSubsetGroup]);

  const assignmentStatusByGroupId = useMemo(() => {
    const map = new Map<string, 'PENDING_APPROVAL' | 'ACTIVE' | string>();
    for (const group of firmGroups) {
      const matching = userAssignments.filter((a) => a.dataGroupId === group.id);
      if (matching.some((a) => a.status === 'PENDING_APPROVAL')) {
        map.set(group.id, 'PENDING_APPROVAL');
      } else if (matching.some((a) => a.status === 'ACTIVE')) {
        map.set(group.id, 'ACTIVE');
      }
    }
    return map;
  }, [firmGroups, userAssignments]);

  const activeGroupPendingAssignment = useMemo(() => {
    if (!activeSubsetGroup) return null;
    return (
      userAssignments.find(
        (a) => a.dataGroupId === activeSubsetGroup.id && a.status === 'PENDING_APPROVAL'
      ) ?? null
    );
  }, [activeSubsetGroup, userAssignments]);

  const activeGroupBaselineIds = useMemo((): string[] | undefined => {
    if (!activeSubsetGroup) return undefined;
    const activeAsn = userAssignments.find(
      (a) => a.dataGroupId === activeSubsetGroup.id && a.status === 'ACTIVE'
    );
    if (!activeAsn) return undefined;
    return normalizeAssignmentSubsetIds(activeSubsetGroup, activeAsn);
  }, [activeSubsetGroup, userAssignments]);

  const activeDraftSubsetIds = useMemo(
    () =>
      selectedDataGroupId
        ? ((isReadOnly
            ? initialSubsetsByGroupId[selectedDataGroupId]
            : draftSubsetsByGroupId[selectedDataGroupId]) ?? [])
        : [],
    [selectedDataGroupId, isReadOnly, initialSubsetsByGroupId, draftSubsetsByGroupId]
  );

  const isCurrentGroupDirty = useMemo(() => {
    if (isEffectiveReadOnly || !selectedDataGroupId) return false;
    return !areStringSetsEqual(
      draftSubsetsByGroupId[selectedDataGroupId] ?? [],
      initialSubsetsByGroupId[selectedDataGroupId] ?? []
    );
  }, [isEffectiveReadOnly, selectedDataGroupId, draftSubsetsByGroupId, initialSubsetsByGroupId]);

  const eemsGroups = useMemo(
    () => userDetail?.eemsGroups ?? selectedUser?.eemsGroups ?? [],
    [userDetail, selectedUser]
  );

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
    <div className="space-y-4" data-testid="firm-users-subsets-widget">
      {/* Unsaved Changes Confirmation Banner (User Switch) */}
      {pendingUserSwitch && (
        <div
          role="alert"
          data-testid="firm-user-switch-dirty-banner"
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
          data-testid="firm-user-close-dirty-banner"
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
        data-testid="firm-users-split-container"
      >
        {/* LEFT PANE: Explicit Search Form & Pre-loaded Sticky-Header Results Table */}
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
          data-testid="firm-users-left-pane"
        >
          <form onSubmit={(e) => void executeSearch(e)} className="shrink-0 space-y-2">
            <label className="block text-xs font-semibold uppercase tracking-wide text-slate-600">
              Search {firmDisplayName} Users by Login ID, Name, or Email (Min {MIN_CHARS} Chars)
            </label>
            <div className="flex flex-wrap items-center gap-2">
              <input
                type="text"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder="e.g., issuer_, Claire, Beaumont, @global-issuer..."
                aria-label="Search firm users"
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
              {(query.length > 0 || activeSearchQuery !== null) && (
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

            <div className="flex flex-wrap items-center justify-between gap-2 pt-0.5 text-[11px] text-slate-500">
              {activeSearchQuery !== null ? (
                <span>
                  Showing <strong>{displayedUsers.length}</strong> matching user
                  {displayedUsers.length === 1 ? '' : 's'} for &ldquo;{activeSearchQuery}&rdquo;
                </span>
              ) : (
                <span>
                  Showing all <strong>{firmUsers.length}</strong> user
                  {firmUsers.length === 1 ? '' : 's'} in <strong>{firmDisplayName}</strong>
                </span>
              )}
              {activeSearchQuery !== null && (
                <button
                  type="button"
                  onClick={handleClearSearch}
                  className="font-semibold text-indigo-700 hover:underline"
                >
                  Show all ({firmUsers.length})
                </button>
              )}
            </div>
          </form>

          {/* Persistent 5-Column Firm Users Table (Horizontal + Vertical Scroll) */}
          <div className="mt-3 max-h-[calc(100vh-19rem)] min-h-0 flex-1 overflow-auto rounded-lg border border-slate-200">
            {loadingUsers && firmUsers.length === 0 ? (
              <div className="px-4 py-6 text-center text-xs text-slate-500">
                Loading firm users...
              </div>
            ) : displayedUsers.length === 0 ? (
              <div className="px-4 py-6 text-center text-xs text-slate-500">
                {activeSearchQuery !== null
                  ? `No matching firm users found for "${activeSearchQuery}".`
                  : `No users found for ${firmDisplayName}.`}
              </div>
            ) : (
              <table className="min-w-full divide-y divide-slate-200 text-left text-xs">
                <thead className="sticky top-0 z-10 bg-slate-50 text-slate-600 shadow-[0_1px_0_0_rgb(226,232,240)]">
                  <tr>
                    <th className="whitespace-nowrap px-3 py-2.5 font-semibold">Login ID</th>
                    <th className="whitespace-nowrap px-3 py-2.5 font-semibold">Name</th>
                    <th className="whitespace-nowrap px-3 py-2.5 font-semibold">Email</th>
                    <th className="whitespace-nowrap px-3 py-2.5 font-semibold">Entitlements</th>
                    <th className="whitespace-nowrap px-3 py-2.5 font-semibold">Status</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100 bg-white">
                  {displayedUsers.map((u) => {
                    const isSelected = selectedUser?.loginId === u.loginId;
                    const isSelf = u.loginId.toLowerCase() === loginId.toLowerCase();
                    const pendingCount =
                      u.pendingEntitlements.length + (u.pendingRemovals?.length ?? 0);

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
                          <span>{u.loginId}</span>
                          {u.role === 'MFE_ADMIN_EXT' && (
                            <span className="ml-1.5 rounded bg-indigo-50 px-1.5 py-0.5 font-sans text-[10px] font-semibold text-indigo-700">
                              ADMIN
                            </span>
                          )}
                          {isSelf && (
                            <span className="ml-1.5 rounded bg-slate-100 px-1.5 py-0.5 font-sans text-[10px] font-medium text-slate-600">
                              You
                            </span>
                          )}
                        </td>
                        <td className="whitespace-nowrap px-3 py-2.5 font-medium text-slate-900">
                          {u.firstName} {u.lastName}
                        </td>
                        <td className="whitespace-nowrap px-3 py-2.5 text-slate-600">{u.email}</td>
                        <td className="whitespace-nowrap px-3 py-2.5">
                          <div className="inline-flex items-center gap-1.5">
                            {u.currentEntitlements.length === 0 ? (
                              <span className="text-slate-400">Baseline View</span>
                            ) : (
                              <span
                                title={u.currentEntitlements.join(', ')}
                                className="rounded border border-emerald-200 bg-emerald-50 px-1.5 py-0.5 font-mono text-[10px] font-semibold text-emerald-900"
                              >
                                {u.currentEntitlements.length} active
                              </span>
                            )}
                            {pendingCount > 0 && (
                              <span className="rounded-full bg-amber-100 px-1.5 py-0.5 text-[10px] font-bold text-amber-800">
                                +{pendingCount} pending
                              </span>
                            )}
                          </div>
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
        </div>

        {/* VERTICAL SPLITTER HANDLE (Desktop lg+ when detail panel is open & expanded) */}
        {hasDetailPane && !isDetailCollapsed && (
          <div
            role="separator"
            aria-orientation="vertical"
            aria-label="Resize firm users list and user details panels"
            aria-valuenow={Math.round(leftWidthPct)}
            aria-valuemin={MIN_LEFT_PCT}
            aria-valuemax={MAX_LEFT_PCT}
            tabIndex={0}
            title="Drag to resize panels (double-click to reset)"
            data-testid="firm-user-detail-splitter"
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
            data-testid="firm-user-detail-collapsed-rail"
          >
            <button
              type="button"
              onClick={() => setIsDetailCollapsed(false)}
              aria-expanded={false}
              aria-label="Expand firm user details panel"
              title="Expand user details"
              data-testid="expand-firm-user-detail-btn"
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
              aria-label="Close firm user details panel"
              title="Close user details"
              data-testid="close-collapsed-firm-user-detail-btn"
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
            data-testid="firm-user-detail-right-pane"
          >
            <span>
              Loading workflow entitlements and Data Group subsets for{' '}
              <code>{selectedUser?.loginId}</code>...
            </span>
            <button
              type="button"
              onClick={() => setIsDetailCollapsed(true)}
              aria-expanded={true}
              aria-label="Collapse firm user details panel"
              className="rounded-lg border border-slate-200 bg-slate-50 px-2.5 py-1 text-xs font-semibold text-slate-600 hover:bg-slate-100"
            >
              Collapse &raquo;
            </button>
          </div>
        )}

        {/* RIGHT PANE: Expanded Selected Firm User Details */}
        {selectedUser && userDetail && !loadingDetail && !isDetailCollapsed && (
          <div
            className="@container flex min-w-0 flex-1 flex-col overflow-hidden rounded-xl border shadow-xs lg:max-h-[calc(100vh-12rem)]"
            style={{
              backgroundColor: 'var(--org-surface-card)',
              borderColor: 'var(--org-border-color)',
            }}
            data-testid="firm-user-detail-right-pane"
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
                    {selectedUser.role && (
                      <span
                        className={`rounded px-2 py-0.5 font-mono text-[11px] font-semibold ${
                          selectedUser.role === 'MFE_ADMIN_EXT'
                            ? 'bg-indigo-50 text-indigo-700'
                            : 'bg-slate-100 text-slate-700'
                        }`}
                      >
                        {selectedUser.role}
                      </span>
                    )}
                    {isUserDisabled ? (
                      <StatusBadge status="DISABLED" label="DISABLED" />
                    ) : (
                      <StatusBadge status="ACTIVE" label="ACTIVE" />
                    )}
                    <StatusBadge
                      status={makerCheckerOn ? 'PENDING_APPROVAL' : 'ACTIVE'}
                      label={makerCheckerOn ? '4-Eyes ON' : '4-Eyes OFF'}
                    />
                  </div>
                  <p className="mt-1 text-xs text-slate-600">
                    {selectedUser.email} &middot; Tenant: <strong>{firmDisplayName}</strong>{' '}
                    &middot; Region: <strong>{userDetail.region || selectedUser.region}</strong>{' '}
                    &middot; Firm Ceiling: <strong>{firmAllowedDefinitionsCount}</strong>{' '}
                    capabilities
                  </p>
                </div>

                {/* Right Panel Header Actions: Read-Only Badge, Collapse, Close */}
                <div className="flex shrink-0 items-center gap-1.5">
                  {isEffectiveReadOnly && (
                    <span className="rounded bg-slate-100 px-2.5 py-1 text-xs font-medium text-slate-600">
                      Read-Only View
                    </span>
                  )}
                  <button
                    type="button"
                    onClick={() => setIsDetailCollapsed(true)}
                    aria-expanded={true}
                    aria-label="Collapse firm user details panel"
                    title="Collapse details panel"
                    data-testid="collapse-firm-user-detail-btn"
                    className="inline-flex items-center gap-1 rounded-lg border border-slate-200 bg-slate-50 px-2.5 py-1 text-xs font-semibold text-slate-700 transition hover:border-slate-300 hover:bg-slate-100"
                  >
                    <span>Collapse</span>
                    <span aria-hidden="true">&raquo;</span>
                  </button>
                  <button
                    type="button"
                    onClick={handleRequestCloseDetail}
                    aria-label="Close firm user details panel"
                    title="Close details and clear selection"
                    data-testid="close-firm-user-detail-btn"
                    className="inline-flex h-7 w-7 items-center justify-center rounded-lg border border-slate-200 bg-white text-sm font-semibold text-slate-500 transition hover:border-rose-200 hover:bg-rose-50 hover:text-rose-700"
                  >
                    &times;
                  </button>
                </div>
              </div>

              {/* 3-Tab Navigation Bar */}
              <div
                role="tablist"
                aria-label="Firm user entitlements, subsets, and portal access"
                className="mt-4 flex flex-wrap gap-2"
              >
                <button
                  type="button"
                  role="tab"
                  id="tab-user-entitlements"
                  aria-selected={activeTab === 'entitlements'}
                  aria-controls="panel-user-entitlements"
                  onClick={() => setActiveTab('entitlements')}
                  className={`inline-flex items-center gap-2 rounded-lg px-3.5 py-2 text-xs font-semibold transition ${
                    activeTab === 'entitlements'
                      ? 'bg-slate-900 text-white'
                      : 'bg-slate-100 text-slate-700 hover:bg-slate-200'
                  }`}
                >
                  <span>Workflow Entitlements</span>
                  <span
                    className={`rounded-full px-1.5 py-0.5 text-[10px] font-bold ${
                      activeTab === 'entitlements'
                        ? 'bg-white/20 text-white'
                        : 'bg-slate-200 text-slate-700'
                    }`}
                  >
                    {userDetail.activeEntitlements.length}
                  </span>
                  {pendingEntitlementCount > 0 && (
                    <span className="rounded-full bg-amber-100 px-1.5 py-0.5 text-[10px] font-bold text-amber-800">
                      {pendingEntitlementCount} pending
                    </span>
                  )}
                  {outOfCeilingCodes.length > 0 && (
                    <span
                      className="rounded-full bg-rose-100 px-1.5 py-0.5 text-[10px] font-bold text-rose-800"
                      title="Active or pending entitlements outside current firm ceiling"
                    >
                      {outOfCeilingCodes.length} drift
                    </span>
                  )}
                  {isEntitlementsDirty && (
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
                  id="tab-user-subsets"
                  aria-selected={activeTab === 'subsets'}
                  aria-controls="panel-user-subsets"
                  onClick={() => setActiveTab('subsets')}
                  className={`inline-flex items-center gap-2 rounded-lg px-3.5 py-2 text-xs font-semibold transition ${
                    activeTab === 'subsets'
                      ? 'bg-slate-900 text-white'
                      : 'bg-slate-100 text-slate-700 hover:bg-slate-200'
                  }`}
                >
                  <span>Data Group Subsets</span>
                  <span
                    className={`rounded-full px-1.5 py-0.5 text-[10px] font-bold ${
                      activeTab === 'subsets'
                        ? 'bg-white/20 text-white'
                        : 'bg-slate-200 text-slate-700'
                    }`}
                  >
                    {assignedSubsetGroupCount}
                  </span>
                  {pendingSubsetGroupCount > 0 && (
                    <span className="rounded-full bg-amber-100 px-1.5 py-0.5 text-[10px] font-bold text-amber-800">
                      {pendingSubsetGroupCount} pending
                    </span>
                  )}
                  {isSubsetsDirty && (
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
                  id="tab-user-access"
                  aria-selected={activeTab === 'access'}
                  aria-controls="panel-user-access"
                  onClick={() => setActiveTab('access')}
                  className={`inline-flex items-center gap-2 rounded-lg px-3.5 py-2 text-xs font-semibold transition ${
                    activeTab === 'access'
                      ? 'bg-slate-900 text-white'
                      : 'bg-slate-100 text-slate-700 hover:bg-slate-200'
                  }`}
                >
                  <span>Portal Access</span>
                  <span
                    className={`rounded-full px-1.5 py-0.5 text-[10px] font-bold ${
                      activeTab === 'access'
                        ? 'bg-white/20 text-white'
                        : isUserDisabled
                          ? 'bg-rose-100 text-rose-800'
                          : 'bg-slate-200 text-slate-700'
                    }`}
                  >
                    {isUserDisabled ? 'DISABLED' : 'ACTIVE'}
                  </span>
                </button>
              </div>
            </div>

            {/* Scrollable Active Tab Panel */}
            <div className="min-h-0 flex-1 overflow-y-auto p-5">
              {isUserDisabled && (
                <div className="mb-4 rounded-lg border border-rose-200 bg-rose-50 px-4 py-3 text-xs text-rose-900">
                  <strong>User Disabled:</strong> <code>{selectedUser.loginId}</code> is currently
                  locked out of the IAS portal (<code>USER_DISABLED_BY_FIRM_ADMIN</code>). Workflow
                  entitlement and Data Group subset controls are read-only.
                </div>
              )}

              {/* SUB-TAB 1: WORKFLOW ENTITLEMENTS */}
              {activeTab === 'entitlements' && (
                <div
                  role="tabpanel"
                  id="panel-user-entitlements"
                  aria-labelledby="tab-user-entitlements"
                >
                  <div className="flex flex-wrap items-start justify-between gap-3">
                    <div>
                      <h4 className="text-sm font-semibold text-slate-900">
                        Fine-Grained Workflow Entitlements (<code>user_entitlements</code>)
                      </h4>
                      <p className="mt-0.5 text-xs text-slate-500">
                        {isReadOnly
                          ? `Read-only view of active, pending, and firm-ceiling workflow entitlements for ${selectedUser.loginId}.`
                          : `Filtered strictly to ${firmDisplayName}'s active firm_entitlements ceiling (${firmAllowedDefinitionsCount} delegable actions).`}
                      </p>
                    </div>
                    {!isReadOnly && (
                      <button
                        type="button"
                        disabled={isBusy || isUserDisabled}
                        onClick={() => void handleSaveUserEntitlements()}
                        className="rounded-lg px-4 py-2 text-xs font-semibold text-white disabled:opacity-50"
                        style={{ backgroundColor: 'var(--org-brand-primary)' }}
                      >
                        {makerCheckerOn
                          ? 'Submit Entitlements for Firm 4-Eyes Approval'
                          : 'Save & Activate Entitlements Immediately'}
                      </button>
                    )}
                  </div>

                  {userDetail.pendingMakerId && (
                    <p className="mt-2 text-xs text-amber-800">
                      Pending entitlement changes submitted by maker{' '}
                      <code className="font-mono font-semibold">{userDetail.pendingMakerId}</code>.
                    </p>
                  )}

                  {outOfCeilingCodes.length > 0 && (
                    <div className="mt-3 rounded-lg border border-amber-200 bg-amber-50 px-3 py-2 text-xs text-amber-950">
                      <span className="font-semibold">
                        Outside Firm Ceiling ({outOfCeilingCodes.length}):
                      </span>{' '}
                      These active or pending entitlements fall outside{' '}
                      <strong>{firmDisplayName}</strong>&apos;s current{' '}
                      <code>firm_entitlements</code> ceiling and are highlighted inline below:{' '}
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
                    eligibleCodes={eligibleCeilingCodes}
                    activeCodes={userDetail.activeEntitlements}
                    checkedCodes={isReadOnly ? userDetail.activeEntitlements : checkedUserCodes}
                    pendingAdditions={userDetail.pendingEntitlements}
                    pendingRemovals={userDetail.pendingRemovals ?? []}
                    showIneligible={false}
                    driftBadgeLabel="Outside Firm Ceiling"
                    readOnly={isReadOnly}
                    disabled={isBusy || isUserDisabled}
                    useContainerQuery
                    emptyText={`GIDA has not granted any MFE-delegable ceiling entitlements to ${firmDisplayName} yet.`}
                    testId="ext-user-workflow-entitlements"
                    onToggleCode={handleToggleUserCode}
                  />
                </div>
              )}

              {/* SUB-TAB 2: DATA GROUP SUBSETS */}
              {activeTab === 'subsets' && (
                <div
                  role="tabpanel"
                  id="panel-user-subsets"
                  aria-labelledby="tab-user-subsets"
                  className="space-y-4"
                >
                  <div className="flex flex-wrap items-start justify-between gap-3">
                    <div>
                      <h4 className="text-sm font-semibold text-slate-900">
                        Data Group Subsetting (<code>mfe_user_data_group_assignments</code>)
                      </h4>
                      <p className="mt-0.5 text-xs text-slate-500">
                        {isReadOnly
                          ? `Read-only view of Data Group items assigned or pending for ${selectedUser.loginId}.`
                          : `Assign all items or specific items (Products, Issuing Agencies, Dealers) from an assigned firm Data Group to ${selectedUser.loginId}.`}
                      </p>
                    </div>

                    {firmGroups.length > 0 && (
                      <div className="flex flex-wrap items-center gap-2.5">
                        <select
                          aria-label="Select firm Data Group for subsetting"
                          value={selectedDataGroupId}
                          onChange={(e) => setSelectedDataGroupId(e.target.value)}
                          className="rounded-lg border border-slate-300 bg-white px-3 py-2 text-xs font-medium text-slate-800"
                        >
                          {firmGroups.map((g) => {
                            const status = assignmentStatusByGroupId.get(g.id);
                            const groupDirty =
                              !isEffectiveReadOnly &&
                              !areStringSetsEqual(
                                draftSubsetsByGroupId[g.id] ?? [],
                                initialSubsetsByGroupId[g.id] ?? []
                              );
                            const statusLabel = status ? ` · ${status}` : '';
                            const dirtyLabel = groupDirty ? ' · Unsaved' : '';
                            return (
                              <option key={g.id} value={g.id}>
                                {g.name} ({g.items.length} items{statusLabel}
                                {dirtyLabel})
                              </option>
                            );
                          })}
                        </select>

                        {!isEffectiveReadOnly && isCurrentGroupDirty && (
                          <button
                            type="button"
                            disabled={isBusy}
                            onClick={handleResetCurrentGroupDraft}
                            className="rounded-lg border border-slate-300 bg-white px-3 py-2 text-xs font-semibold text-slate-700 hover:bg-slate-50 disabled:opacity-50"
                          >
                            Reset
                          </button>
                        )}

                        {!isReadOnly && (
                          <button
                            type="button"
                            disabled={
                              isBusy ||
                              isUserDisabled ||
                              !activeSubsetGroup ||
                              activeDraftSubsetIds.length === 0
                            }
                            onClick={() => void handleSaveSubsetAssignment()}
                            className="rounded-lg px-4 py-2 text-xs font-semibold text-white disabled:opacity-50"
                            style={{ backgroundColor: 'var(--org-brand-primary)' }}
                          >
                            {makerCheckerOn
                              ? 'Submit Subset for Approval'
                              : 'Assign Subset Immediately'}
                          </button>
                        )}
                      </div>
                    )}
                  </div>

                  {activeGroupPendingAssignment && (
                    <div className="rounded-lg border border-amber-200 bg-amber-50 px-3.5 py-2.5 text-xs text-amber-950">
                      <StatusBadge status="PENDING_APPROVAL" />{' '}
                      <span className="ml-1.5">
                        Pending subset proposal ({activeGroupPendingAssignment.subsetItemIds.length}{' '}
                        item
                        {activeGroupPendingAssignment.subsetItemIds.length === 1 ? '' : 's'})
                        submitted by maker{' '}
                        <code className="font-mono font-semibold">
                          {activeGroupPendingAssignment.makerId}
                        </code>
                        .
                      </span>
                    </div>
                  )}

                  {activeSubsetGroup ? (
                    <div className="space-y-4">
                      {firmVisibilityPolicy && (
                        <div
                          data-testid="firm-subset-visibility-banner"
                          className="rounded-lg border border-indigo-100 bg-indigo-50/60 px-3 py-2 text-[11px] text-indigo-900"
                        >
                          <strong>Region Policy ({firmVisibilityPolicy.region}</strong>
                          {firmVisibilityPolicy.legalEntityCode
                            ? ` · ${firmVisibilityPolicy.legalEntityCode}`
                            : ''}
                          <strong>):</strong> {formatVisibilitySummary(firmVisibilityPolicy)}
                        </div>
                      )}

                      {/* Independent Entity Tabs filtered by Regional Visibility & Group Scope */}
                      <div
                        role="tablist"
                        aria-label="Data Group entity tabs"
                        className="flex flex-wrap gap-2 border-b border-slate-200 pb-3"
                      >
                        {visibleSubsetEntities.map((meta) => {
                          const isActive = activeSubsetEntityTab === meta.staticDataType;
                          const poolOptions = subsetOptionsByType[meta.staticDataType];
                          const poolIdSet = new Set(poolOptions.map((o) => o.id));
                          const selectedCount = activeDraftSubsetIds.filter((id) =>
                            poolIdSet.has(id)
                          ).length;

                          return (
                            <button
                              key={meta.staticDataType}
                              type="button"
                              role="tab"
                              id={`tab-entity-${meta.staticDataType}`}
                              data-testid={`subset-entity-tab-${meta.staticDataType}`}
                              aria-selected={isActive}
                              aria-controls={`panel-entity-${meta.staticDataType}`}
                              onClick={() => setActiveSubsetEntityTab(meta.staticDataType)}
                              className={`inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 text-xs font-semibold transition ${
                                isActive
                                  ? 'bg-slate-900 text-white'
                                  : 'bg-slate-100 text-slate-700 hover:bg-slate-200'
                              }`}
                            >
                              <span>{meta.tabLabel}</span>
                              <span
                                className={`rounded-full px-1.5 py-0.5 text-[10px] font-bold ${
                                  isActive
                                    ? 'bg-white/20 text-white'
                                    : 'bg-slate-200 text-slate-700'
                                }`}
                              >
                                {selectedCount}/{poolOptions.length}
                              </span>
                            </button>
                          );
                        })}
                      </div>

                      {(() => {
                        const entityType = activeSubsetEntityTab;
                        const meta = getEntityMeta(entityType);
                        const poolOptions = subsetOptionsByType[entityType];
                        const poolIdSet = new Set(poolOptions.map((o) => o.id));
                        const entitySelectedIds = activeDraftSubsetIds.filter((id) =>
                          poolIdSet.has(id)
                        );
                        const entityBaselineIds = activeGroupBaselineIds
                          ? activeGroupBaselineIds.filter((id) => poolIdSet.has(id))
                          : undefined;

                        if (poolOptions.length === 0) {
                          return (
                            <p className="rounded-lg border border-dashed border-slate-200 bg-slate-50 px-4 py-4 text-xs text-slate-500">
                              <strong>{activeSubsetGroup.name}</strong> does not include any{' '}
                              {meta.pluralLabel.toLowerCase()}.
                            </p>
                          );
                        }

                        return (
                          <DataGroupEntityTab
                            key={`${activeSubsetGroup.id}-${entityType}`}
                            entityType={entityType}
                            options={poolOptions}
                            selectedIds={entitySelectedIds}
                            baselineIds={entityBaselineIds}
                            readOnly={isEffectiveReadOnly}
                            title={`${isEffectiveReadOnly ? 'Inspect' : 'Assign'} ${meta.pluralLabel} from ${activeSubsetGroup.name}`}
                            availableLabel={`Firm Pool (${meta.tabLabel})`}
                            assignedLabel={`Assigned to ${selectedUser.loginId}`}
                            emptyAvailableText={`All ${meta.pluralLabel.toLowerCase()} in ${activeSubsetGroup.name} are assigned to ${selectedUser.loginId}`}
                            emptyAssignedText={`No ${meta.pluralLabel.toLowerCase()} assigned to ${selectedUser.loginId}`}
                            onChange={(nextIds) =>
                              handleChangeSelectedGroupEntitySubset(entityType, nextIds)
                            }
                          />
                        );
                      })()}
                    </div>
                  ) : (
                    <p className="rounded-lg border border-dashed border-slate-200 bg-slate-50 px-4 py-3 text-xs text-slate-500">
                      No Data Groups are currently assigned to {firmDisplayName} by GIDA.
                    </p>
                  )}
                </div>
              )}

              {/* SUB-TAB 3: PORTAL ACCESS */}
              {activeTab === 'access' && (
                <div
                  role="tabpanel"
                  id="panel-user-access"
                  aria-labelledby="tab-user-access"
                  className="space-y-4"
                >
                  <div>
                    <h4 className="text-sm font-semibold text-slate-900">
                      User Profile &amp; Portal Access Governance
                    </h4>
                    <p className="mt-0.5 text-xs text-slate-500">
                      Directory identity, upstream EEMS group memberships, and Step 1 proactive
                      portal offboarding for <code>{selectedUser.loginId}</code>.
                    </p>
                  </div>

                  {/* Container-Query Responsive Metadata Cards */}
                  <div className="grid grid-cols-1 gap-3 @md:grid-cols-2">
                    <div className="rounded-lg border border-slate-200 bg-white px-3.5 py-2.5 text-xs">
                      <div className="font-semibold uppercase tracking-wide text-slate-500">
                        Portal Role &amp; Type
                      </div>
                      <div className="mt-1 flex flex-wrap items-center gap-2 font-semibold text-slate-900">
                        <span className="font-mono">{selectedUser.role ?? 'STANDARD_USER'}</span>
                        <StatusBadge status="ACTIVE" label={userDetail.userType || 'External'} />
                        {isSelectedSelf && (
                          <span className="rounded bg-slate-100 px-1.5 py-0.5 text-[10px] font-medium text-slate-600">
                            Current Session
                          </span>
                        )}
                      </div>
                    </div>

                    <div className="rounded-lg border border-slate-200 bg-white px-3.5 py-2.5 text-xs">
                      <div className="font-semibold uppercase tracking-wide text-slate-500">
                        Region &amp; Portal Status
                      </div>
                      <div className="mt-1 flex flex-wrap items-center gap-2 font-semibold text-slate-900">
                        <span>{userDetail.region || selectedUser.region}</span>
                        {isUserDisabled ? (
                          <StatusBadge status="DISABLED" label="DISABLED (Locked Out)" />
                        ) : (
                          <StatusBadge status="ACTIVE" label="ACTIVE" />
                        )}
                      </div>
                    </div>

                    <div className="rounded-lg border border-slate-200 bg-white px-3.5 py-2.5 text-xs">
                      <div className="font-semibold uppercase tracking-wide text-slate-500">
                        Assigned EEMS Groups
                      </div>
                      <div className="mt-1">
                        {eemsGroups.length === 0 ? (
                          <span className="text-slate-400">None</span>
                        ) : (
                          <div className="flex flex-wrap gap-1.5">
                            {eemsGroups.map((grp) => (
                              <code
                                key={grp}
                                className="rounded border border-slate-200 bg-slate-50 px-2 py-0.5 font-mono text-[11px] font-semibold text-slate-800"
                              >
                                {grp}
                              </code>
                            ))}
                          </div>
                        )}
                      </div>
                    </div>

                    <div className="rounded-lg border border-slate-200 bg-white px-3.5 py-2.5 text-xs">
                      <div className="font-semibold uppercase tracking-wide text-slate-500">
                        Firm Governance Policy
                      </div>
                      <div className="mt-1 flex flex-wrap items-center gap-2 font-semibold text-slate-900">
                        <span>{firmDisplayName}</span>
                        <StatusBadge
                          status={makerCheckerOn ? 'PENDING_APPROVAL' : 'ACTIVE'}
                          label={
                            makerCheckerOn
                              ? '4-Eyes ON (SOD-02)'
                              : '4-Eyes OFF (Immediate)'
                          }
                        />
                      </div>
                    </div>
                  </div>

                  {/* Step 1 Proactive Portal Offboarding Card */}
                  <div
                    className={`rounded-xl border p-4 ${
                      isUserDisabled
                        ? 'border-rose-200 bg-rose-50/70'
                        : 'border-slate-200 bg-slate-50/70'
                    }`}
                  >
                    <div className="flex flex-wrap items-start justify-between gap-3">
                      <div className="min-w-0 flex-1 space-y-1">
                        <div className="flex flex-wrap items-center gap-2 text-xs font-semibold text-slate-900">
                          <span>
                            Proactive Portal Offboarding (<code>mfe_user_access_status</code>)
                          </span>
                          <StatusBadge
                            status={isUserDisabled ? 'DISABLED' : 'INFO'}
                            label={
                              isUserDisabled
                                ? 'Locked Out (is_disabled = true)'
                                : 'Step 1 Offboarding Control'
                            }
                          />
                        </div>
                        <p className="text-xs leading-relaxed text-slate-600">
                          {isUserDisabled
                            ? `${selectedUser.loginId} has been proactively disabled by a firm administrator. All IAS operational and admin capabilities resolve fail-closed with USER_DISABLED_BY_FIRM_ADMIN.`
                            : `Immediately lock ${selectedUser.loginId} out of all IAS portal capabilities fail-closed (is_disabled = true) while GIDA completes full enterprise offboarding.`}
                        </p>
                        {!isReadOnly && !isUserDisabled && isSelectedSelf && (
                          <p className="text-[11px] font-medium text-amber-800">
                            Self-disable guard: You cannot disable your own active administrator
                            session.
                          </p>
                        )}
                      </div>

                      {!isReadOnly && onRequestDisableUser && (
                        <button
                          type="button"
                          disabled={isUserDisabled || isSelectedSelf || isBusy}
                          title={
                            isSelectedSelf
                              ? 'Cannot disable your own active admin session'
                              : isUserDisabled
                                ? 'User is already disabled'
                                : 'Proactively disable user from IAS portal'
                          }
                          onClick={() => onRequestDisableUser(selectedUser)}
                          data-testid="disable-firm-user-btn"
                          className="shrink-0 rounded-lg border border-rose-300 bg-rose-50 px-3.5 py-2 text-xs font-semibold text-rose-800 transition hover:bg-rose-100 disabled:cursor-not-allowed disabled:opacity-40"
                        >
                          {isUserDisabled ? 'User Disabled' : 'Disable User'}
                        </button>
                      )}
                    </div>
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
