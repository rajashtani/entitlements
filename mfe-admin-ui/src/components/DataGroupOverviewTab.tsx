import React from 'react';
import type { DataGroup, DataGroupScope, FirmSummary } from '../types/admin';
import { DATA_GROUP_SCOPE_OPTIONS, getScopeMeta } from '../utils/dataGroupPolicy';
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
  return (
    <div
      role="tabpanel"
      id="panel-dg-overview"
      aria-labelledby="tab-dg-overview"
      data-testid="data-group-overview-tab"
      className="space-y-5"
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

      {/* Data Group Entity Scope (Flag-Driven, Locked after Checker Confirmation) */}
      <div
        className="space-y-3 rounded-lg border border-slate-200 bg-slate-50/70 p-4"
        data-testid="data-group-scope-section"
      >
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <span className="text-xs font-semibold text-slate-800">
              Data Group Entity Scope {!isDataScopeDisabled && '*'}
            </span>
            <p className="mt-0.5 text-[11px] text-slate-500">
              {scopeLocked
                ? 'Locked after Checker confirmation. Entity scope cannot be changed on approved Data Groups.'
                : 'Flag-driven scope selector. Editable while In Progress (Pending Approval); becomes immutable once Confirmed by Checker.'}
            </p>
          </div>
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

        <div className="grid grid-cols-1 gap-2.5 @md:grid-cols-3">
          {visibleScopeOptions.map((opt) => {
            const checked = dataScope === opt.value;
            return (
              <label
                key={opt.value}
                data-testid={`data-scope-option-${opt.value}`}
                className={`flex items-start gap-2 rounded-lg border p-2.5 text-xs transition ${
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
                  className="mt-0.5"
                />
                <span>
                  <strong className="block font-semibold">{opt.label}</strong>
                  <span className="mt-0.5 block text-[11px] text-slate-500">
                    {opt.description}
                  </span>
                </span>
              </label>
            );
          })}
        </div>
      </div>

      {/* Scope: Generic Template vs Specific Client Firm */}
      <div className="space-y-3 rounded-lg border border-slate-200 bg-slate-50/70 p-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <span className="text-xs font-semibold text-slate-800">Assignment Scope</span>
          {activeScopeDiff && selectedGroup && (
            <span className="rounded border border-amber-200 bg-amber-50 px-1.5 py-0.5 text-[10px] font-semibold text-amber-900">
              Active v{selectedGroup.version}: {activeScopeDiff}
            </span>
          )}
        </div>

        <div className="grid grid-cols-1 gap-3 @md:grid-cols-2">
          <label
            className={`flex cursor-pointer items-start gap-2.5 rounded-lg border p-3 text-xs transition ${
              isReusable
                ? 'border-indigo-300 bg-indigo-50/70 text-slate-900'
                : 'border-slate-200 bg-white text-slate-700'
            } ${readOnly ? 'cursor-default opacity-80' : ''}`}
          >
            <input
              type="radio"
              name="dg-assignment-scope"
              disabled={readOnly}
              checked={isReusable}
              onChange={() => onScopeChange(true, '')}
              className="mt-0.5"
            />
            <span>
              <strong className="block font-semibold">Generic Template</strong>
              <span className="mt-0.5 block text-[11px] text-slate-500">
                Reusable Data Group that GIDA can assign to any Client firm.
              </span>
            </span>
          </label>

          <label
            className={`flex cursor-pointer items-start gap-2.5 rounded-lg border p-3 text-xs transition ${
              !isReusable
                ? 'border-indigo-300 bg-indigo-50/70 text-slate-900'
                : 'border-slate-200 bg-white text-slate-700'
            } ${readOnly ? 'cursor-default opacity-80' : ''}`}
          >
            <input
              type="radio"
              name="dg-assignment-scope"
              disabled={readOnly}
              checked={!isReusable}
              onChange={() => onScopeChange(false, targetFirmId)}
              className="mt-0.5"
            />
            <span>
              <strong className="block font-semibold">Specific Client Firm</strong>
              <span className="mt-0.5 block text-[11px] text-slate-500">
                Dedicated Data Group that GIDA can assign only to the selected Client firm.
              </span>
            </span>
          </label>
        </div>

        {!isReusable && (
          <div className="pt-1">
            <label
              htmlFor="dg-target-firm-select"
              className="mb-1 block text-xs font-semibold text-slate-700"
            >
              Target Client Firm {!readOnly && '*'}
            </label>
            <select
              id="dg-target-firm-select"
              disabled={readOnly}
              value={targetFirmId}
              onChange={(e) => onScopeChange(false, e.target.value)}
              className="w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-xs text-slate-900 disabled:bg-slate-100 disabled:text-slate-700"
            >
              <option value="">-- Select a Client Firm --</option>
              {clientFirms.map((f) => (
                <option key={f.firmId} value={f.firmId}>
                  {f.firmName || f.name} ({f.firmId} · {f.region}
                  {f.legalEntityCode ? ` · ${f.legalEntityCode}` : ''})
                </option>
              ))}
            </select>
          </div>
        )}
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
