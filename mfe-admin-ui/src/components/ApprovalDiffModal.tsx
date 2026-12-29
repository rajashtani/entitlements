import React from 'react';
import type { PendingApprovalItem } from '../types/admin';
import { StatusBadge } from './StatusBadge';

export interface ApprovalDiffModalProps {
  item: PendingApprovalItem | null;
  currentLoginId: string;
  readOnly?: boolean;
  submitting?: boolean;
  onApprove: (recordId: string) => void;
  onReject: (recordId: string) => void;
  onClose: () => void;
}

const SOD_TOOLTIP = 'SOD-02: You cannot approve your own change.';

/**
 * Side-by-side Maker/Checker diff modal (Active vN vs. Proposed vN+1, Entitlement diffs, Assignments)
 * with strict SOD-02 self-approval blocking.
 */
export const ApprovalDiffModal: React.FC<ApprovalDiffModalProps> = ({
  item,
  currentLoginId,
  readOnly = false,
  submitting = false,
  onApprove,
  onReject,
  onClose,
}) => {
  if (!item) return null;

  const isSelfMaker =
    item.selfApprovalBlocked ||
    item.makerId.trim().toLowerCase() === currentLoginId.trim().toLowerCase();

  const dgDiff = item.dataGroupDiff;
  const entDiff = item.entitlementDiff;
  const asn = item.assignmentDetail;
  const dgStaticDataType =
    dgDiff?.proposedVersion.staticDataType ??
    dgDiff?.proposedVersion.items[0]?.staticDataType ??
    dgDiff?.activeVersion?.staticDataType ??
    dgDiff?.activeVersion?.items[0]?.staticDataType ??
    null;

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/50 p-4"
      role="dialog"
      aria-modal="true"
      data-testid="approval-diff-modal"
    >
      <div
        className="flex max-h-[90vh] w-full max-w-4xl flex-col overflow-hidden rounded-xl border shadow-xl"
        style={{
          backgroundColor: 'var(--org-surface-card)',
          borderColor: 'var(--org-border-color)',
        }}
      >
        {/* Header */}
        <div
          className="flex items-start justify-between border-b px-6 py-4"
          style={{ borderColor: 'var(--org-border-color)' }}
        >
          <div>
            <div className="flex flex-wrap items-center gap-2">
              <StatusBadge status="PENDING_APPROVAL" />
              <span className="rounded bg-slate-100 px-2 py-0.5 text-xs font-medium text-slate-700">
                {item.entityType}
              </span>
              {item.region && (
                <span className="rounded bg-indigo-50 px-2 py-0.5 text-xs font-semibold text-indigo-700">
                  {item.region}
                </span>
              )}
              {dgStaticDataType && (
                <span
                  data-testid="diff-modal-static-type-badge"
                  className="rounded border border-slate-200 bg-slate-100 px-2 py-0.5 font-mono text-xs font-semibold text-slate-700"
                >
                  {dgStaticDataType}
                </span>
              )}
            </div>
            <h3 className="mt-2 text-lg font-semibold text-slate-900">{item.title}</h3>
            <p className="mt-0.5 text-xs text-slate-500">
              Record ID: <code className="font-mono">{item.recordId}</code> &middot; Maker:{' '}
              <strong className="text-slate-700">{item.makerId}</strong>
              {item.targetFirm && (
                <>
                  {' '}
                  &middot; Firm: <strong className="text-slate-700">{item.targetFirm}</strong>
                </>
              )}
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="rounded-lg px-2.5 py-1 text-sm font-medium text-slate-500 hover:bg-slate-100 hover:text-slate-800"
          >
            Close
          </button>
        </div>

        {/* Body */}
        <div className="flex-1 space-y-5 overflow-y-auto p-6">
          {isSelfMaker && !readOnly && (
            <div className="rounded-lg border border-amber-300 bg-amber-50 px-4 py-3 text-xs font-medium text-amber-900">
              <strong>4-Eyes Guard ({SOD_TOOLTIP})</strong> You initiated this request as{' '}
              <code>{item.makerId}</code>. A different authorized checker must approve it.
            </div>
          )}

          {/* 1. DATA GROUP SIDE-BY-SIDE DIFF (Active vN vs Proposed vN+1) */}
          {dgDiff && (
            <div className="space-y-4">
              <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
                {/* Active vN */}
                <div className="rounded-lg border border-slate-200 bg-slate-50/70 p-4">
                  <div className="flex items-center justify-between">
                    <h4 className="text-xs font-semibold uppercase tracking-wide text-slate-600">
                      Current Active Version{' '}
                      {dgDiff.activeVersion ? `(v${dgDiff.activeVersion.version})` : '(None)'}
                    </h4>
                    {dgDiff.activeVersion && <StatusBadge status="ACTIVE" />}
                  </div>

                  {dgDiff.activeVersion ? (
                    <div className="mt-3 space-y-2 text-xs text-slate-700">
                      <div>
                        <strong>Name:</strong> {dgDiff.activeVersion.name}
                      </div>
                      <div className="flex flex-wrap items-center gap-1.5">
                        <strong>Type:</strong> {dgDiff.activeVersion.groupType}
                        {(dgDiff.activeVersion.staticDataType ??
                          dgDiff.activeVersion.items[0]?.staticDataType) && (
                          <span className="rounded border border-slate-200 bg-white px-1.5 py-0.5 font-mono text-[10px] font-semibold text-slate-700">
                            {dgDiff.activeVersion.staticDataType ??
                              dgDiff.activeVersion.items[0]?.staticDataType}
                          </span>
                        )}
                        <span>
                          &middot;{' '}
                          {dgDiff.activeVersion.isReusable
                            ? 'Reusable Template'
                            : `Firm: ${dgDiff.activeVersion.targetFirmId ?? 'N/A'}`}
                        </span>
                      </div>
                      <div>
                        <strong>Direct Issuance:</strong>{' '}
                        {dgDiff.activeVersion.allowsDirectIssuance ? 'Yes' : 'No'} &middot;{' '}
                        <strong>Placing Dealer Restricted:</strong>{' '}
                        {dgDiff.activeVersion.placingDealerRestricted ? 'Yes' : 'No'}
                      </div>
                      <div className="pt-2">
                        <div className="mb-1 font-semibold text-slate-600">
                          Active Items ({dgDiff.activeVersion.items.length}):
                        </div>
                        <ul className="max-h-48 space-y-1 overflow-y-auto">
                          {dgDiff.activeVersion.items.map((it) => {
                            const isRemoved = dgDiff.removedItems.some(
                              (r) =>
                                r.staticDataType === it.staticDataType &&
                                r.staticDataId === it.staticDataId
                            );
                            return (
                              <li
                                key={`${it.staticDataType}:${it.staticDataId}`}
                                className={`flex items-center justify-between rounded border px-2 py-1 ${
                                  isRemoved
                                    ? 'border-rose-200 bg-rose-50 text-rose-900 line-through'
                                    : 'border-slate-200 bg-white'
                                }`}
                              >
                                <span className="truncate">
                                  [{it.staticDataType}] {it.name}
                                </span>
                                {isRemoved && (
                                  <span className="ml-2 shrink-0 rounded bg-rose-100 px-1.5 py-0.5 text-[10px] font-bold text-rose-800">
                                    - REMOVED
                                  </span>
                                )}
                              </li>
                            );
                          })}
                        </ul>
                      </div>
                    </div>
                  ) : (
                    <p className="mt-4 text-xs text-slate-500">
                      Brand-new Data Group (v1). No prior active version exists.
                    </p>
                  )}
                </div>

                {/* Proposed vN+1 */}
                <div className="rounded-lg border border-indigo-200 bg-indigo-50/30 p-4">
                  <div className="flex items-center justify-between">
                    <h4 className="text-xs font-semibold uppercase tracking-wide text-indigo-900">
                      Proposed Version (v{dgDiff.proposedVersion.version})
                    </h4>
                    <StatusBadge status="PENDING_APPROVAL" />
                  </div>

                  <div className="mt-3 space-y-2 text-xs text-slate-800">
                    <div>
                      <strong>Name:</strong> {dgDiff.proposedVersion.name}
                    </div>
                    <div className="flex flex-wrap items-center gap-1.5">
                      <strong>Type:</strong> {dgDiff.proposedVersion.groupType}
                      {(dgDiff.proposedVersion.staticDataType ??
                        dgDiff.proposedVersion.items[0]?.staticDataType) && (
                        <span className="rounded border border-indigo-200 bg-white px-1.5 py-0.5 font-mono text-[10px] font-semibold text-indigo-800">
                          {dgDiff.proposedVersion.staticDataType ??
                            dgDiff.proposedVersion.items[0]?.staticDataType}
                        </span>
                      )}
                      <span>
                        &middot;{' '}
                        {dgDiff.proposedVersion.isReusable
                          ? 'Reusable Template'
                          : `Firm: ${dgDiff.proposedVersion.targetFirmId ?? 'N/A'}`}
                      </span>
                    </div>
                    <div>
                      <strong>Direct Issuance:</strong>{' '}
                      {dgDiff.proposedVersion.allowsDirectIssuance ? 'Yes' : 'No'} &middot;{' '}
                      <strong>Placing Dealer Restricted:</strong>{' '}
                      {dgDiff.proposedVersion.placingDealerRestricted ? 'Yes' : 'No'}
                    </div>
                    <div className="pt-2">
                      <div className="mb-1 font-semibold text-slate-700">
                        Proposed Items ({dgDiff.proposedVersion.items.length}):
                      </div>
                      <ul className="max-h-48 space-y-1 overflow-y-auto">
                        {dgDiff.proposedVersion.items.map((it) => {
                          const isAdded = dgDiff.addedItems.some(
                            (a) =>
                              a.staticDataType === it.staticDataType &&
                              a.staticDataId === it.staticDataId
                          );
                          return (
                            <li
                              key={`${it.staticDataType}:${it.staticDataId}`}
                              className={`flex items-center justify-between rounded border px-2 py-1 ${
                                isAdded
                                  ? 'border-emerald-300 bg-emerald-50 text-emerald-950'
                                  : 'border-slate-200 bg-white'
                              }`}
                            >
                              <span className="truncate">
                                [{it.staticDataType}] {it.name}
                              </span>
                              {isAdded && (
                                <span className="ml-2 shrink-0 rounded bg-emerald-100 px-1.5 py-0.5 text-[10px] font-bold text-emerald-800">
                                  + ADDED
                                </span>
                              )}
                            </li>
                          );
                        })}
                      </ul>
                    </div>
                  </div>
                </div>
              </div>
            </div>
          )}

          {/* 2. ENTITLEMENT SET DIFF (Firm Ceiling or User Entitlements) */}
          {entDiff && (
            <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
              <div className="rounded-lg border border-slate-200 bg-slate-50/70 p-4">
                <h4 className="text-xs font-semibold uppercase tracking-wide text-slate-600">
                  Current Active Entitlements ({entDiff.currentActiveCodes.length})
                </h4>
                <ul className="mt-3 max-h-56 space-y-1.5 overflow-y-auto text-xs">
                  {entDiff.currentActiveCodes.length === 0 ? (
                    <li className="text-slate-400">None currently active</li>
                  ) : (
                    entDiff.currentActiveCodes.map((code) => (
                      <li
                        key={code}
                        className="rounded border border-slate-200 bg-white px-2.5 py-1.5 font-mono text-slate-800"
                      >
                        {code}
                      </li>
                    ))
                  )}
                </ul>
              </div>

              <div className="rounded-lg border border-indigo-200 bg-indigo-50/30 p-4">
                <h4 className="text-xs font-semibold uppercase tracking-wide text-indigo-900">
                  Proposed Delta
                </h4>
                <div className="mt-3 space-y-3 text-xs">
                  <div>
                    <div className="mb-1 font-semibold text-emerald-800">
                      + Additions ({entDiff.proposedAddCodes.length})
                    </div>
                    {entDiff.proposedAddCodes.length === 0 ? (
                      <div className="text-slate-400">No additions</div>
                    ) : (
                      <ul className="space-y-1">
                        {entDiff.proposedAddCodes.map((code) => (
                          <li
                            key={code}
                            className="rounded border border-emerald-200 bg-emerald-50 px-2.5 py-1.5 font-mono text-emerald-950"
                          >
                            + {code}
                          </li>
                        ))}
                      </ul>
                    )}
                  </div>

                  <div>
                    <div className="mb-1 font-semibold text-rose-800">
                      - Removals ({entDiff.proposedRemoveCodes.length})
                    </div>
                    {entDiff.proposedRemoveCodes.length === 0 ? (
                      <div className="text-slate-400">No removals</div>
                    ) : (
                      <ul className="space-y-1">
                        {entDiff.proposedRemoveCodes.map((code) => (
                          <li
                            key={code}
                            className="rounded border border-rose-200 bg-rose-50 px-2.5 py-1.5 font-mono text-rose-950"
                          >
                            - {code}
                          </li>
                        ))}
                      </ul>
                    )}
                  </div>
                </div>
              </div>
            </div>
          )}

          {/* 3. DATA GROUP ASSIGNMENT / SUBSET DETAIL */}
          {asn && (
            <div className="rounded-lg border border-slate-200 bg-slate-50/70 p-4 text-xs text-slate-800">
              <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                <div>
                  <strong>Target Type:</strong> {asn.targetType}
                </div>
                <div>
                  <strong>Target:</strong>{' '}
                  {asn.targetType === 'FIRM' ? asn.externalFirm : asn.userId}
                </div>
                <div>
                  <strong>Data Group:</strong> {asn.dataGroupName} (<code>{asn.dataGroupId}</code>)
                </div>
                <div>
                  <strong>Region:</strong> {asn.region}
                </div>
              </div>
              {asn.subsetItemIds.length > 0 && (
                <div className="mt-3 border-t border-slate-200 pt-3">
                  <strong>Assigned Subset Item IDs ({asn.subsetItemIds.length}):</strong>
                  <div className="mt-1.5 flex flex-wrap gap-1.5">
                    {asn.subsetItemIds.map((subId) => (
                      <code
                        key={subId}
                        className="rounded border border-indigo-200 bg-indigo-50 px-2 py-0.5 text-[11px] font-semibold text-indigo-800"
                      >
                        {subId}
                      </code>
                    ))}
                  </div>
                </div>
              )}
            </div>
          )}
        </div>

        {/* Footer */}
        <div
          className="flex flex-wrap items-center justify-between gap-3 border-t px-6 py-4"
          style={{
            backgroundColor: 'var(--org-surface-subtle)',
            borderColor: 'var(--org-border-color)',
          }}
        >
          <span className="text-xs text-slate-500">
            All approval/rejection decisions write immutable baseline audit rows to{' '}
            <code>entitlement_audit_log</code>.
          </span>

          <div className="flex items-center gap-2.5">
            <button
              type="button"
              onClick={onClose}
              className="rounded-lg border border-slate-300 bg-white px-4 py-2 text-xs font-semibold text-slate-700 hover:bg-slate-50"
            >
              Cancel
            </button>

            {!readOnly && (
              <>
                <button
                  type="button"
                  disabled={submitting}
                  onClick={() => onReject(item.recordId)}
                  className="rounded-lg border border-rose-300 bg-rose-50 px-4 py-2 text-xs font-semibold text-rose-800 hover:bg-rose-100 disabled:opacity-50"
                >
                  Reject Request
                </button>

                <span title={isSelfMaker ? SOD_TOOLTIP : undefined}>
                  <button
                    type="button"
                    disabled={isSelfMaker || submitting}
                    title={isSelfMaker ? SOD_TOOLTIP : 'Approve and promote to ACTIVE'}
                    onClick={() => onApprove(item.recordId)}
                    className="rounded-lg px-4 py-2 text-xs font-semibold text-white shadow-xs transition disabled:cursor-not-allowed disabled:opacity-45"
                    style={{ backgroundColor: 'var(--org-brand-primary)' }}
                  >
                    Approve &amp; Activate
                  </button>
                </span>
              </>
            )}
          </div>
        </div>
      </div>
    </div>
  );
};
