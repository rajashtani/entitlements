import React, { useMemo } from 'react';
import type { DataGroup, DataGroupScope, FirmSummary } from '../types/admin';
import { DATA_GROUP_SCOPE_OPTIONS, getScopeMeta } from '../utils/dataGroupPolicy';
import { SearchableSelect, type SearchableSelectOption } from './SearchableSelect';
import { StatusBadge } from './StatusBadge';

export interface DataGroupOverviewTabProps {
  panelMode: 'detail' | 'create';
  selectedGroup: DataGroup | null;
  name: string;
  dataScope: DataGroupScope;
  scopeLocked: boolean;
  scopeToggleEnabled: boolean;
  allowedCreationScopes: DataGroupScope[];
  isReusable: boolean;
  targetFirmId: string;
  clientFirms: FirmSummary[];
  readOnly: boolean;
  submitting: boolean;
  activeNameDiff?: string | null;
  activeScopeDiff?: string | null;
  onNameChange: (nextName: string) => void;
  onDataScopeChange: (nextDataScope: DataGroupScope) => void;
  onScopeChange: (nextIsReusable: boolean, nextTargetFirmId: string) => void;
  onDeleteDraft?: (draftId: string, label: string, closesPanel: boolean) => void;
  onDeactivate?: (group: DataGroup) => void;
}

/**
 * Overview tab for Data Group Name, Assignment Scope (Generic Template vs. Specific Client Firm),
 * metadata summary, and lifecycle actions (Delete Draft / Deactivate).
 */
export const DataGroupOverviewTab: React.FC<DataGroupOverviewTabProps> = ({
  panelMode,
  selectedGroup,
  name,
  dataScope,
  scopeLocked,
  scopeToggleEnabled,
  allowedCreationScopes,
  isReusable,
  targetFirmId,
  clientFirms,
  readOnly,
  submitting,
  activeNameDiff,
  activeScopeDiff,
  onNameChange,
  onDataScopeChange,
  onScopeChange,
  onDeleteDraft,
  onDeactivate,
}) => {
  const isDataScopeDisabled = readOnly || scopeLocked || !scopeToggleEnabled;
  const visibleScopeOptions = DATA_GROUP_SCOPE_OPTIONS.filter(
    (opt) => allowedCreationScopes.includes(opt.value) || opt.value === dataScope
  );
  const firmOptions = useMemo<SearchableSelectOption[]>(
    () =>
      clientFirms.map((f) => {
        const displayName = f.firmName || f.name;
        const sublabelParts = [f.firmId, f.legalEntityCode].filter(Boolean);
        return {
          value: f.firmId,
          label: displayName,
          badge: f.region,
          sublabel: sublabelParts.join(' · '),
          searchText: [displayName, f.firmId, f.region, f.legalEntityCode ?? ''].join(' '),
        };
      }),
    [clientFirms]
  );

  return (
    <div
      role="tabpanel"
      id="panel-dg-overview"
      aria-labelledby="tab-dg-overview"
      data-testid="data-group-overview-tab"
      className="space-y-4"
    >
      {/* Data Group Name */}
      <div>
        <div className="mb-1 flex flex-wrap items-center justify-between gap-1">
          <label htmlFor="dg-name-input" className="text-xs font-semibold text-slate-700">
            Data Group Name {!readOnly && '*'}
          </label>
          {activeNameDiff && selectedGroup && (
            <span className="rounded border border-amber-200 bg-amber-50 px-1.5 py-0.5 text-[10px] font-semibold text-amber-900">
              Active v{selectedGroup.version}: {activeNameDiff}
            </span>
          )}
        </div>
        <input
          id="dg-name-input"
          type="text"
          disabled={readOnly}
          value={name}
          onChange={(e) => onNameChange(e.target.value)}
          placeholder="e.g., Standard Commercial Paper & Agencies, US CP & MTN Bundle..."
          className="w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-xs text-slate-900 disabled:bg-slate-100 disabled:text-slate-700"
        />
      </div>

      {/* Assignment Scope: Generic Template vs Specific Client Firm */}
      <div className="space-y-2.5 rounded-lg border border-slate-200 bg-slate-50/70 p-3.5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <span className="text-xs font-semibold text-slate-800">Assignment Scope</span>
          {activeScopeDiff && selectedGroup && (
            <span className="rounded border border-amber-200 bg-amber-50 px-1.5 py-0.5 text-[10px] font-semibold text-amber-900">
              Active v{selectedGroup.version}: {activeScopeDiff}
            </span>
          )}
        </div>

        <div className="grid grid-cols-1 gap-2 @sm:grid-cols-2">
          <label
            className={`flex items-center gap-2 rounded-lg border px-3 py-2 text-xs font-semibold transition ${
              isReusable
                ? 'border-indigo-300 bg-indigo-50/70 text-slate-900'
                : 'border-slate-200 bg-white text-slate-700'
            } ${readOnly ? 'cursor-default opacity-80' : 'cursor-pointer hover:border-indigo-200'}`}
          >
            <input
              type="radio"
              name="dg-assignment-scope"
              disabled={readOnly}
              checked={isReusable}
              onChange={() => onScopeChange(true, '')}
            />
            <span>Generic Template</span>
          </label>

          <label
            className={`flex items-center gap-2 rounded-lg border px-3 py-2 text-xs font-semibold transition ${
              !isReusable
                ? 'border-indigo-300 bg-indigo-50/70 text-slate-900'
                : 'border-slate-200 bg-white text-slate-700'
            } ${readOnly ? 'cursor-default opacity-80' : 'cursor-pointer hover:border-indigo-200'}`}
          >
            <input
              type="radio"
              name="dg-assignment-scope"
              disabled={readOnly}
              checked={!isReusable}
              onChange={() => onScopeChange(false, targetFirmId)}
            />
            <span>Specific Client Firm</span>
          </label>
        </div>

        {!isReusable && (
          <div className="pt-0.5">
            <label
              htmlFor="dg-target-firm-select"
              className="mb-1 block text-xs font-semibold text-slate-700"
            >
              Target Client Firm {!readOnly && '*'}
            </label>
            <SearchableSelect
              id="dg-target-firm-select"
              testId="dg-target-firm-select"
              options={firmOptions}
              value={targetFirmId}
              disabled={readOnly}
              onChange={(nextFirmId) => onScopeChange(false, nextFirmId)}
              placeholder="Select a Client Firm..."
              searchPlaceholder="Search by firm name, ID, region, or legal entity..."
              emptyText="No matching Client Firms found"
              ariaLabel="Target Client Firm"
            />
          </div>
        )}
      </div>

      {/* Data Group Entity Scope (Flag-Driven, Locked after Checker Confirmation) */}
      <div
        className="space-y-2.5 rounded-lg border border-slate-200 bg-slate-50/70 p-3.5"
        data-testid="data-group-scope-section"
      >
        <div className="flex flex-wrap items-center justify-between gap-2">
          <span className="text-xs font-semibold text-slate-800">
            Data Group Entity Scope {!isDataScopeDisabled && '*'}
          </span>
          {scopeLocked ? (
            <span
              data-testid="scope-locked-badge"
              className="rounded-full border border-slate-300 bg-slate-200/80 px-2.5 py-0.5 text-[10px] font-bold uppercase tracking-wide text-slate-700"
            >
              Locked · {getScopeMeta(dataScope).shortLabel}
            </span>
          ) : (
            <span className="rounded-full border border-indigo-200 bg-indigo-50 px-2.5 py-0.5 text-[10px] font-semibold text-indigo-700">
              Editable (In Progress)
            </span>
          )}
        </div>

        <div className="grid grid-cols-1 gap-2 @md:grid-cols-3">
          {visibleScopeOptions.map((opt) => {
            const checked = dataScope === opt.value;
            return (
              <label
                key={opt.value}
                data-testid={`data-scope-option-${opt.value}`}
                className={`flex items-center gap-2 rounded-lg border px-3 py-2 text-xs font-semibold transition ${
                  checked
                    ? 'border-indigo-300 bg-indigo-50/70 text-slate-900'
                    : 'border-slate-200 bg-white text-slate-700'
                } ${isDataScopeDisabled ? 'cursor-not-allowed opacity-75' : 'cursor-pointer hover:border-indigo-200'}`}
              >
                <input
                  type="radio"
                  name="dg-entity-scope"
                  value={opt.value}
                  disabled={isDataScopeDisabled}
                  checked={checked}
                  onChange={() => onDataScopeChange(opt.value)}
                />
                <span>{opt.label}</span>
              </label>
            );
          })}
        </div>
      </div>

      {/* Metadata & Lifecycle Actions (Existing Group Only) */}
      {panelMode === 'detail' && selectedGroup && (
        <div className="space-y-3 rounded-lg border border-slate-200 bg-white p-4">
          <h4 className="text-xs font-semibold uppercase tracking-wide text-slate-500">
            Version &amp; Governance Details
          </h4>

          <div className="grid grid-cols-1 gap-2.5 text-xs text-slate-700 @sm:grid-cols-2">
            <div>
              <span className="text-slate-500">Group Code:</span>{' '}
              <code className="font-mono font-semibold text-slate-900">
                {selectedGroup.groupCode}
              </code>
            </div>
            <div className="flex items-center gap-1.5">
              <span className="text-slate-500">Status:</span>
              <span className="rounded bg-slate-100 px-1.5 py-0.5 font-mono font-semibold text-slate-700">
                v{selectedGroup.version}
              </span>
              <StatusBadge status={selectedGroup.status} />
            </div>
            <div>
              <span className="text-slate-500">Maker:</span>{' '}
              <code className="font-mono">{selectedGroup.makerId}</code>
            </div>
            <div>
              <span className="text-slate-500">Checker:</span>{' '}
              <code className="font-mono">{selectedGroup.checkerId ?? 'Pending'}</code>
            </div>
          </div>

          {!readOnly && (
            <div className="flex flex-wrap items-center gap-2 border-t border-slate-100 pt-3">
              {selectedGroup.status === 'PENDING_APPROVAL' && onDeleteDraft && (
                <button
                  type="button"
                  disabled={submitting}
                  onClick={() => onDeleteDraft(selectedGroup.id, selectedGroup.name, true)}
                  className="rounded-lg border border-rose-300 bg-rose-50 px-3 py-1.5 text-xs font-semibold text-rose-800 hover:bg-rose-100 disabled:opacity-50"
                >
                  Delete Pending Data Group
                </button>
              )}

              {selectedGroup.status === 'ACTIVE' &&
                selectedGroup.hasPendingEdit &&
                selectedGroup.pendingDraft &&
                onDeleteDraft && (
                  <button
                    type="button"
                    disabled={submitting}
                    onClick={() =>
                      onDeleteDraft(
                        selectedGroup.pendingDraft!.draftId,
                        `${selectedGroup.name} (v${selectedGroup.pendingDraft!.version} Draft)`,
                        false
                      )
                    }
                    className="rounded-lg border border-amber-300 bg-amber-50 px-3 py-1.5 text-xs font-semibold text-amber-900 hover:bg-amber-100 disabled:opacity-50"
                  >
                    Discard Pending Draft v{selectedGroup.pendingDraft.version}
                  </button>
                )}

              {selectedGroup.status === 'ACTIVE' && onDeactivate && (
                <button
                  type="button"
                  disabled={submitting}
                  onClick={() => onDeactivate(selectedGroup)}
                  className="rounded-lg border border-rose-300 bg-white px-3 py-1.5 text-xs font-semibold text-rose-700 hover:bg-rose-50 disabled:opacity-50"
                >
                  Deactivate Data Group
                </button>
              )}
            </div>
          )}
        </div>
      )}
    </div>
  );
};
