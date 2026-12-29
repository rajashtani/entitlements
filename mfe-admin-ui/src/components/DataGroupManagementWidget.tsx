import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { AdminApiClient } from '../api/adminApi';
import type {
  DataGroup,
  DataGroupItem,
  DataGroupItemInput,
  DualListOption,
  StaticDataItem,
  StaticDataType,
} from '../types/admin';
import { DualListBuilder } from './DualListBuilder';
import { StatusBadge } from './StatusBadge';

export interface DataGroupManagementWidgetProps {
  api: AdminApiClient;
  mode: 'edit' | 'readonly';
  defaultRegion?: string;
  onDataChanged?: () => Promise<void> | void;
  onNotify?: (banner: { type: 'success' | 'error'; text: string }) => void;
}

const MIN_CHARS = 3;
const DEFAULT_LEFT_PCT = 42;
const MIN_LEFT_PCT = 25;
const MAX_LEFT_PCT = 70;

type StaticTypeFilter = 'ALL' | StaticDataType;
type PanelMode = 'closed' | 'detail' | 'create';
type DetailTab = 'items' | 'config';
type ReadonlyVersionView = 'active' | 'pending';

interface StaticDataTabConfig {
  staticDataType: StaticDataType;
  tabLabel: string;
  singularLabel: string;
  pluralLabel: string;
  region: 'NAM' | 'EMEA';
  defaultGroupType: string;
  namePlaceholder: string;
}

const STATIC_TYPE_CONFIGS: StaticDataTabConfig[] = [
  {
    staticDataType: 'PRODUCT',
    tabLabel: 'Products',
    singularLabel: 'Product',
    pluralLabel: 'Products',
    region: 'NAM',
    defaultGroupType: 'PRODUCT_BUNDLE',
    namePlaceholder: 'e.g., NAM US Commercial Paper & MTN Desk',
  },
  {
    staticDataType: 'ISSUING_AGENCY',
    tabLabel: 'Agencies',
    singularLabel: 'Agency',
    pluralLabel: 'Issuing Agencies',
    region: 'EMEA',
    defaultGroupType: 'ISSUER',
    namePlaceholder: 'e.g., EMEA Tier-1 Issuing Agencies',
  },
  {
    staticDataType: 'DEALER',
    tabLabel: 'Dealers',
    singularLabel: 'Dealer',
    pluralLabel: 'Dealers',
    region: 'EMEA',
    defaultGroupType: 'DEALER',
    namePlaceholder: 'e.g., EMEA Placing Dealer Syndicate',
  },
];

interface DataGroupFormState {
  name: string;
  groupCode: string;
  region: 'NAM' | 'EMEA';
  staticDataType: StaticDataType;
  groupType: string;
  isReusable: boolean;
  targetFirmId: string;
  allowsDirectIssuance: boolean;
  placingDealerRestricted: boolean;
  selectedCompositeIds: string[];
}

type PendingTransition =
  | { kind: 'select'; group: DataGroup }
  | { kind: 'create' }
  | { kind: 'close' };

function getStaticTypeConfig(type: StaticDataType): StaticDataTabConfig {
  return STATIC_TYPE_CONFIGS.find((t) => t.staticDataType === type) ?? STATIC_TYPE_CONFIGS[0];
}

function resolveGroupStaticDataType(
  group: DataGroup,
  fallback: StaticDataType = 'ISSUING_AGENCY'
): StaticDataType {
  const candidate =
    group.pendingDraft?.staticDataType ??
    group.staticDataType ??
    group.pendingDraft?.items[0]?.staticDataType ??
    group.items[0]?.staticDataType;
  if (candidate === 'PRODUCT' || candidate === 'ISSUING_AGENCY' || candidate === 'DEALER') {
    return candidate;
  }
  if (group.region.toUpperCase() === 'NAM' || group.groupType.toUpperCase() === 'PRODUCT_BUNDLE') {
    return 'PRODUCT';
  }
  if (group.groupType.toUpperCase() === 'DEALER') {
    return 'DEALER';
  }
  return fallback;
}

function areStringSetsEqual(a: string[], b: string[]): boolean {
  const setA = Array.from(new Set(a)).sort();
  const setB = Array.from(new Set(b)).sort();
  if (setA.length !== setB.length) return false;
  for (let i = 0; i < setA.length; i += 1) {
    if (setA[i] !== setB[i]) return false;
  }
  return true;
}

function buildFormFromGroup(group: DataGroup): DataGroupFormState {
  const draft = group.pendingDraft;
  const resolvedType = resolveGroupStaticDataType(group);
  const cfg = getStaticTypeConfig(resolvedType);
  const sourceItems = (draft ? draft.items : group.items).filter(
    (it) => it.staticDataType === resolvedType
  );
  return {
    name: draft ? draft.name : group.name,
    groupCode: group.groupCode,
    region: cfg.region,
    staticDataType: resolvedType,
    groupType: draft ? draft.groupType : group.groupType,
    isReusable: draft ? draft.isReusable : group.isReusable,
    targetFirmId: (draft ? draft.targetFirmId : group.targetFirmId) ?? '',
    allowsDirectIssuance: draft ? draft.allowsDirectIssuance : group.allowsDirectIssuance,
    placingDealerRestricted: draft
      ? draft.placingDealerRestricted
      : group.placingDealerRestricted,
    selectedCompositeIds: sourceItems.map((it) => `${it.staticDataType}:${it.staticDataId}`),
  };
}

function buildCreateForm(staticDataType: StaticDataType): DataGroupFormState {
  const cfg = getStaticTypeConfig(staticDataType);
  return {
    name: '',
    groupCode: '',
    region: cfg.region,
    staticDataType,
    groupType: cfg.defaultGroupType,
    isReusable: true,
    targetFirmId: '',
    allowsDirectIssuance: false,
    placingDealerRestricted: false,
    selectedCompositeIds: [],
  };
}

function formatScopeLabel(isReusable: boolean, targetFirmId: string | null | undefined): string {
  if (isReusable) return 'Reusable Template';
  const trimmed = (targetFirmId ?? '').trim();
  return trimmed ? `Firm: ${trimmed}` : 'Custom Firm';
}

/**
 * Shared Data Groups Search + List + Collapsible Right Detail/Editor Panel widget.
 * - Used in editable mode (`mode="edit"`) by BizAdminView (`MFE_ADMIN_BIZ`) for full Data Group lifecycle
 * - Used in read-only mode (`mode="readonly"`) by ItSupportReadOnlyView (`IT_SUPPORT_RO`) for diagnostics
 */
export const DataGroupManagementWidget: React.FC<DataGroupManagementWidgetProps> = ({
  api,
  mode,
  defaultRegion = 'EMEA',
  onDataChanged,
  onNotify,
}) => {
  const isReadOnly = mode === 'readonly';
  const defaultStaticType: StaticDataType =
    defaultRegion.toUpperCase() === 'NAM' ? 'PRODUCT' : 'ISSUING_AGENCY';

  // Type filter & search state
  const [typeFilter, setTypeFilter] = useState<StaticTypeFilter>(
    isReadOnly ? 'ALL' : defaultStaticType
  );
  const [query, setQuery] = useState('');
  const [results, setResults] = useState<DataGroup[]>([]);
  const [hasSearched, setHasSearched] = useState(false);
  const [searching, setSearching] = useState(false);
  const [searchError, setSearchError] = useState<string | null>(null);
  const [localBanner, setLocalBanner] = useState<{
    type: 'success' | 'error';
    text: string;
  } | null>(null);

  // Static data catalog for DualListBuilder options
  const [staticCatalog, setStaticCatalog] = useState<Record<StaticDataType, StaticDataItem[]>>({
    PRODUCT: [],
    DEALER: [],
    ISSUING_AGENCY: [],
  });

  // Right detail / create / edit panel state
  const [panelMode, setPanelMode] = useState<PanelMode>('closed');
  const [selectedGroup, setSelectedGroup] = useState<DataGroup | null>(null);
  const [draftForm, setDraftForm] = useState<DataGroupFormState | null>(null);
  const [initialForm, setInitialForm] = useState<DataGroupFormState | null>(null);
  const [activeDetailTab, setActiveDetailTab] = useState<DetailTab>('items');
  const [readonlyVersionView, setReadonlyVersionView] = useState<ReadonlyVersionView>('active');
  const [pendingTransition, setPendingTransition] = useState<PendingTransition | null>(null);
  const [submitting, setSubmitting] = useState(false);

  // Master-detail split & collapsible right panel state
  const splitContainerRef = useRef<HTMLDivElement | null>(null);
  const [leftWidthPct, setLeftWidthPct] = useState<number>(DEFAULT_LEFT_PCT);
  const [isDetailCollapsed, setIsDetailCollapsed] = useState(false);
  const [isDragging, setIsDragging] = useState(false);

  const reportError = useCallback(
    (text: string) => {
      if (onNotify) {
        onNotify({ type: 'error', text });
      } else {
        setLocalBanner({ type: 'error', text });
      }
    },
    [onNotify]
  );

  const reportSuccess = useCallback(
    (text: string) => {
      if (onNotify) {
        onNotify({ type: 'success', text });
      } else {
        setLocalBanner({ type: 'success', text });
      }
    },
    [onNotify]
  );

  // Load static data catalog once on mount (permitted under ui:action:admin:view)
  useEffect(() => {
    let cancelled = false;
    const loadCatalog = async () => {
      try {
        const [products, dealers, agencies] = await Promise.all([
          api.getStaticData('PRODUCT'),
          api.getStaticData('DEALER'),
          api.getStaticData('ISSUING_AGENCY'),
        ]);
        if (!cancelled) {
          setStaticCatalog({
            PRODUCT: products,
            DEALER: dealers,
            ISSUING_AGENCY: agencies,
          });
        }
      } catch (err) {
        if (!cancelled) {
          reportError(
            err instanceof Error ? err.message : 'Failed to load Static Data catalog'
          );
        }
      }
    };
    void loadCatalog();
    return () => {
      cancelled = true;
    };
  }, [api, reportError]);

  const runSearch = useCallback(
    async (rawQuery: string, activeFilter: StaticTypeFilter): Promise<DataGroup[] | null> => {
      const trimmed = rawQuery.trim();
      setSearchError(null);
      setLocalBanner(null);

      if (trimmed.length < MIN_CHARS) {
        setSearchError(`Type at least ${MIN_CHARS} characters to search.`);
        setResults([]);
        setHasSearched(false);
        return null;
      }

      const filterCfg = activeFilter === 'ALL' ? null : getStaticTypeConfig(activeFilter);
      setSearching(true);
      try {
        const items = await api.listDataGroups(
          filterCfg?.region,
          filterCfg?.staticDataType,
          trimmed
        );
        setResults(items);
        setHasSearched(true);
        return items;
      } catch (err) {
        setResults([]);
        setHasSearched(true);
        setSearchError(err instanceof Error ? err.message : 'Failed to search Data Groups');
        return null;
      } finally {
        setSearching(false);
      }
    },
    [api]
  );

  const handleSearchSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    await runSearch(query, typeFilter);
  };

  const handleClearSearch = () => {
    setQuery('');
    setResults([]);
    setHasSearched(false);
    setSearchError(null);
  };

  const handleSelectTypeFilter = (nextFilter: StaticTypeFilter) => {
    setTypeFilter(nextFilter);
    if (hasSearched && query.trim().length >= MIN_CHARS) {
      void runSearch(query, nextFilter);
    }
  };

  // Dirty tracking
  const isItemsDirty = useMemo(() => {
    if (isReadOnly || !draftForm || !initialForm) return false;
    return !areStringSetsEqual(draftForm.selectedCompositeIds, initialForm.selectedCompositeIds);
  }, [isReadOnly, draftForm, initialForm]);

  const isConfigDirty = useMemo(() => {
    if (isReadOnly || !draftForm || !initialForm) return false;
    const normDraftFirm = draftForm.isReusable ? '' : draftForm.targetFirmId.trim();
    const normInitFirm = initialForm.isReusable ? '' : initialForm.targetFirmId.trim();
    return (
      draftForm.name.trim() !== initialForm.name.trim() ||
      draftForm.groupCode.trim() !== initialForm.groupCode.trim() ||
      draftForm.staticDataType !== initialForm.staticDataType ||
      draftForm.groupType !== initialForm.groupType ||
      draftForm.isReusable !== initialForm.isReusable ||
      normDraftFirm !== normInitFirm ||
      draftForm.allowsDirectIssuance !== initialForm.allowsDirectIssuance ||
      draftForm.placingDealerRestricted !== initialForm.placingDealerRestricted
    );
  }, [isReadOnly, draftForm, initialForm]);

  const hasUnsavedChanges = isItemsDirty || isConfigDirty;

  const dirtyTabNames = useMemo(() => {
    const names: string[] = [];
    if (isItemsDirty) names.push('Static Data Items');
    if (isConfigDirty) names.push('Configuration & Lifecycle');
    return names;
  }, [isItemsDirty, isConfigDirty]);

  const applySelectGroup = useCallback((group: DataGroup) => {
    const form = buildFormFromGroup(group);
    setPanelMode('detail');
    setSelectedGroup(group);
    setDraftForm(form);
    setInitialForm(form);
    setReadonlyVersionView(
      group.hasPendingEdit && group.pendingDraft ? 'pending' : 'active'
    );
    setActiveDetailTab('items');
    setPendingTransition(null);
    setIsDetailCollapsed(false);
  }, []);

  const applyOpenCreate = useCallback(() => {
    const targetType: StaticDataType =
      typeFilter === 'ALL' ? defaultStaticType : typeFilter;
    const form = buildCreateForm(targetType);
    setPanelMode('create');
    setSelectedGroup(null);
    setDraftForm(form);
    setInitialForm(form);
    setActiveDetailTab('config');
    setPendingTransition(null);
    setIsDetailCollapsed(false);
  }, [typeFilter, defaultStaticType]);

  const applyClosePanel = useCallback(() => {
    setPanelMode('closed');
    setSelectedGroup(null);
    setDraftForm(null);
    setInitialForm(null);
    setPendingTransition(null);
    setIsDetailCollapsed(false);
  }, []);

  const handleConfirmPendingTransition = useCallback(() => {
    if (!pendingTransition) return;
    if (pendingTransition.kind === 'select') {
      applySelectGroup(pendingTransition.group);
    } else if (pendingTransition.kind === 'create') {
      applyOpenCreate();
    } else {
      applyClosePanel();
    }
  }, [pendingTransition, applySelectGroup, applyOpenCreate, applyClosePanel]);

  const handleRowClick = useCallback(
    (group: DataGroup) => {
      if (panelMode === 'detail' && selectedGroup?.id === group.id) {
        if (isDetailCollapsed) {
          setIsDetailCollapsed(false);
        }
        return;
      }
      if (hasUnsavedChanges) {
        setPendingTransition({ kind: 'select', group });
        setIsDetailCollapsed(false);
        return;
      }
      applySelectGroup(group);
    },
    [panelMode, selectedGroup, isDetailCollapsed, hasUnsavedChanges, applySelectGroup]
  );

  const handleCreateClick = useCallback(() => {
    if (isReadOnly) return;
    if (panelMode === 'create' && !hasUnsavedChanges) {
      setIsDetailCollapsed(false);
      return;
    }
    if (hasUnsavedChanges) {
      setPendingTransition({ kind: 'create' });
      setIsDetailCollapsed(false);
      return;
    }
    applyOpenCreate();
  }, [isReadOnly, panelMode, hasUnsavedChanges, applyOpenCreate]);

  const handleRequestClosePanel = useCallback(() => {
    if (hasUnsavedChanges) {
      setPendingTransition({ kind: 'close' });
      setIsDetailCollapsed(false);
      return;
    }
    applyClosePanel();
  }, [hasUnsavedChanges, applyClosePanel]);

  const handleResetChanges = useCallback(() => {
    if (!initialForm) return;
    setDraftForm({
      ...initialForm,
      selectedCompositeIds: [...initialForm.selectedCompositeIds],
    });
  }, [initialForm]);

  const handleCreateTypeChange = (nextType: StaticDataType) => {
    if (!draftForm || panelMode !== 'create') return;
    const cfg = getStaticTypeConfig(nextType);
    setDraftForm({
      ...draftForm,
      staticDataType: nextType,
      region: cfg.region,
      groupType: cfg.defaultGroupType,
      selectedCompositeIds: [],
    });
  };

  // Refresh active search list and resolve fresh DataGroup DTO (with pendingDraft attached)
  const refreshAfterMutation = useCallback(
    async (focusGroupId?: string, focusLookupHint?: string) => {
      await onDataChanged?.();
      let latestList: DataGroup[] | null = null;
      if (hasSearched && query.trim().length >= MIN_CHARS) {
        latestList = await runSearch(query, typeFilter);
      }

      if (!focusGroupId) return;

      const fromSearch = latestList?.find(
        (g) => g.id === focusGroupId || g.pendingDraft?.draftId === focusGroupId
      );
      if (fromSearch) {
        applySelectGroup(fromSearch);
        return;
      }

      if (focusLookupHint && focusLookupHint.trim().length >= MIN_CHARS) {
        try {
          const fetched = await api.listDataGroups(undefined, undefined, focusLookupHint.trim());
          const matched = fetched.find(
            (g) => g.id === focusGroupId || g.pendingDraft?.draftId === focusGroupId
          );
          if (matched) {
            applySelectGroup(matched);
          }
        } catch {
          // Non-fatal: active notification already shown
        }
      }
    },
    [api, onDataChanged, hasSearched, query, typeFilter, runSearch, applySelectGroup]
  );

  const handleSubmitForm = async (e: React.FormEvent) => {
    e.preventDefault();
    if (isReadOnly || !draftForm) return;

    if (!draftForm.name.trim()) {
      setActiveDetailTab('config');
      reportError('Data Group Name is required.');
      return;
    }

    if (draftForm.selectedCompositeIds.length === 0) {
      setActiveDetailTab('items');
      reportError('Assign at least one Static Data item before submitting.');
      return;
    }

    setSubmitting(true);
    setLocalBanner(null);

    const items: DataGroupItemInput[] = draftForm.selectedCompositeIds.map((comp) => {
      const idx = comp.indexOf(':');
      return {
        staticDataType: draftForm.staticDataType,
        staticDataId: idx >= 0 ? comp.slice(idx + 1) : comp,
      };
    });

    const payload = {
      groupCode: draftForm.groupCode.trim() || undefined,
      name: draftForm.name.trim(),
      region: draftForm.region,
      groupType: draftForm.groupType,
      isReusable: draftForm.isReusable,
      targetFirmId: draftForm.isReusable ? null : draftForm.targetFirmId.trim() || null,
      allowsDirectIssuance: draftForm.allowsDirectIssuance,
      placingDealerRestricted: draftForm.placingDealerRestricted,
      items,
    };

    try {
      if (panelMode === 'create') {
        const created = await api.createDataGroup(payload);
        reportSuccess(
          `Created Data Group '${created.name}' (${created.id}) in PENDING_APPROVAL. Requires 4-eyes approval by a different MFE_ADMIN_BIZ.`
        );
        applySelectGroup(created);
        await refreshAfterMutation(created.id, created.groupCode);
      } else if (panelMode === 'detail' && selectedGroup) {
        const updated = await api.updateDataGroup(selectedGroup.id, payload);
        reportSuccess(
          `Saved Pending Draft v${updated.version} (${updated.id}) in PENDING_APPROVAL while previous ACTIVE version remains uninterrupted.`
        );
        await refreshAfterMutation(selectedGroup.id, selectedGroup.groupCode);
      }
    } catch (err) {
      reportError(err instanceof Error ? err.message : 'Failed to save Data Group');
    } finally {
      setSubmitting(false);
    }
  };

  const handleDeleteDraft = async (draftId: string, label: string, closesPanel: boolean) => {
    if (isReadOnly) return;
    setSubmitting(true);
    setLocalBanner(null);
    try {
      await api.deleteDataGroup(draftId);
      reportSuccess(`Deleted pending Data Group draft '${label}'.`);
      if (closesPanel) {
        applyClosePanel();
        await refreshAfterMutation();
      } else if (selectedGroup) {
        await refreshAfterMutation(selectedGroup.id, selectedGroup.groupCode);
      }
    } catch (err) {
      reportError(err instanceof Error ? err.message : 'Delete failed');
    } finally {
      setSubmitting(false);
    }
  };

  const handleDeactivate = async (group: DataGroup) => {
    if (isReadOnly) return;
    setSubmitting(true);
    setLocalBanner(null);
    try {
      await api.deactivateDataGroup(group.id);
      reportSuccess(
        `Deactivated Data Group '${group.name}' (is_active = false). Hidden from active API listings.`
      );
      applyClosePanel();
      await refreshAfterMutation();
    } catch (err) {
      reportError(err instanceof Error ? err.message : 'Deactivation failed');
    } finally {
      setSubmitting(false);
    }
  };

  // DualListBuilder options, selectedIds, and baselineIds
  const activePanelType: StaticDataType = useMemo(() => {
    if (draftForm) return draftForm.staticDataType;
    if (selectedGroup) return resolveGroupStaticDataType(selectedGroup);
    return defaultStaticType;
  }, [draftForm, selectedGroup, defaultStaticType]);

  const activePanelConfig = useMemo(
    () => getStaticTypeConfig(activePanelType),
    [activePanelType]
  );

  const activeBaselineCompositeIds = useMemo((): string[] | undefined => {
    if (panelMode !== 'detail' || !selectedGroup || selectedGroup.status !== 'ACTIVE') {
      return undefined;
    }
    return selectedGroup.items
      .filter((it) => it.staticDataType === activePanelType)
      .map((it) => `${it.staticDataType}:${it.staticDataId}`);
  }, [panelMode, selectedGroup, activePanelType]);

  const dualListModel = useMemo(() => {
    if (isReadOnly && selectedGroup) {
      const showingPending =
        readonlyVersionView === 'pending' &&
        selectedGroup.hasPendingEdit &&
        selectedGroup.pendingDraft != null;

      const activeItems = selectedGroup.items;
      const draftItems = selectedGroup.pendingDraft?.items ?? [];
      const unionSource: DataGroupItem[] = showingPending
        ? [...activeItems, ...draftItems]
        : activeItems;

      const byComposite = new Map<string, DualListOption>();
      for (const it of unionSource) {
        const compId = `${it.staticDataType}:${it.staticDataId}`;
        if (!byComposite.has(compId)) {
          byComposite.set(compId, {
            id: compId,
            label: it.name,
            sublabel: `${it.code} · ${it.staticDataId}`,
            badge: it.staticDataType,
          });
        }
      }

      const activeIds = activeItems.map((it) => `${it.staticDataType}:${it.staticDataId}`);
      const pendingIds = draftItems.map((it) => `${it.staticDataType}:${it.staticDataId}`);

      return {
        options: Array.from(byComposite.values()),
        selectedIds: showingPending ? pendingIds : activeIds,
        baselineIds: showingPending ? activeIds : undefined,
        emptyAvailableText: showingPending
          ? 'No active items removed in pending draft'
          : 'All assigned items are shown on the right',
      };
    }

    if (!draftForm) {
      return {
        options: [] as DualListOption[],
        selectedIds: [] as string[],
        baselineIds: undefined as string[] | undefined,
        emptyAvailableText: 'No available items',
      };
    }

    const byComposite = new Map<string, DualListOption>();
    const catalogForType = staticCatalog[draftForm.staticDataType] ?? [];
    for (const item of catalogForType) {
      if (item.region.toUpperCase() !== draftForm.region) continue;
      const compId = `${draftForm.staticDataType}:${item.id}`;
      byComposite.set(compId, {
        id: compId,
        label: item.name,
        sublabel: `${item.code} · ${item.id}`,
        badge: draftForm.staticDataType,
      });
    }

    // Ensure any existing group / draft items remain addressable even before catalog resolves
    const fallbackItems: DataGroupItem[] = [
      ...(selectedGroup?.items ?? []),
      ...(selectedGroup?.pendingDraft?.items ?? []),
    ];
    for (const it of fallbackItems) {
      if (it.staticDataType !== draftForm.staticDataType) continue;
      const compId = `${it.staticDataType}:${it.staticDataId}`;
      if (!byComposite.has(compId)) {
        byComposite.set(compId, {
          id: compId,
          label: it.name,
          sublabel: `${it.code} · ${it.staticDataId}`,
          badge: it.staticDataType,
        });
      }
    }

    return {
      options: Array.from(byComposite.values()),
      selectedIds: draftForm.selectedCompositeIds,
      baselineIds: activeBaselineCompositeIds,
      emptyAvailableText: `All available ${activePanelConfig.pluralLabel.toLowerCase()} are assigned`,
    };
  }, [
    isReadOnly,
    selectedGroup,
    readonlyVersionView,
    draftForm,
    staticCatalog,
    activeBaselineCompositeIds,
    activePanelConfig.pluralLabel,
  ]);

  // Displayed config values (supports readonly active vs pending draft toggle + edit form)
  const displayedConfig = useMemo(() => {
    if (!isReadOnly && draftForm) {
      return draftForm;
    }
    if (selectedGroup) {
      if (
        readonlyVersionView === 'pending' &&
        selectedGroup.hasPendingEdit &&
        selectedGroup.pendingDraft
      ) {
        const d = selectedGroup.pendingDraft;
        const resolvedType = resolveGroupStaticDataType(selectedGroup);
        return {
          name: d.name,
          groupCode: selectedGroup.groupCode,
          region: getStaticTypeConfig(resolvedType).region,
          staticDataType: resolvedType,
          groupType: d.groupType,
          isReusable: d.isReusable,
          targetFirmId: d.targetFirmId ?? '',
          allowsDirectIssuance: d.allowsDirectIssuance,
          placingDealerRestricted: d.placingDealerRestricted,
          selectedCompositeIds: d.items.map((it) => `${it.staticDataType}:${it.staticDataId}`),
        };
      }
      const resolvedType = resolveGroupStaticDataType(selectedGroup);
      return {
        name: selectedGroup.name,
        groupCode: selectedGroup.groupCode,
        region: getStaticTypeConfig(resolvedType).region,
        staticDataType: resolvedType,
        groupType: selectedGroup.groupType,
        isReusable: selectedGroup.isReusable,
        targetFirmId: selectedGroup.targetFirmId ?? '',
        allowsDirectIssuance: selectedGroup.allowsDirectIssuance,
        placingDealerRestricted: selectedGroup.placingDealerRestricted,
        selectedCompositeIds: selectedGroup.items.map(
          (it) => `${it.staticDataType}:${it.staticDataId}`
        ),
      };
    }
    return null;
  }, [isReadOnly, draftForm, selectedGroup, readonlyVersionView]);

  // Inline metadata diff comparison against Active vN (replaces separate View Diff modal)
  const activeVersionMetaDiffs = useMemo(() => {
    if (
      panelMode !== 'detail' ||
      !selectedGroup ||
      selectedGroup.status !== 'ACTIVE' ||
      !displayedConfig
    ) {
      return null;
    }
    const activeFirm = selectedGroup.isReusable ? '' : (selectedGroup.targetFirmId ?? '').trim();
    const currentFirm = displayedConfig.isReusable ? '' : displayedConfig.targetFirmId.trim();
    return {
      name:
        displayedConfig.name.trim() !== selectedGroup.name.trim()
          ? selectedGroup.name
          : null,
      groupType:
        displayedConfig.groupType !== selectedGroup.groupType
          ? selectedGroup.groupType
          : null,
      scope:
        displayedConfig.isReusable !== selectedGroup.isReusable || currentFirm !== activeFirm
          ? formatScopeLabel(selectedGroup.isReusable, selectedGroup.targetFirmId)
          : null,
      allowsDirectIssuance:
        displayedConfig.allowsDirectIssuance !== selectedGroup.allowsDirectIssuance
          ? selectedGroup.allowsDirectIssuance
            ? 'Enabled'
            : 'Off'
          : null,
      placingDealerRestricted:
        displayedConfig.placingDealerRestricted !== selectedGroup.placingDealerRestricted
          ? selectedGroup.placingDealerRestricted
            ? 'Yes'
            : 'No'
          : null,
    };
  }, [panelMode, selectedGroup, displayedConfig]);

  const hasAnyMetaDiff = useMemo(() => {
    if (!activeVersionMetaDiffs) return false;
    return Boolean(
      activeVersionMetaDiffs.name ||
        activeVersionMetaDiffs.groupType ||
        activeVersionMetaDiffs.scope ||
        activeVersionMetaDiffs.allowsDirectIssuance ||
        activeVersionMetaDiffs.placingDealerRestricted
    );
  }, [activeVersionMetaDiffs]);

  // Resizable splitter handlers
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

  const hasDetailPane = panelMode !== 'closed';
  const currentEntityLabel =
    panelMode === 'create'
      ? draftForm?.name.trim() || 'NEW_DATA_GROUP'
      : selectedGroup?.groupCode ?? '';

  return (
    <div className="space-y-4" data-testid="data-group-management-widget">
      {localBanner && (
        <div
          className={`rounded-lg border px-4 py-3 text-xs font-medium ${
            localBanner.type === 'success'
              ? 'border-emerald-200 bg-emerald-50 text-emerald-900'
              : 'border-rose-200 bg-rose-50 text-rose-900'
          }`}
        >
          {localBanner.text}
        </div>
      )}

      {/* Unsaved Changes Confirmation Banner */}
      {pendingTransition && (
        <div
          role="alert"
          className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-amber-300 bg-amber-50 px-4 py-3 text-xs text-amber-950 shadow-xs"
        >
          <span>
            You have unsaved changes in <strong>{dirtyTabNames.join(' and ')}</strong> for{' '}
            <code className="font-mono font-semibold">{currentEntityLabel}</code>.{' '}
            {pendingTransition.kind === 'select' ? (
              <>
                Switch to{' '}
                <code className="font-mono font-semibold">
                  {pendingTransition.group.groupCode}
                </code>{' '}
                and discard those edits?
              </>
            ) : pendingTransition.kind === 'create' ? (
              <>Start a new Data Group and discard those edits?</>
            ) : (
              <>Close the details panel and discard those edits?</>
            )}
          </span>
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => setPendingTransition(null)}
              className="rounded-lg border border-amber-300 bg-white px-3 py-1.5 font-semibold text-amber-900 hover:bg-amber-100"
            >
              Stay
            </button>
            <button
              type="button"
              onClick={handleConfirmPendingTransition}
              className="rounded-lg bg-amber-700 px-3 py-1.5 font-semibold text-white hover:bg-amber-800"
            >
              {pendingTransition.kind === 'close' ? 'Discard & Close' : 'Discard & Switch'}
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
        data-testid="data-group-split-container"
      >
        {/* LEFT PANE: Type Filter Pills, Search Form & Persistent Results Table */}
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
          data-testid="data-group-search-left-pane"
        >
          {/* Filter Pills & Create CTA Toolbar */}
          <div className="mb-4 flex flex-wrap items-center justify-between gap-2.5">
            <div
              className="inline-flex flex-wrap rounded-lg border border-slate-200 bg-slate-50 p-0.5"
              role="tablist"
              aria-label="Data Group Static Data Type Filter"
            >
              <button
                type="button"
                role="tab"
                aria-selected={typeFilter === 'ALL'}
                data-testid="data-group-tab-ALL"
                onClick={() => handleSelectTypeFilter('ALL')}
                className={`inline-flex items-center gap-1.5 rounded-md px-2.5 py-1.5 text-xs font-semibold transition ${
                  typeFilter === 'ALL'
                    ? 'bg-white text-slate-900 shadow-xs'
                    : 'text-slate-600 hover:text-slate-900'
                }`}
              >
                <span>All</span>
              </button>

              {STATIC_TYPE_CONFIGS.map((tab) => {
                const isSelected = typeFilter === tab.staticDataType;
                return (
                  <button
                    key={tab.staticDataType}
                    type="button"
                    role="tab"
                    aria-selected={isSelected}
                    data-testid={`data-group-tab-${tab.staticDataType}`}
                    onClick={() => handleSelectTypeFilter(tab.staticDataType)}
                    className={`inline-flex items-center gap-1.5 rounded-md px-2.5 py-1.5 text-xs font-semibold transition ${
                      isSelected
                        ? 'bg-white text-slate-900 shadow-xs'
                        : 'text-slate-600 hover:text-slate-900'
                    }`}
                  >
                    <span>{tab.tabLabel}</span>
                    <span
                      className={`rounded px-1.5 py-0.5 text-[10px] font-bold ${
                        isSelected
                          ? 'bg-indigo-50 text-indigo-700'
                          : 'bg-slate-200/70 text-slate-600'
                      }`}
                    >
                      {tab.region}
                    </span>
                  </button>
                );
              })}
            </div>

            {!isReadOnly && (
              <button
                type="button"
                onClick={handleCreateClick}
                data-testid="create-data-group-btn"
                className="rounded-lg px-3.5 py-1.5 text-xs font-semibold text-white shadow-xs transition"
                style={{ backgroundColor: 'var(--org-brand-primary)' }}
              >
                {typeFilter === 'ALL'
                  ? '+ Create Data Group'
                  : `+ Create ${getStaticTypeConfig(typeFilter).singularLabel} Group`}
              </button>
            )}
          </div>

          {/* Search Form */}
          <form onSubmit={(e) => void handleSearchSubmit(e)} className="shrink-0 space-y-2">
            <label className="block text-xs font-semibold uppercase tracking-wide text-slate-600">
              Search Data Groups by Name, Group Code, Firm, Maker, or Assigned Item (Min 3 Chars)
            </label>
            <div className="flex flex-wrap items-center gap-2">
              <input
                type="text"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder="e.g., DG_EMEA, Commercial Paper, Euroclear, Apex, mfe_admin..."
                aria-label="Search Data Groups"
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
          </form>

          {/* Persistent Search Results List (Horizontal + Vertical Scroll) */}
          {hasSearched && (
            <div className="mt-4 min-h-0 flex-1 overflow-auto rounded-lg border border-slate-200 max-h-[calc(100vh-19rem)]">
              {results.length === 0 ? (
                <div className="px-4 py-6 text-center text-xs text-slate-500">
                  No matching Data Groups found for &ldquo;{query.trim()}&rdquo;
                  {typeFilter !== 'ALL' ? ` in ${getStaticTypeConfig(typeFilter).tabLabel}` : ''}.
                </div>
              ) : (
                <table className="min-w-full divide-y divide-slate-200 text-left text-xs">
                  <thead className="sticky top-0 z-10 bg-slate-50 text-slate-600 shadow-[0_1px_0_0_rgb(226,232,240)]">
                    <tr>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">Group Code</th>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">
                        Data Group Name
                      </th>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">Type</th>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">Region</th>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">Scope</th>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">Items</th>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">
                        Version &amp; Status
                      </th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100 bg-white">
                    {results.map((g) => {
                      const isSelected = panelMode === 'detail' && selectedGroup?.id === g.id;
                      const groupStaticType = resolveGroupStaticDataType(g);
                      return (
                        <tr
                          key={g.id}
                          aria-selected={isSelected}
                          onClick={() => handleRowClick(g)}
                          className={`cursor-pointer transition ${
                            isSelected ? 'bg-indigo-50/80' : 'hover:bg-slate-50'
                          }`}
                        >
                          <td className="whitespace-nowrap px-3 py-2.5 font-mono font-semibold text-indigo-700">
                            {g.groupCode}
                          </td>
                          <td className="whitespace-nowrap px-3 py-2.5 font-semibold text-slate-900">
                            {g.name}
                          </td>
                          <td className="whitespace-nowrap px-3 py-2.5">
                            <span className="rounded border border-indigo-200 bg-indigo-50 px-1.5 py-0.5 font-mono text-[10px] font-semibold text-indigo-800">
                              {groupStaticType}
                            </span>
                          </td>
                          <td className="whitespace-nowrap px-3 py-2.5 font-medium text-slate-700">
                            {g.region}
                          </td>
                          <td className="whitespace-nowrap px-3 py-2.5 text-slate-700">
                            {formatScopeLabel(g.isReusable, g.targetFirmId)}
                          </td>
                          <td className="whitespace-nowrap px-3 py-2.5 text-slate-700">
                            <span className="font-semibold text-slate-900">{g.items.length}</span>
                            {g.hasPendingEdit && g.pendingDraft && (
                              <span className="ml-1 text-[11px] text-amber-800">
                                (Draft: {g.pendingDraft.items.length})
                              </span>
                            )}
                          </td>
                          <td className="whitespace-nowrap px-3 py-2.5">
                            <div className="flex items-center gap-1.5">
                              <span className="rounded bg-slate-100 px-1.5 py-0.5 font-mono font-semibold text-slate-700">
                                v{g.version}
                              </span>
                              <StatusBadge status={g.status} />
                              {g.hasPendingEdit && g.pendingDraft && (
                                <StatusBadge
                                  status="HAS_PENDING_EDIT"
                                  label={`v${g.pendingDraft.version} Draft`}
                                />
                              )}
                            </div>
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
            aria-label="Resize Data Group search and details panels"
            aria-valuenow={Math.round(leftWidthPct)}
            aria-valuemin={MIN_LEFT_PCT}
            aria-valuemax={MAX_LEFT_PCT}
            tabIndex={0}
            title="Drag to resize panels (double-click to reset)"
            data-testid="data-group-detail-splitter"
            onPointerDown={handleSplitterPointerDown}
            onPointerMove={handleSplitterPointerMove}
            onPointerUp={handleSplitterPointerUp}
            onPointerCancel={handleSplitterPointerUp}
            onDoubleClick={() => setLeftWidthPct(DEFAULT_LEFT_PCT)}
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

        {/* RIGHT PANE: Collapsed Vertical Rail */}
        {hasDetailPane && isDetailCollapsed && (
          <div
            className="flex items-center justify-between gap-2 rounded-xl border px-3 py-2.5 shadow-xs lg:ml-3 lg:w-11 lg:shrink-0 lg:flex-col lg:justify-start lg:px-1.5 lg:py-3"
            style={{
              backgroundColor: 'var(--org-surface-card)',
              borderColor: 'var(--org-border-color)',
            }}
            data-testid="data-group-detail-collapsed-rail"
          >
            <button
              type="button"
              onClick={() => setIsDetailCollapsed(false)}
              aria-expanded={false}
              aria-label="Expand Data Group details panel"
              title="Expand Data Group details"
              data-testid="expand-data-group-detail-btn"
              className="inline-flex h-7 w-7 items-center justify-center rounded-lg border border-slate-200 bg-slate-50 text-xs font-bold text-slate-700 transition hover:border-indigo-300 hover:bg-indigo-50 hover:text-indigo-700"
            >
              &laquo;
            </button>

            <button
              type="button"
              onClick={() => setIsDetailCollapsed(false)}
              title={`Expand details for ${currentEntityLabel}${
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
                {currentEntityLabel}
              </span>
            </button>

            <button
              type="button"
              onClick={handleRequestClosePanel}
              aria-label="Close Data Group details panel"
              title="Close Data Group details"
              data-testid="close-collapsed-data-group-detail-btn"
              className="inline-flex h-7 w-7 items-center justify-center rounded-lg text-sm font-semibold text-slate-400 transition hover:bg-rose-50 hover:text-rose-700"
            >
              &times;
            </button>
          </div>
        )}

        {/* RIGHT PANE: Expanded Selected / Create Data Group Details */}
        {hasDetailPane && !isDetailCollapsed && displayedConfig && (
          <form
            onSubmit={(e) => void handleSubmitForm(e)}
            className="@container flex min-w-0 flex-1 flex-col overflow-hidden rounded-xl border shadow-xs lg:max-h-[calc(100vh-12rem)]"
            style={{
              backgroundColor: 'var(--org-surface-card)',
              borderColor: 'var(--org-border-color)',
            }}
            data-testid="data-group-detail-right-pane"
          >
            {/* Pinned Compact Title, Pending Status & Tabs Header */}
            <div className="shrink-0 space-y-2.5 border-b border-slate-200 px-4 py-3">
              <div className="flex flex-wrap items-center justify-between gap-2.5">
                <div className="flex min-w-0 flex-1 flex-wrap items-center gap-2">
                  <h3 className="truncate text-sm font-semibold text-slate-900">
                    {displayedConfig.name.trim() ||
                      (panelMode === 'create'
                        ? `New ${activePanelConfig.singularLabel} Data Group`
                        : selectedGroup?.name)}
                  </h3>

                  {/* Pending Status Only (when applicable) */}
                  {panelMode === 'detail' && selectedGroup?.status === 'PENDING_APPROVAL' && (
                    <StatusBadge status="PENDING_APPROVAL" />
                  )}

                  {panelMode === 'detail' &&
                    selectedGroup?.hasPendingEdit &&
                    selectedGroup.pendingDraft && (
                      <>
                        <StatusBadge
                          status="HAS_PENDING_EDIT"
                          label={`v${selectedGroup.pendingDraft.version} Pending`}
                        />
                        {isReadOnly && (
                          <div className="inline-flex rounded-md border border-amber-300 bg-amber-50/60 p-0.5">
                            <button
                              type="button"
                              onClick={() => setReadonlyVersionView('active')}
                              className={`rounded px-2 py-0.5 text-[11px] font-semibold transition ${
                                readonlyVersionView === 'active'
                                  ? 'bg-slate-900 text-white'
                                  : 'text-slate-700 hover:bg-white'
                              }`}
                            >
                              Active v{selectedGroup.version}
                            </button>
                            <button
                              type="button"
                              onClick={() => setReadonlyVersionView('pending')}
                              className={`rounded px-2 py-0.5 text-[11px] font-semibold transition ${
                                readonlyVersionView === 'pending'
                                  ? 'bg-amber-700 text-white'
                                  : 'text-amber-900 hover:bg-white'
                              }`}
                            >
                              Draft v{selectedGroup.pendingDraft.version}
                            </button>
                          </div>
                        )}
                      </>
                    )}
                </div>

                {/* Right Panel Window Actions: Collapse, Close */}
                <div className="flex shrink-0 items-center gap-1.5">
                  <button
                    type="button"
                    onClick={() => setIsDetailCollapsed(true)}
                    aria-expanded={true}
                    aria-label="Collapse Data Group details panel"
                    title="Collapse details panel"
                    data-testid="collapse-data-group-detail-btn"
                    className="inline-flex items-center gap-1 rounded-lg border border-slate-200 bg-slate-50 px-2.5 py-1 text-xs font-semibold text-slate-700 transition hover:border-slate-300 hover:bg-slate-100"
                  >
                    <span>Collapse</span>
                    <span aria-hidden="true">&raquo;</span>
                  </button>
                  <button
                    type="button"
                    onClick={handleRequestClosePanel}
                    aria-label="Close Data Group details panel"
                    title="Close details and clear selection"
                    data-testid="close-data-group-detail-btn"
                    className="inline-flex h-7 w-7 items-center justify-center rounded-lg border border-slate-200 bg-white text-sm font-semibold text-slate-500 transition hover:border-rose-200 hover:bg-rose-50 hover:text-rose-700"
                  >
                    &times;
                  </button>
                </div>
              </div>

              <div
                role="tablist"
                aria-label="Data Group details"
                className="flex flex-wrap gap-2"
              >
                <button
                  type="button"
                  role="tab"
                  id="tab-dg-items"
                  aria-selected={activeDetailTab === 'items'}
                  aria-controls="panel-dg-items"
                  onClick={() => setActiveDetailTab('items')}
                  className={`inline-flex items-center gap-2 rounded-lg px-3.5 py-1.5 text-xs font-semibold transition ${
                    activeDetailTab === 'items'
                      ? 'bg-slate-900 text-white'
                      : 'bg-slate-100 text-slate-700 hover:bg-slate-200'
                  }`}
                >
                  <span>Static Data Items</span>
                  <span
                    className={`rounded-full px-1.5 py-0.5 text-[10px] font-bold ${
                      activeDetailTab === 'items'
                        ? 'bg-white/20 text-white'
                        : 'bg-slate-200 text-slate-700'
                    }`}
                  >
                    {dualListModel.selectedIds.length}
                  </span>
                  {isItemsDirty && (
                    <span
                      className="h-2 w-2 rounded-full bg-amber-400"
                      title="Unsaved item changes"
                      aria-label="Unsaved item changes"
                    />
                  )}
                </button>

                <button
                  type="button"
                  role="tab"
                  id="tab-dg-config"
                  aria-selected={activeDetailTab === 'config'}
                  aria-controls="panel-dg-config"
                  onClick={() => setActiveDetailTab('config')}
                  className={`inline-flex items-center gap-2 rounded-lg px-3.5 py-1.5 text-xs font-semibold transition ${
                    activeDetailTab === 'config'
                      ? 'bg-slate-900 text-white'
                      : 'bg-slate-100 text-slate-700 hover:bg-slate-200'
                  }`}
                >
                  <span>Configuration &amp; Lifecycle</span>
                  {hasAnyMetaDiff && (
                    <span className="rounded-full bg-amber-100 px-1.5 py-0.5 text-[10px] font-bold text-amber-800">
                      diff
                    </span>
                  )}
                  {isConfigDirty && (
                    <span
                      className="h-2 w-2 rounded-full bg-amber-400"
                      title="Unsaved configuration changes"
                      aria-label="Unsaved configuration changes"
                    />
                  )}
                </button>
              </div>
            </div>

            {/* Scrollable Active Tab Body */}
            <div className="min-h-0 flex-1 overflow-y-auto p-5">
              {/* TAB 1: STATIC DATA ITEMS */}
              {activeDetailTab === 'items' && (
                <div
                  role="tabpanel"
                  id="panel-dg-items"
                  aria-labelledby="tab-dg-items"
                  className="space-y-4"
                >
                  {panelMode === 'create' && !isReadOnly && draftForm && (
                    <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-slate-200 bg-slate-50 px-3.5 py-2.5">
                      <span className="text-xs font-semibold text-slate-700">
                        Static Data Category (Homogeneous per Data Group):
                      </span>
                      <div className="inline-flex flex-wrap gap-1.5">
                        {STATIC_TYPE_CONFIGS.map((cfg) => {
                          const active = draftForm.staticDataType === cfg.staticDataType;
                          return (
                            <button
                              key={cfg.staticDataType}
                              type="button"
                              onClick={() => handleCreateTypeChange(cfg.staticDataType)}
                              className={`rounded-md border px-2.5 py-1 text-xs font-semibold transition ${
                                active
                                  ? 'border-indigo-300 bg-indigo-50 text-indigo-800'
                                  : 'border-slate-200 bg-white text-slate-700 hover:bg-slate-100'
                              }`}
                            >
                              {cfg.tabLabel} ({cfg.region})
                            </button>
                          );
                        })}
                      </div>
                    </div>
                  )}

                  {!isReadOnly &&
                    panelMode === 'detail' &&
                    selectedGroup?.status === 'ACTIVE' && (
                      <p className="text-xs text-slate-600">
                        {selectedGroup.hasPendingEdit && selectedGroup.pendingDraft ? (
                          <>
                            Editing Pending Draft{' '}
                            <strong>v{selectedGroup.pendingDraft.version}</strong>. Inline{' '}
                            <code>+ ADDED</code> and <code>- REMOVED</code> badges compare directly
                            against <strong>Active v{selectedGroup.version}</strong>.
                          </>
                        ) : (
                          <>
                            Staging changes here creates Pending Draft{' '}
                            <strong>v{selectedGroup.version + 1}</strong> while{' '}
                            <strong>Active v{selectedGroup.version}</strong> remains uninterrupted.
                          </>
                        )}
                      </p>
                    )}

                  <DualListBuilder
                    title={`${isReadOnly ? 'Inspect' : 'Assign'} ${activePanelConfig.pluralLabel} (${displayedConfig.region} · ${displayedConfig.staticDataType})`}
                    availableLabel={
                      isReadOnly && dualListModel.baselineIds
                        ? `Removed from Active v${selectedGroup?.version ?? ''}`
                        : `Available ${activePanelConfig.pluralLabel}`
                    }
                    assignedLabel={
                      isReadOnly &&
                      readonlyVersionView === 'pending' &&
                      selectedGroup?.pendingDraft
                        ? `Proposed v${selectedGroup.pendingDraft.version} ${activePanelConfig.pluralLabel}`
                        : `Included ${activePanelConfig.pluralLabel}`
                    }
                    options={dualListModel.options}
                    selectedIds={dualListModel.selectedIds}
                    baselineIds={dualListModel.baselineIds}
                    readOnly={isReadOnly}
                    emptyAvailableText={dualListModel.emptyAvailableText}
                    emptyAssignedText={`No ${activePanelConfig.pluralLabel.toLowerCase()} assigned`}
                    onChange={(next) =>
                      !isReadOnly && draftForm
                        ? setDraftForm({ ...draftForm, selectedCompositeIds: next })
                        : undefined
                    }
                  />
                </div>
              )}

              {/* TAB 2: CONFIGURATION & LIFECYCLE */}
              {activeDetailTab === 'config' && (
                <div
                  role="tabpanel"
                  id="panel-dg-config"
                  aria-labelledby="tab-dg-config"
                  className="space-y-5"
                >
                  {panelMode === 'create' && !isReadOnly && draftForm && (
                    <div className="rounded-lg border border-slate-200 bg-slate-50 p-3.5">
                      <label className="mb-1.5 block text-xs font-semibold text-slate-700">
                        Static Data Type &amp; Region
                      </label>
                      <div className="flex flex-wrap gap-2">
                        {STATIC_TYPE_CONFIGS.map((cfg) => {
                          const active = draftForm.staticDataType === cfg.staticDataType;
                          return (
                            <button
                              key={cfg.staticDataType}
                              type="button"
                              onClick={() => handleCreateTypeChange(cfg.staticDataType)}
                              className={`rounded-lg border px-3 py-1.5 text-xs font-semibold transition ${
                                active
                                  ? 'border-indigo-300 bg-indigo-50 text-indigo-800'
                                  : 'border-slate-200 bg-white text-slate-700 hover:bg-slate-100'
                              }`}
                            >
                              {cfg.pluralLabel} ({cfg.region})
                            </button>
                          );
                        })}
                      </div>
                    </div>
                  )}

                  {/* Core Metadata Fields */}
                  <div className="grid grid-cols-1 gap-4 @lg:grid-cols-3">
                    <div>
                      <div className="mb-1 flex flex-wrap items-center justify-between gap-1">
                        <label className="text-xs font-semibold text-slate-700">
                          Data Group Name {!isReadOnly && '*'}
                        </label>
                        {activeVersionMetaDiffs?.name && selectedGroup && (
                          <span className="rounded border border-amber-200 bg-amber-50 px-1.5 py-0.5 text-[10px] font-semibold text-amber-900">
                            Active v{selectedGroup.version}: {activeVersionMetaDiffs.name}
                          </span>
                        )}
                      </div>
                      <input
                        type="text"
                        disabled={isReadOnly}
                        value={displayedConfig.name}
                        onChange={(e) =>
                          draftForm && setDraftForm({ ...draftForm, name: e.target.value })
                        }
                        placeholder={activePanelConfig.namePlaceholder}
                        className="w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-xs text-slate-900 disabled:bg-slate-100 disabled:text-slate-700"
                      />
                    </div>

                    <div>
                      <label className="mb-1 block text-xs font-semibold text-slate-700">
                        Group Code{' '}
                        {panelMode === 'create' && !isReadOnly ? '(Optional)' : '(Locked)'}
                      </label>
                      <input
                        type="text"
                        disabled={isReadOnly || panelMode !== 'create'}
                        value={displayedConfig.groupCode}
                        onChange={(e) =>
                          draftForm && setDraftForm({ ...draftForm, groupCode: e.target.value })
                        }
                        placeholder="Auto-generated if blank"
                        className="w-full rounded-lg border border-slate-300 bg-white px-3 py-2 font-mono text-xs text-slate-900 disabled:bg-slate-100 disabled:text-slate-700"
                      />
                    </div>

                    <div>
                      <div className="mb-1 flex flex-wrap items-center justify-between gap-1">
                        <label className="text-xs font-semibold text-slate-700">Group Type</label>
                        {activeVersionMetaDiffs?.groupType && selectedGroup && (
                          <span className="rounded border border-amber-200 bg-amber-50 px-1.5 py-0.5 text-[10px] font-semibold text-amber-900">
                            Active v{selectedGroup.version}: {activeVersionMetaDiffs.groupType}
                          </span>
                        )}
                      </div>
                      <select
                        disabled={isReadOnly}
                        value={displayedConfig.groupType}
                        onChange={(e) =>
                          draftForm && setDraftForm({ ...draftForm, groupType: e.target.value })
                        }
                        className="w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-xs text-slate-900 disabled:bg-slate-100 disabled:text-slate-700"
                      >
                        <option value="ISSUER">ISSUER</option>
                        <option value="DEALER">DEALER</option>
                        <option value="DIRECT_ISSUANCE">DIRECT_ISSUANCE</option>
                        <option value="PRODUCT_BUNDLE">PRODUCT_BUNDLE</option>
                      </select>
                    </div>
                  </div>

                  {/* Behavioral Flags */}
                  <div className="grid grid-cols-1 gap-3 rounded-lg border border-slate-200 bg-slate-50/70 p-3.5 @lg:grid-cols-3">
                    <label className="flex items-start gap-2 text-xs text-slate-800">
                      <input
                        type="checkbox"
                        disabled={isReadOnly}
                        checked={displayedConfig.isReusable}
                        onChange={(e) =>
                          draftForm && setDraftForm({ ...draftForm, isReusable: e.target.checked })
                        }
                        className="mt-0.5 rounded border-slate-300"
                      />
                      <span className="min-w-0 flex-1">
                        <span className="flex flex-wrap items-center gap-1.5">
                          <strong>Reusable Template</strong>
                          {activeVersionMetaDiffs?.scope && selectedGroup && (
                            <span className="rounded border border-amber-200 bg-amber-50 px-1.5 py-0.5 text-[10px] font-semibold text-amber-900">
                              Active v{selectedGroup.version}: {activeVersionMetaDiffs.scope}
                            </span>
                          )}
                        </span>
                        <span className="block text-[11px] text-slate-500">
                          Uncheck to target a specific client firm
                        </span>
                      </span>
                    </label>

                    <label className="flex items-start gap-2 text-xs text-slate-800">
                      <input
                        type="checkbox"
                        disabled={isReadOnly}
                        checked={displayedConfig.allowsDirectIssuance}
                        onChange={(e) =>
                          draftForm &&
                          setDraftForm({
                            ...draftForm,
                            allowsDirectIssuance: e.target.checked,
                          })
                        }
                        className="mt-0.5 rounded border-slate-300"
                      />
                      <span className="min-w-0 flex-1">
                        <span className="flex flex-wrap items-center gap-1.5">
                          <strong>Allows Direct Issuance</strong>
                          {activeVersionMetaDiffs?.allowsDirectIssuance && selectedGroup && (
                            <span className="rounded border border-amber-200 bg-amber-50 px-1.5 py-0.5 text-[10px] font-semibold text-amber-900">
                              Active v{selectedGroup.version}:{' '}
                              {activeVersionMetaDiffs.allowsDirectIssuance}
                            </span>
                          )}
                        </span>
                        <span className="block text-[11px] text-slate-500">
                          Enables self-service ISIN/CUSIP menu
                        </span>
                      </span>
                    </label>

                    <label className="flex items-start gap-2 text-xs text-slate-800">
                      <input
                        type="checkbox"
                        disabled={isReadOnly}
                        checked={displayedConfig.placingDealerRestricted}
                        onChange={(e) =>
                          draftForm &&
                          setDraftForm({
                            ...draftForm,
                            placingDealerRestricted: e.target.checked,
                          })
                        }
                        className="mt-0.5 rounded border-slate-300"
                      />
                      <span className="min-w-0 flex-1">
                        <span className="flex flex-wrap items-center gap-1.5">
                          <strong>Placing Dealer Restricted</strong>
                          {activeVersionMetaDiffs?.placingDealerRestricted && selectedGroup && (
                            <span className="rounded border border-amber-200 bg-amber-50 px-1.5 py-0.5 text-[10px] font-semibold text-amber-900">
                              Active v{selectedGroup.version}:{' '}
                              {activeVersionMetaDiffs.placingDealerRestricted}
                            </span>
                          )}
                        </span>
                        <span className="block text-[11px] text-slate-500">
                          Enforces payment/funding visibility wall
                        </span>
                      </span>
                    </label>
                  </div>

                  {!displayedConfig.isReusable && (
                    <div>
                      <label className="mb-1 block text-xs font-semibold text-slate-700">
                        Target External Firm ID
                      </label>
                      <input
                        type="text"
                        disabled={isReadOnly}
                        value={displayedConfig.targetFirmId}
                        onChange={(e) =>
                          draftForm &&
                          setDraftForm({ ...draftForm, targetFirmId: e.target.value })
                        }
                        placeholder="e.g., Global_Issuer_PLC"
                        className="w-full max-w-sm rounded-lg border border-slate-300 bg-white px-3 py-2 text-xs text-slate-900 disabled:bg-slate-100 disabled:text-slate-700"
                      />
                    </div>
                  )}

                  {/* Audit & Version Lineage Metadata (Existing Data Groups) */}
                  {panelMode === 'detail' && selectedGroup && (
                    <div className="rounded-lg border border-slate-200 bg-white p-4 text-xs">
                      <h4 className="mb-2.5 text-xs font-semibold uppercase tracking-wide text-slate-600">
                        Version Lineage &amp; Maker / Checker
                      </h4>
                      <div className="grid grid-cols-1 gap-2.5 text-slate-700 @md:grid-cols-2">
                        <div>
                          <span className="font-semibold text-slate-900">Record ID:</span>{' '}
                          <code>{selectedGroup.id}</code>
                        </div>
                        <div>
                          <span className="font-semibold text-slate-900">Status &amp; Version:</span>{' '}
                          v{selectedGroup.version} ({selectedGroup.status})
                        </div>
                        <div>
                          <span className="font-semibold text-slate-900">Maker:</span>{' '}
                          <code>{selectedGroup.makerId}</code>
                        </div>
                        <div>
                          <span className="font-semibold text-slate-900">Checker:</span>{' '}
                          {selectedGroup.checkerId ? (
                            <code>{selectedGroup.checkerId}</code>
                          ) : (
                            <span className="text-slate-400">Pending / None</span>
                          )}
                        </div>
                      </div>

                      {selectedGroup.hasPendingEdit && selectedGroup.pendingDraft && (
                        <div className="mt-3 rounded-md border border-amber-200 bg-amber-50/60 p-3 text-amber-950">
                          <div className="font-semibold">
                            Staged Pending Draft: v{selectedGroup.pendingDraft.version} (
                            <code>{selectedGroup.pendingDraft.draftId}</code>)
                          </div>
                          <div className="mt-0.5 text-[11px]">
                            Draft Maker: <code>{selectedGroup.pendingDraft.makerId}</code> &middot;{' '}
                            {selectedGroup.pendingDraft.items.length} item(s) staged for Checker
                            review in Pending Approvals.
                          </div>
                        </div>
                      )}
                    </div>
                  )}

                  {/* Lifecycle Danger / State Actions (Edit Mode on Existing Groups) */}
                  {!isReadOnly && panelMode === 'detail' && selectedGroup && (
                    <div className="flex flex-wrap items-center justify-between gap-3 rounded-lg border border-slate-200 bg-slate-50/70 p-4 text-xs">
                      <div>
                        <h4 className="font-semibold text-slate-900">Lifecycle Actions</h4>
                        <p className="mt-0.5 text-slate-500">
                          {selectedGroup.status === 'ACTIVE'
                            ? 'Active Data Groups can be deactivated (is_active = false). Unapproved pending child drafts can be discarded without affecting the active version.'
                            : 'Unapproved v1 drafts in PENDING_APPROVAL can be permanently deleted.'}
                        </p>
                      </div>

                      <div className="flex flex-wrap items-center gap-2">
                        {selectedGroup.hasPendingEdit && selectedGroup.pendingDraft && (
                          <button
                            type="button"
                            disabled={submitting}
                            onClick={() =>
                              void handleDeleteDraft(
                                selectedGroup.pendingDraft!.draftId,
                                `${selectedGroup.name} (v${selectedGroup.pendingDraft!.version})`,
                                false
                              )
                            }
                            className="rounded-lg border border-rose-300 bg-rose-50 px-3 py-1.5 font-semibold text-rose-800 hover:bg-rose-100 disabled:opacity-50"
                          >
                            Discard v{selectedGroup.pendingDraft.version} Draft
                          </button>
                        )}

                        {selectedGroup.status === 'PENDING_APPROVAL' && (
                          <button
                            type="button"
                            disabled={submitting}
                            onClick={() =>
                              void handleDeleteDraft(selectedGroup.id, selectedGroup.name, true)
                            }
                            className="rounded-lg border border-rose-300 bg-rose-50 px-3 py-1.5 font-semibold text-rose-800 hover:bg-rose-100 disabled:opacity-50"
                          >
                            Delete Draft
                          </button>
                        )}

                        {selectedGroup.status === 'ACTIVE' && (
                          <button
                            type="button"
                            disabled={submitting}
                            onClick={() => void handleDeactivate(selectedGroup)}
                            className="rounded-lg border border-amber-300 bg-amber-50 px-3 py-1.5 font-semibold text-amber-900 hover:bg-amber-100 disabled:opacity-50"
                          >
                            Deactivate Data Group
                          </button>
                        )}
                      </div>
                    </div>
                  )}
                </div>
              )}
            </div>

            {/* Pinned Submit Footer (Edit Mode Only) */}
            {!isReadOnly && draftForm && (
              <div
                className="flex shrink-0 flex-wrap items-center justify-between gap-3 border-t px-5 py-3.5"
                style={{
                  backgroundColor: 'var(--org-surface-subtle)',
                  borderColor: 'var(--org-border-color)',
                }}
              >
                <span className="text-xs text-slate-500">
                  SOD-02 Mandatory: Another <code>MFE_ADMIN_BIZ</code> user must approve before
                  activation.
                </span>

                <div className="flex items-center gap-2">
                  {hasUnsavedChanges && (
                    <button
                      type="button"
                      disabled={submitting}
                      onClick={handleResetChanges}
                      className="rounded-lg border border-slate-300 bg-white px-3.5 py-2 text-xs font-semibold text-slate-700 hover:bg-slate-50"
                    >
                      Reset
                    </button>
                  )}

                  <button
                    type="submit"
                    disabled={submitting || draftForm.selectedCompositeIds.length === 0}
                    className="rounded-lg px-4 py-2 text-xs font-semibold text-white shadow-xs transition disabled:opacity-50"
                    style={{ backgroundColor: 'var(--org-brand-primary)' }}
                  >
                    {panelMode === 'create'
                      ? 'Submit New Data Group for Approval'
                      : selectedGroup?.status === 'ACTIVE'
                        ? `Submit v${selectedGroup.pendingDraft?.version ?? selectedGroup.version + 1} Draft for Approval`
                        : 'Update Pending Draft'}
                  </button>
                </div>
              </div>
            )}
          </form>
        )}
      </div>
    </div>
  );
};
