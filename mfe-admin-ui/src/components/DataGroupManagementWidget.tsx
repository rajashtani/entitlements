import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { AdminApiClient } from '../api/adminApi';
import type {
  DataGroup,
  DataGroupItem,
  DataGroupItemInput,
  DataGroupScope,
  DataGroupVisibilityPolicy,
  DualListOption,
  FirmSummary,
  StaticDataItem,
  StaticDataType,
} from '../types/admin';
import {
  allowedTypesForScope,
  defaultScopeForRegionFlags,
  getScopeMeta,
} from '../utils/dataGroupPolicy';
import {
  DATA_GROUP_ENTITIES,
  DataGroupEntityTab,
  getEntityMeta,
} from './DataGroupEntityTab';
import { DataGroupOverviewTab } from './DataGroupOverviewTab';
import { StatusBadge } from './StatusBadge';

export interface DataGroupManagementWidgetProps {
  api: AdminApiClient;
  mode: 'edit' | 'readonly';
  onDataChanged?: () => Promise<void> | void;
  onNotify?: (banner: { type: 'success' | 'error'; text: string }) => void;
}

const MIN_CHARS = 3;
const DEFAULT_LEFT_PCT = 42;
const MIN_LEFT_PCT = 25;
const MAX_LEFT_PCT = 70;

type PanelMode = 'closed' | 'detail' | 'create';
type DetailTab = 'overview' | StaticDataType;
type ReadonlyVersionView = 'active' | 'pending';

interface DataGroupFormState {
  name: string;
  dataScope: DataGroupScope;
  isReusable: boolean;
  targetFirmId: string;
  itemsByType: Record<StaticDataType, string[]>;
}

type PendingTransition =
  | { kind: 'select'; group: DataGroup }
  | { kind: 'create' }
  | { kind: 'close' };

function areStringSetsEqual(a: string[], b: string[]): boolean {
  const setA = Array.from(new Set(a)).sort();
  const setB = Array.from(new Set(b)).sort();
  if (setA.length !== setB.length) return false;
  for (let i = 0; i < setA.length; i += 1) {
    if (setA[i] !== setB[i]) return false;
  }
  return true;
}

function groupItemIdsByType(items: DataGroupItem[]): Record<StaticDataType, string[]> {
  const grouped: Record<StaticDataType, string[]> = {
    PRODUCT: [],
    ISSUING_AGENCY: [],
    DEALER: [],
  };
  for (const it of items) {
    if (
      it.staticDataType === 'PRODUCT' ||
      it.staticDataType === 'ISSUING_AGENCY' ||
      it.staticDataType === 'DEALER'
    ) {
      if (!grouped[it.staticDataType].includes(it.staticDataId)) {
        grouped[it.staticDataType].push(it.staticDataId);
      }
    }
  }
  return grouped;
}

function buildFormFromGroup(group: DataGroup): DataGroupFormState {
  const draft = group.pendingDraft;
  const sourceItems = draft ? draft.items : group.items;
  return {
    name: draft ? draft.name : group.name,
    dataScope: (draft ? draft.dataScope : group.dataScope) ?? 'ALL',
    isReusable: draft ? draft.isReusable : group.isReusable,
    targetFirmId: (draft ? draft.targetFirmId : group.targetFirmId) ?? '',
    itemsByType: groupItemIdsByType(sourceItems),
  };
}

function buildCreateForm(defaultScope: DataGroupScope = 'ALL'): DataGroupFormState {
  return {
    name: '',
    dataScope: defaultScope,
    isReusable: true,
    targetFirmId: '',
    itemsByType: {
      PRODUCT: [],
      ISSUING_AGENCY: [],
      DEALER: [],
    },
  };
}

function formatScopeLabel(
  isReusable: boolean,
  targetFirmId: string | null | undefined,
  firmNamesById?: Map<string, string>
): string {
  if (isReusable) return 'Generic Template';
  const trimmed = (targetFirmId ?? '').trim();
  if (!trimmed) return 'Firm-Specific';
  const firmName = firmNamesById?.get(trimmed);
  return firmName ? `Firm: ${firmName}` : `Firm: ${trimmed}`;
}

function formatEntitySummary(items: DataGroupItem[]): string {
  const counts = groupItemIdsByType(items);
  const parts: string[] = [];
  for (const meta of DATA_GROUP_ENTITIES) {
    const count = counts[meta.staticDataType].length;
    if (count > 0) {
      parts.push(`${count} ${count === 1 ? meta.singularLabel : meta.tabLabel}`);
    }
  }
  return parts.length > 0 ? parts.join(' · ') : 'No items';
}

/**
 * Generic, region-agnostic Data Groups Search + List + Independent-Tab Editor widget.
 * - Left pane searches across ALL Data Groups (no forced single-category filter).
 * - Right pane exposes 4 independent tabs: Overview, Products, Agencies, Dealers.
 * - Editable mode (`mode="edit"`) for MFE_ADMIN_BIZ; read-only (`mode="readonly"`) for GIDA / IT Support.
 */
export const DataGroupManagementWidget: React.FC<DataGroupManagementWidgetProps> = ({
  api,
  mode,
  onDataChanged,
  onNotify,
}) => {
  const isReadOnly = mode === 'readonly';

  // Search state
  const [query, setQuery] = useState('');
  const [results, setResults] = useState<DataGroup[]>([]);
  const [hasSearched, setHasSearched] = useState(false);
  const [searching, setSearching] = useState(false);
  const [searchError, setSearchError] = useState<string | null>(null);
  const [localBanner, setLocalBanner] = useState<{
    type: 'success' | 'error';
    text: string;
  } | null>(null);

  // Reference data catalogs + Client firm directory + Flag-driven visibility policy
  const [staticCatalog, setStaticCatalog] = useState<Record<StaticDataType, StaticDataItem[]>>({
    PRODUCT: [],
    DEALER: [],
    ISSUING_AGENCY: [],
  });
  const [clientFirms, setClientFirms] = useState<FirmSummary[]>([]);
  const [visibilityPolicy, setVisibilityPolicy] = useState<DataGroupVisibilityPolicy | null>(null);

  // Detail / create / edit panel state
  const [panelMode, setPanelMode] = useState<PanelMode>('closed');
  const [selectedGroup, setSelectedGroup] = useState<DataGroup | null>(null);
  const [draftForm, setDraftForm] = useState<DataGroupFormState | null>(null);
  const [initialForm, setInitialForm] = useState<DataGroupFormState | null>(null);
  const [activeDetailTab, setActiveDetailTab] = useState<DetailTab>('overview');
  const [readonlyVersionView, setReadonlyVersionView] = useState<ReadonlyVersionView>('active');
  const [pendingTransition, setPendingTransition] = useState<PendingTransition | null>(null);
  const [submitting, setSubmitting] = useState(false);

  // Split pane & collapsible right rail state
  const splitContainerRef = useRef<HTMLDivElement | null>(null);
  const [leftWidthPct, setLeftWidthPct] = useState<number>(DEFAULT_LEFT_PCT);
  const [isDetailCollapsed, setIsDetailCollapsed] = useState(false);
  const [isDragging, setIsDragging] = useState(false);

  const reportError = useCallback(
    (text: string) => {
      if (onNotify) onNotify({ type: 'error', text });
      else setLocalBanner({ type: 'error', text });
    },
    [onNotify]
  );

  const reportSuccess = useCallback(
    (text: string) => {
      if (onNotify) onNotify({ type: 'success', text });
      else setLocalBanner({ type: 'success', text });
    },
    [onNotify]
  );

  // Load static data catalogs & active Client firms once on mount
  useEffect(() => {
    let cancelled = false;
    const loadCatalogs = async () => {
      try {
        const [products, dealers, agencies, firms, policy] = await Promise.all([
          api.getStaticData('PRODUCT'),
          api.getStaticData('DEALER'),
          api.getStaticData('ISSUING_AGENCY'),
          api.listFirms(),
          api.getDataGroupVisibilityPolicy(),
        ]);
        if (!cancelled) {
          setStaticCatalog({
            PRODUCT: products,
            DEALER: dealers,
            ISSUING_AGENCY: agencies,
          });
          setClientFirms(firms);
          setVisibilityPolicy(policy);
        }
      } catch (err) {
        if (!cancelled) {
          reportError(
            err instanceof Error ? err.message : 'Failed to load Static Data catalog'
          );
        }
      }
    };
    void loadCatalogs();
    return () => {
      cancelled = true;
    };
  }, [api, reportError]);

  const firmNamesById = useMemo(() => {
    const map = new Map<string, string>();
    for (const f of clientFirms) {
      map.set(f.firmId, f.firmName || f.name);
    }
    return map;
  }, [clientFirms]);

  const runSearch = useCallback(
    async (rawQuery: string): Promise<DataGroup[] | null> => {
      const trimmed = rawQuery.trim();
      setSearchError(null);
      setLocalBanner(null);

      if (trimmed.length < MIN_CHARS) {
        setSearchError(`Type at least ${MIN_CHARS} characters to search.`);
        setResults([]);
        setHasSearched(false);
        return null;
      }

      setSearching(true);
      try {
        const items = await api.listDataGroups(undefined, trimmed);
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
    await runSearch(query);
  };

  const handleClearSearch = () => {
    setQuery('');
    setResults([]);
    setHasSearched(false);
    setSearchError(null);
  };

  // Per-tab dirty tracking
  const isOverviewDirty = useMemo(() => {
    if (isReadOnly || !draftForm || !initialForm) return false;
    const normDraftFirm = draftForm.isReusable ? '' : draftForm.targetFirmId.trim();
    const normInitFirm = initialForm.isReusable ? '' : initialForm.targetFirmId.trim();
    return (
      draftForm.name.trim() !== initialForm.name.trim() ||
      draftForm.dataScope !== initialForm.dataScope ||
      draftForm.isReusable !== initialForm.isReusable ||
      normDraftFirm !== normInitFirm
    );
  }, [isReadOnly, draftForm, initialForm]);

  const dirtyEntityTypes = useMemo((): Record<StaticDataType, boolean> => {
    const dirty: Record<StaticDataType, boolean> = {
      PRODUCT: false,
      ISSUING_AGENCY: false,
      DEALER: false,
    };
    if (isReadOnly || !draftForm || !initialForm) return dirty;
    for (const meta of DATA_GROUP_ENTITIES) {
      dirty[meta.staticDataType] = !areStringSetsEqual(
        draftForm.itemsByType[meta.staticDataType],
        initialForm.itemsByType[meta.staticDataType]
      );
    }
    return dirty;
  }, [isReadOnly, draftForm, initialForm]);

  const hasUnsavedChanges =
    isOverviewDirty ||
    dirtyEntityTypes.PRODUCT ||
    dirtyEntityTypes.ISSUING_AGENCY ||
    dirtyEntityTypes.DEALER;

  const dirtyTabNames = useMemo(() => {
    const names: string[] = [];
    if (isOverviewDirty) names.push('Overview');
    for (const meta of DATA_GROUP_ENTITIES) {
      if (dirtyEntityTypes[meta.staticDataType]) {
        names.push(meta.tabLabel);
      }
    }
    return names;
  }, [isOverviewDirty, dirtyEntityTypes]);

  const applySelectGroup = useCallback((group: DataGroup) => {
    const form = buildFormFromGroup(group);
    setPanelMode('detail');
    setSelectedGroup(group);
    setDraftForm(form);
    setInitialForm(form);
    setReadonlyVersionView(group.hasPendingEdit && group.pendingDraft ? 'pending' : 'active');
    setActiveDetailTab('overview');
    setPendingTransition(null);
    setIsDetailCollapsed(false);
  }, []);

  const applyOpenCreate = useCallback(() => {
    const form = buildCreateForm(visibilityPolicy?.defaultCreationScope ?? 'ALL');
    setPanelMode('create');
    setSelectedGroup(null);
    setDraftForm(form);
    setInitialForm(form);
    setActiveDetailTab('overview');
    setPendingTransition(null);
    setIsDetailCollapsed(false);
  }, [visibilityPolicy]);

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
    if (pendingTransition.kind === 'select') applySelectGroup(pendingTransition.group);
    else if (pendingTransition.kind === 'create') applyOpenCreate();
    else applyClosePanel();
  }, [pendingTransition, applySelectGroup, applyOpenCreate, applyClosePanel]);

  const handleRowClick = useCallback(
    (group: DataGroup) => {
      if (panelMode === 'detail' && selectedGroup?.id === group.id) {
        if (isDetailCollapsed) setIsDetailCollapsed(false);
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
      itemsByType: {
        PRODUCT: [...initialForm.itemsByType.PRODUCT],
        ISSUING_AGENCY: [...initialForm.itemsByType.ISSUING_AGENCY],
        DEALER: [...initialForm.itemsByType.DEALER],
      },
    });
  }, [initialForm]);

  const refreshAfterMutation = useCallback(
    async (focusGroupId?: string, focusLookupHint?: string) => {
      await onDataChanged?.();
      let latestList: DataGroup[] | null = null;
      if (hasSearched && query.trim().length >= MIN_CHARS) {
        latestList = await runSearch(query);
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
          const fetched = await api.listDataGroups(undefined, focusLookupHint.trim());
          const matched = fetched.find(
            (g) => g.id === focusGroupId || g.pendingDraft?.draftId === focusGroupId
          );
          if (matched) applySelectGroup(matched);
        } catch {
          // Non-fatal: active notification already shown
        }
      }
    },
    [api, onDataChanged, hasSearched, query, runSearch, applySelectGroup]
  );

  const handleSubmitForm = async (e: React.FormEvent) => {
    e.preventDefault();
    if (isReadOnly || !draftForm) return;

    if (!draftForm.name.trim()) {
      setActiveDetailTab('overview');
      reportError('Data Group Name is required.');
      return;
    }

    if (!draftForm.isReusable && !draftForm.targetFirmId.trim()) {
      setActiveDetailTab('overview');
      reportError('Select a Target Client Firm or mark this Data Group as a Generic Template.');
      return;
    }

    const allowedTypes = allowedTypesForScope(draftForm.dataScope);
    const items: DataGroupItemInput[] = [];
    for (const meta of DATA_GROUP_ENTITIES) {
      if (!allowedTypes.includes(meta.staticDataType)) continue;
      for (const staticDataId of draftForm.itemsByType[meta.staticDataType]) {
        items.push({ staticDataType: meta.staticDataType, staticDataId });
      }
    }

    if (items.length === 0) {
      setActiveDetailTab(allowedTypes[0] ?? 'PRODUCT');
      reportError(
        `Assign at least one item matching scope '${getScopeMeta(draftForm.dataScope).label}' before submitting.`
      );
      return;
    }

    setSubmitting(true);
    setLocalBanner(null);

    const payload = {
      name: draftForm.name.trim(),
      targetFirmId: draftForm.isReusable ? null : draftForm.targetFirmId.trim(),
      dataScope: draftForm.dataScope,
      items,
    };

    try {
      if (panelMode === 'create') {
        const created = await api.createDataGroup(payload);
        reportSuccess(
          `Created Data Group '${created.name}' (${created.id}) in PENDING_APPROVAL. Requires 4-eyes approval by a different MFE_ADMIN_BIZ.`
        );
        applySelectGroup(created);
        await refreshAfterMutation(created.id, created.id);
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

  // Displayed config values (supports readonly Active vs. Pending Draft toggle + edit form)
  const displayedConfig = useMemo((): DataGroupFormState | null => {
    if (!isReadOnly && draftForm) {
      return draftForm;
    }
    if (!selectedGroup) return null;
    if (
      readonlyVersionView === 'pending' &&
      selectedGroup.hasPendingEdit &&
      selectedGroup.pendingDraft
    ) {
      const d = selectedGroup.pendingDraft;
      return {
        name: d.name,
        dataScope: d.dataScope ?? 'ALL',
        isReusable: d.isReusable,
        targetFirmId: d.targetFirmId ?? '',
        itemsByType: groupItemIdsByType(d.items),
      };
    }
    return {
      name: selectedGroup.name,
      dataScope: selectedGroup.dataScope ?? 'ALL',
      isReusable: selectedGroup.isReusable,
      targetFirmId: selectedGroup.targetFirmId ?? '',
      itemsByType: groupItemIdsByType(selectedGroup.items),
    };
  }, [isReadOnly, draftForm, selectedGroup, readonlyVersionView]);

  // Inline diff indicators against Active vN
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
      name: displayedConfig.name.trim() !== selectedGroup.name.trim() ? selectedGroup.name : null,
      scope:
        displayedConfig.isReusable !== selectedGroup.isReusable || currentFirm !== activeFirm
          ? formatScopeLabel(selectedGroup.isReusable, selectedGroup.targetFirmId, firmNamesById)
          : null,
    };
  }, [panelMode, selectedGroup, displayedConfig, firmNamesById]);

  const entityDiffByType = useMemo((): Record<StaticDataType, boolean> => {
    const result: Record<StaticDataType, boolean> = {
      PRODUCT: false,
      ISSUING_AGENCY: false,
      DEALER: false,
    };
    if (
      panelMode !== 'detail' ||
      !selectedGroup ||
      selectedGroup.status !== 'ACTIVE' ||
      !displayedConfig
    ) {
      return result;
    }
    const activeByType = groupItemIdsByType(selectedGroup.items);
    for (const meta of DATA_GROUP_ENTITIES) {
      result[meta.staticDataType] = !areStringSetsEqual(
        activeByType[meta.staticDataType],
        displayedConfig.itemsByType[meta.staticDataType]
      );
    }
    return result;
  }, [panelMode, selectedGroup, displayedConfig]);

  // Build entity tab options & baseline for the active entity tab
  const buildEntityTabProps = useCallback(
    (entityType: StaticDataType) => {
      const meta = getEntityMeta(entityType);

      if (isReadOnly && selectedGroup) {
        const showingPending =
          readonlyVersionView === 'pending' &&
          selectedGroup.hasPendingEdit &&
          selectedGroup.pendingDraft != null;

        const activeItems = selectedGroup.items.filter((it) => it.staticDataType === entityType);
        const draftItems = (selectedGroup.pendingDraft?.items ?? []).filter(
          (it) => it.staticDataType === entityType
        );
        const unionItems = showingPending ? [...activeItems, ...draftItems] : activeItems;

        const byId = new Map<string, DualListOption>();
        for (const it of unionItems) {
          if (!byId.has(it.staticDataId)) {
            byId.set(it.staticDataId, {
              id: it.staticDataId,
              label: it.name,
              sublabel: `${it.code} · ${it.staticDataId}`,
            });
          }
        }

        const activeIds = activeItems.map((it) => it.staticDataId);
        const pendingIds = draftItems.map((it) => it.staticDataId);

        return {
          options: Array.from(byId.values()),
          selectedIds: showingPending ? pendingIds : activeIds,
          baselineIds: showingPending ? activeIds : undefined,
          availableLabel: showingPending
            ? `Removed from Active v${selectedGroup.version}`
            : `Available ${meta.pluralLabel}`,
          assignedLabel:
            showingPending && selectedGroup.pendingDraft
              ? `Proposed v${selectedGroup.pendingDraft.version} ${meta.pluralLabel}`
              : `Included ${meta.pluralLabel}`,
          emptyAvailableText: showingPending
            ? `No ${meta.pluralLabel.toLowerCase()} removed in pending draft`
            : `All assigned ${meta.pluralLabel.toLowerCase()} are shown on the right`,
        };
      }

      const byId = new Map<string, DualListOption>();
      for (const item of staticCatalog[entityType] ?? []) {
        byId.set(item.id, {
          id: item.id,
          label: item.name,
          sublabel: `${item.code} · ${item.id}`,
        });
      }
      const fallbackItems: DataGroupItem[] = [
        ...(selectedGroup?.items ?? []),
        ...(selectedGroup?.pendingDraft?.items ?? []),
      ];
      for (const it of fallbackItems) {
        if (it.staticDataType === entityType && !byId.has(it.staticDataId)) {
          byId.set(it.staticDataId, {
            id: it.staticDataId,
            label: it.name,
            sublabel: `${it.code} · ${it.staticDataId}`,
          });
        }
      }

      const baselineIds =
        panelMode === 'detail' && selectedGroup?.status === 'ACTIVE'
          ? selectedGroup.items
              .filter((it) => it.staticDataType === entityType)
              .map((it) => it.staticDataId)
          : undefined;

      return {
        options: Array.from(byId.values()),
        selectedIds: draftForm?.itemsByType[entityType] ?? [],
        baselineIds,
        availableLabel: `Available ${meta.pluralLabel}`,
        assignedLabel: `Included ${meta.pluralLabel}`,
        emptyAvailableText: `All available ${meta.pluralLabel.toLowerCase()} are included`,
      };
    },
    [isReadOnly, selectedGroup, readonlyVersionView, staticCatalog, panelMode, draftForm]
  );

  const handleEntitySelectionChange = useCallback(
    (entityType: StaticDataType, nextIds: string[]) => {
      if (isReadOnly) return;
      setDraftForm((prev) => {
        if (!prev) return prev;
        return {
          ...prev,
          itemsByType: {
            ...prev.itemsByType,
            [entityType]: nextIds,
          },
        };
      });
    },
    [isReadOnly]
  );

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
      ? draftForm?.name.trim() || 'New Data Group'
      : selectedGroup?.name ?? '';

  const isCurrentScopeLocked =
    panelMode === 'detail' && selectedGroup != null ? Boolean(selectedGroup.scopeLocked) : false;

  const visibleEntityMetas = useMemo(() => {
    const scope = displayedConfig?.dataScope ?? 'ALL';
    const allowed = new Set(allowedTypesForScope(scope));
    return DATA_GROUP_ENTITIES.filter((meta) => allowed.has(meta.staticDataType));
  }, [displayedConfig?.dataScope]);

  const handleDataScopeChange = useCallback(
    (nextScope: DataGroupScope) => {
      if (isReadOnly || isCurrentScopeLocked) return;
      const allowed = new Set(allowedTypesForScope(nextScope));
      setDraftForm((prev) => {
        if (!prev) return prev;
        return {
          ...prev,
          dataScope: nextScope,
          itemsByType: {
            PRODUCT: allowed.has('PRODUCT') ? prev.itemsByType.PRODUCT : [],
            ISSUING_AGENCY: allowed.has('ISSUING_AGENCY') ? prev.itemsByType.ISSUING_AGENCY : [],
            DEALER: allowed.has('DEALER') ? prev.itemsByType.DEALER : [],
          },
        };
      });
      if (activeDetailTab !== 'overview' && !allowed.has(activeDetailTab)) {
        setActiveDetailTab('overview');
      }
    },
    [isReadOnly, isCurrentScopeLocked, activeDetailTab]
  );

  const handleAssignmentScopeChange = useCallback(
    (nextIsReusable: boolean, nextTargetFirmId: string) => {
      if (isReadOnly) return;
      setDraftForm((prev) => {
        if (!prev) return prev;
        let nextDataScope = prev.dataScope;
        let nextItemsByType = prev.itemsByType;
        if (!isCurrentScopeLocked && !nextIsReusable && nextTargetFirmId.trim()) {
          const firm = clientFirms.find((f) => f.firmId === nextTargetFirmId.trim());
          const hasAnyItems =
            prev.itemsByType.PRODUCT.length +
              prev.itemsByType.ISSUING_AGENCY.length +
              prev.itemsByType.DEALER.length >
            0;
          if (firm && !hasAnyItems) {
            nextDataScope = defaultScopeForRegionFlags(visibilityPolicy, firm.region, 'External');
            const allowed = new Set(allowedTypesForScope(nextDataScope));
            nextItemsByType = {
              PRODUCT: allowed.has('PRODUCT') ? prev.itemsByType.PRODUCT : [],
              ISSUING_AGENCY: allowed.has('ISSUING_AGENCY') ? prev.itemsByType.ISSUING_AGENCY : [],
              DEALER: allowed.has('DEALER') ? prev.itemsByType.DEALER : [],
            };
          }
        }
        return {
          ...prev,
          isReusable: nextIsReusable,
          targetFirmId: nextTargetFirmId,
          dataScope: nextDataScope,
          itemsByType: nextItemsByType,
        };
      });
    },
    [isReadOnly, isCurrentScopeLocked, clientFirms, visibilityPolicy]
  );

  const totalSelectedItems = displayedConfig
    ? visibleEntityMetas.reduce(
        (acc, meta) => acc + displayedConfig.itemsByType[meta.staticDataType].length,
        0
      )
    : 0;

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
            You have unsaved changes in <strong>{dirtyTabNames.join(', ')}</strong> for{' '}
            <strong>{currentEntityLabel}</strong>.{' '}
            {pendingTransition.kind === 'select' ? (
              <>
                Switch to <strong>{pendingTransition.group.name}</strong> and discard those edits?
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
        {/* LEFT PANE: Unified Search Form & Persistent Results Table */}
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
          <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
            <h3 className="text-sm font-semibold text-slate-900">Data Groups</h3>
            {!isReadOnly && (
              <button
                type="button"
                onClick={handleCreateClick}
                data-testid="create-data-group-btn"
                className="rounded-lg px-3.5 py-1.5 text-xs font-semibold text-white shadow-xs transition"
                style={{ backgroundColor: 'var(--org-brand-primary)' }}
              >
                + Create Data Group
              </button>
            )}
          </div>

          <form onSubmit={(e) => void handleSearchSubmit(e)} className="shrink-0 space-y-2">
            <label className="block text-xs font-semibold uppercase tracking-wide text-slate-600">
              Search All Data Groups by Name, Firm, Maker, or Included Item (Min {MIN_CHARS} Chars)
            </label>
            <div className="flex flex-wrap items-center gap-2">
              <input
                type="text"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder="e.g., Standard, Commercial Paper, Euroclear, Apex, Global_Issuer..."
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

          {hasSearched && (
            <div className="mt-4 max-h-[calc(100vh-19rem)] min-h-0 flex-1 overflow-auto rounded-lg border border-slate-200">
              {results.length === 0 ? (
                <div className="px-4 py-6 text-center text-xs text-slate-500">
                  No matching Data Groups found for &ldquo;{query.trim()}&rdquo;.
                </div>
              ) : (
                <table className="min-w-full divide-y divide-slate-200 text-left text-xs">
                  <thead className="sticky top-0 z-10 bg-slate-50 text-slate-600 shadow-[0_1px_0_0_rgb(226,232,240)]">
                    <tr>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">
                        Data Group Name
                      </th>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">Scope</th>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">Contents</th>
                      <th className="whitespace-nowrap px-3 py-2.5 font-semibold">
                        Version &amp; Status
                      </th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100 bg-white">
                    {results.map((g) => {
                      const isSelected = panelMode === 'detail' && selectedGroup?.id === g.id;
                      return (
                        <tr
                          key={g.id}
                          aria-selected={isSelected}
                          onClick={() => handleRowClick(g)}
                          className={`cursor-pointer transition ${
                            isSelected ? 'bg-indigo-50/80' : 'hover:bg-slate-50'
                          }`}
                        >
                          <td className="whitespace-nowrap px-3 py-2.5 font-semibold text-slate-900">
                            {g.name}
                          </td>
                          <td className="whitespace-nowrap px-3 py-2.5 text-slate-700">
                            <div className="flex flex-col gap-0.5">
                              <span>{formatScopeLabel(g.isReusable, g.targetFirmId, firmNamesById)}</span>
                              <span className="text-[10px] font-semibold uppercase tracking-wide text-indigo-700">
                                {getScopeMeta(g.dataScope).shortLabel}
                                {g.scopeLocked ? ' · Locked' : ''}
                              </span>
                            </div>
                          </td>
                          <td className="whitespace-nowrap px-3 py-2.5 text-slate-700">
                            {formatEntitySummary(g.items)}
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

        {/* VERTICAL SPLITTER HANDLE */}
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
                  : 'border-slate-300 bg-white text-slate-400 group-hover:border-indigo-400 group-hover:text-indigo-600'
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
              className="flex flex-1 items-center gap-2 overflow-hidden py-1 text-left lg:flex-col lg:py-2"
            >
              {hasUnsavedChanges && (
                <span
                  className="h-2.5 w-2.5 shrink-0 rounded-full bg-amber-400 ring-2 ring-amber-100"
                  title="Unsaved changes"
                />
              )}
              <span className="truncate text-xs font-semibold text-slate-700 lg:max-h-56 lg:[writing-mode:vertical-rl]">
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

        {/* RIGHT PANE: Expanded Selected / Create Data Group Details (4 Independent Tabs) */}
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
            {/* Pinned Header + 4 Independent Tabs */}
            <div className="shrink-0 space-y-2.5 border-b border-slate-200 px-4 py-3">
              <div className="flex flex-wrap items-center justify-between gap-2.5">
                <div className="flex min-w-0 flex-1 flex-wrap items-center gap-2">
                  <h3 className="truncate text-sm font-semibold text-slate-900">
                    {displayedConfig.name.trim() ||
                      (panelMode === 'create' ? 'New Data Group' : selectedGroup?.name)}
                  </h3>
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

                <div className="flex shrink-0 items-center gap-1.5">
                  <button
                    type="button"
                    onClick={() => setIsDetailCollapsed(true)}
                    aria-expanded={true}
                    aria-label="Collapse Data Group details panel"
                    data-testid="collapse-data-group-detail-btn"
                    className="inline-flex items-center gap-1 rounded-lg border border-slate-200 bg-slate-50 px-2.5 py-1 text-xs font-semibold text-slate-700 transition hover:bg-slate-100"
                  >
                    <span>Collapse</span>
                    <span aria-hidden="true">&raquo;</span>
                  </button>
                  <button
                    type="button"
                    onClick={handleRequestClosePanel}
                    aria-label="Close Data Group details panel"
                    data-testid="close-data-group-detail-btn"
                    className="inline-flex h-7 w-7 items-center justify-center rounded-lg border border-slate-200 bg-white text-sm font-semibold text-slate-500 transition hover:border-rose-200 hover:bg-rose-50 hover:text-rose-700"
                  >
                    &times;
                  </button>
                </div>
              </div>

              {/* 4 Independent Top-Level Tabs: Overview | Products | Agencies | Dealers */}
              <div
                role="tablist"
                aria-label="Data Group sections"
                className="flex flex-wrap gap-2"
              >
                <button
                  type="button"
                  role="tab"
                  id="tab-dg-overview"
                  data-testid="dg-tab-overview"
                  aria-selected={activeDetailTab === 'overview'}
                  aria-controls="panel-dg-overview"
                  onClick={() => setActiveDetailTab('overview')}
                  className={`inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 text-xs font-semibold transition ${
                    activeDetailTab === 'overview'
                      ? 'bg-slate-900 text-white'
                      : 'bg-slate-100 text-slate-700 hover:bg-slate-200'
                  }`}
                >
                  <span>Overview</span>
                  {Boolean(activeVersionMetaDiffs?.name || activeVersionMetaDiffs?.scope) && (
                    <span className="rounded-full bg-amber-100 px-1.5 py-0.5 text-[10px] font-bold text-amber-800">
                      diff
                    </span>
                  )}
                  {isOverviewDirty && (
                    <span
                      className="h-2 w-2 rounded-full bg-amber-400"
                      title="Unsaved changes in Overview"
                    />
                  )}
                </button>

                {visibleEntityMetas.map((meta) => {
                  const isActive = activeDetailTab === meta.staticDataType;
                  const count = displayedConfig.itemsByType[meta.staticDataType].length;
                  const isDirty = dirtyEntityTypes[meta.staticDataType];
                  const hasDiff = entityDiffByType[meta.staticDataType];
                  return (
                    <button
                      key={meta.staticDataType}
                      type="button"
                      role="tab"
                      id={`tab-entity-${meta.staticDataType}`}
                      data-testid={`dg-tab-${meta.staticDataType}`}
                      aria-selected={isActive}
                      aria-controls={`panel-entity-${meta.staticDataType}`}
                      onClick={() => setActiveDetailTab(meta.staticDataType)}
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
                        {count}
                      </span>
                      {hasDiff && (
                        <span className="rounded-full bg-amber-100 px-1.5 py-0.5 text-[10px] font-bold text-amber-800">
                          diff
                        </span>
                      )}
                      {isDirty && (
                        <span
                          className="h-2 w-2 rounded-full bg-amber-400"
                          title={`Unsaved changes in ${meta.tabLabel}`}
                        />
                      )}
                    </button>
                  );
                })}
              </div>
            </div>

            {/* Scrollable Active Tab Body */}
            <div className="min-h-0 flex-1 overflow-y-auto p-5">
              {activeDetailTab === 'overview' && (
                <DataGroupOverviewTab
                  panelMode={panelMode === 'create' ? 'create' : 'detail'}
                  selectedGroup={selectedGroup}
                  name={displayedConfig.name}
                  dataScope={displayedConfig.dataScope}
                  scopeLocked={isCurrentScopeLocked}
                  scopeToggleEnabled={visibilityPolicy?.scopeToggleEnabled ?? true}
                  allowedCreationScopes={
                    visibilityPolicy?.allowedCreationScopes ?? [
                      'PRODUCT_ONLY',
                      'AGENCY_DEALER_ONLY',
                      'ALL',
                    ]
                  }
                  isReusable={displayedConfig.isReusable}
                  targetFirmId={displayedConfig.targetFirmId}
                  clientFirms={clientFirms}
                  readOnly={isReadOnly}
                  submitting={submitting}
                  activeNameDiff={activeVersionMetaDiffs?.name}
                  activeScopeDiff={activeVersionMetaDiffs?.scope}
                  onNameChange={(nextName) =>
                    draftForm && setDraftForm({ ...draftForm, name: nextName })
                  }
                  onDataScopeChange={handleDataScopeChange}
                  onScopeChange={handleAssignmentScopeChange}
                  onDeleteDraft={(id, label, closes) =>
                    void handleDeleteDraft(id, label, closes)
                  }
                  onDeactivate={(group) => void handleDeactivate(group)}
                />
              )}

              {activeDetailTab !== 'overview' && (() => {
                const entityType = activeDetailTab;
                const tabProps = buildEntityTabProps(entityType);
                const helperText =
                  !isReadOnly && panelMode === 'detail' && selectedGroup?.status === 'ACTIVE' ? (
                    selectedGroup.hasPendingEdit && selectedGroup.pendingDraft ? (
                      <>
                        Editing Pending Draft <strong>v{selectedGroup.pendingDraft.version}</strong>.
                        Inline <code>+ ADDED</code> and <code>- REMOVED</code> badges compare
                        against <strong>Active v{selectedGroup.version}</strong>.
                      </>
                    ) : (
                      <>
                        Saving changes creates Pending Draft{' '}
                        <strong>v{selectedGroup.version + 1}</strong> while{' '}
                        <strong>Active v{selectedGroup.version}</strong> remains uninterrupted.
                      </>
                    )
                  ) : undefined;

                return (
                  <DataGroupEntityTab
                    key={entityType}
                    entityType={entityType}
                    options={tabProps.options}
                    selectedIds={tabProps.selectedIds}
                    baselineIds={tabProps.baselineIds}
                    readOnly={isReadOnly}
                    availableLabel={tabProps.availableLabel}
                    assignedLabel={tabProps.assignedLabel}
                    emptyAvailableText={tabProps.emptyAvailableText}
                    helperText={helperText}
                    onChange={(nextIds) => handleEntitySelectionChange(entityType, nextIds)}
                  />
                );
              })()}
            </div>

            {/* Pinned Footer Actions (Edit Mode Only) */}
            {!isReadOnly && (
              <div
                className="flex shrink-0 flex-wrap items-center justify-between gap-3 border-t px-4 py-3"
                style={{
                  backgroundColor: 'var(--org-surface-subtle)',
                  borderColor: 'var(--org-border-color)',
                }}
              >
                <span className="text-xs text-slate-600">
                  Total selected: <strong>{totalSelectedItems}</strong> item
                  {totalSelectedItems === 1 ? '' : 's'} (
                  {visibleEntityMetas
                    .map(
                      (m) =>
                        `${displayedConfig.itemsByType[m.staticDataType].length} ${m.tabLabel}`
                    )
                    .join(' · ')}
                  )
                </span>

                <div className="flex items-center gap-2">
                  {hasUnsavedChanges && (
                    <button
                      type="button"
                      disabled={submitting}
                      onClick={handleResetChanges}
                      className="rounded-lg border border-slate-300 bg-white px-3.5 py-1.5 text-xs font-semibold text-slate-700 hover:bg-slate-50 disabled:opacity-50"
                    >
                      Reset
                    </button>
                  )}
                  <button
                    type="submit"
                    disabled={submitting || (panelMode === 'detail' && !hasUnsavedChanges)}
                    data-testid="save-data-group-btn"
                    className="rounded-lg px-4 py-1.5 text-xs font-semibold text-white shadow-xs transition disabled:opacity-50"
                    style={{ backgroundColor: 'var(--org-brand-primary)' }}
                  >
                    {submitting
                      ? 'Submitting...'
                      : panelMode === 'create'
                        ? 'Create Data Group (Submit for Approval)'
                        : selectedGroup?.status === 'ACTIVE'
                          ? 'Save Draft for 4-Eyes Approval'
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
