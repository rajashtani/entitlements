import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { AdminApiClient } from '../api/adminApi';
import type { PendingApprovalItem, UserSearchResult } from '../types/admin';
import { ApprovalDiffModal } from '../components/ApprovalDiffModal';
import { FirmUsersAndSubsetsWidget } from '../components/FirmUsersAndSubsetsWidget';
import { useToast } from '../components/FloatingToast';
import { ModalShell } from '../components/ModalShell';
import { StatusBadge } from '../components/StatusBadge';

export type ExtAdminTabKey = 'users' | 'preferences' | 'approvals';
export type ReportDeliveryMode = 'EMAIL_PDF' | 'PORTAL_CSV' | 'SFTP';

const REPORT_DELIVERY_LABELS: Record<ReportDeliveryMode, string> = {
  EMAIL_PDF: 'End-of-Day Treasury PDF (Email)',
  PORTAL_CSV: 'Portal Download Only (CSV / Excel)',
  SFTP: 'Automated Settlement Feed (SFTP)',
};

export interface ExtAdminViewProps {
  api: AdminApiClient;
  loginId: string;
  externalFirm: string;
  mode?: 'edit' | 'readonly';
}

export const ExtAdminView: React.FC<ExtAdminViewProps> = ({
  api,
  loginId,
  externalFirm,
  mode = 'edit',
}) => {
  const isReadOnly = mode === 'readonly';

  const queryClient = useQueryClient();
  const queryKey = useMemo(
    () => ['ext-workspace', externalFirm, loginId] as const,
    [externalFirm, loginId]
  );

  const [activeTab, setActiveTab] = useState<ExtAdminTabKey>('users');

  // Firm-wide MFE-local preferences (outside EEMS)
  const [savedReportDeliveryMode, setSavedReportDeliveryMode] =
    useState<ReportDeliveryMode>('EMAIL_PDF');
  const [draftReportDeliveryMode, setDraftReportDeliveryMode] =
    useState<ReportDeliveryMode>('EMAIL_PDF');

  // Modals
  const [confirmDisableUser, setConfirmDisableUser] = useState<UserSearchResult | null>(null);
  const [selectedApproval, setSelectedApproval] = useState<PendingApprovalItem | null>(null);
  const { showToast, dismissToast } = useToast();

  // Reset tab, modals, toast, and local firm preference state when tenant firm changes
  useEffect(() => {
    setActiveTab('users');
    setConfirmDisableUser(null);
    setSelectedApproval(null);
    dismissToast();
    setSavedReportDeliveryMode('EMAIL_PDF');
    setDraftReportDeliveryMode('EMAIL_PDF');
  }, [externalFirm, dismissToast]);

  const {
    data: workspaceData,
    isLoading: loading,
    error: loadError,
  } = useQuery({
    queryKey,
    enabled: Boolean(externalFirm),
    queryFn: async () => {
      const [firmSettings, firmCeiling, firmGroups, firmUsers, catRes, pendingApprovals] =
        await Promise.all([
          api.getFirmSettings(externalFirm),
          api.getFirmEntitlements(externalFirm),
          api.listDataGroups(),
          api.listFirmUsers(externalFirm),
          api.getEntitlementCatalog(),
          api.listPendingApprovals(),
        ]);
      return {
        firmSettings,
        firmCeiling,
        firmGroups,
        firmUsers,
        catalog: catRes.entitlements,
        pendingApprovals,
      };
    },
  });

  useEffect(() => {
    if (loadError) {
      showToast({
        type: 'error',
        text: loadError instanceof Error ? loadError.message : 'Failed to load firm admin workspace',
        testId: 'ext-workspace-toast',
      });
    }
  }, [loadError, showToast]);

  const firmSettings = workspaceData?.firmSettings ?? null;
  const firmCeiling = workspaceData?.firmCeiling ?? null;
  const firmGroups = workspaceData?.firmGroups ?? [];
  const firmUsers = workspaceData?.firmUsers ?? [];
  const catalog = workspaceData?.catalog ?? [];
  const pendingApprovals = workspaceData?.pendingApprovals ?? [];

  const loadFirmWorkspace = useCallback(async () => {
    await queryClient.invalidateQueries({ queryKey });
  }, [queryClient, queryKey]);

  // Guard against remaining on Pending Approvals tab if GIDA disables 4-eyes for the firm
  useEffect(() => {
    if (firmSettings && !firmSettings.makerCheckerEnabled && activeTab === 'approvals') {
      setActiveTab('users');
    }
  }, [firmSettings, activeTab]);

  const disableUserMutation = useMutation({
    mutationFn: (userId: string) => api.disableUser(userId),
    onMutate: () => dismissToast(),
    onSuccess: async (res) => {
      setConfirmDisableUser(null);
      showToast({
        type: 'success',
        text: `Proactively disabled '${res.userId}' from IAS portal access (is_disabled = true). All capabilities now fail-closed with USER_DISABLED_BY_FIRM_ADMIN.`,
        testId: 'ext-disable-user-toast',
      });
      await loadFirmWorkspace();
    },
    onError: (err) => {
      showToast({
        type: 'error',
        text: err instanceof Error ? err.message : 'Failed to disable user',
        testId: 'ext-disable-user-toast',
      });
    },
  });

  const approveMutation = useMutation({
    mutationFn: (recordId: string) => api.approveRecord(recordId),
    onMutate: () => dismissToast(),
    onSuccess: async (res) => {
      setSelectedApproval(null);
      showToast({
        type: 'success',
        text: `Approved '${res.recordId}' -> promoted to ACTIVE.`,
        testId: 'ext-pending-approval-toast',
      });
      await loadFirmWorkspace();
    },
    onError: (err) => {
      showToast({
        type: 'error',
        text: err instanceof Error ? err.message : 'Approval failed',
        testId: 'ext-pending-approval-toast',
      });
    },
  });

  const rejectMutation = useMutation({
    mutationFn: (recordId: string) => api.rejectRecord(recordId),
    onMutate: () => dismissToast(),
    onSuccess: async (res) => {
      setSelectedApproval(null);
      showToast({
        type: 'success',
        text: `Rejected pending request '${res.recordId}'.`,
        testId: 'ext-pending-approval-toast',
      });
      await loadFirmWorkspace();
    },
    onError: (err) => {
      showToast({
        type: 'error',
        text: err instanceof Error ? err.message : 'Rejection failed',
        testId: 'ext-pending-approval-toast',
      });
    },
  });

  const submitting =
    disableUserMutation.isPending || approveMutation.isPending || rejectMutation.isPending;

  const handleConfirmDisable = () => {
    if (!isReadOnly && confirmDisableUser) {
      disableUserMutation.mutate(confirmDisableUser.loginId);
    }
  };

  const handleApprove = (recordId: string) => {
    if (!isReadOnly) approveMutation.mutate(recordId);
  };

  const handleReject = (recordId: string) => {
    if (!isReadOnly) rejectMutation.mutate(recordId);
  };

  const firmDisplayName = firmSettings?.firmName ?? externalFirm;
  const makerCheckerOn = firmSettings?.makerCheckerEnabled ?? false;
  const fourEyesBadge = firmSettings
    ? {
        status: firmSettings.makerCheckerEnabled ? 'PENDING_APPROVAL' : 'ACTIVE',
        shortLabel: firmSettings.makerCheckerEnabled
          ? 'Firm 4-Eyes: ON (SOD-02 Required)'
          : 'Firm 4-Eyes: OFF (Immediate Activation)',
        summaryLabel: firmSettings.makerCheckerEnabled
          ? '4-Eyes ON (SOD-02 Required)'
          : '4-Eyes OFF (Immediate Activation)',
      }
    : {
        status: 'INACTIVE',
        shortLabel: loading ? 'Firm 4-Eyes: Loading…' : 'Firm 4-Eyes: Unavailable',
        summaryLabel: loading ? 'Loading policy…' : 'Unavailable',
      };
  const isPreferencesDirty =
    !isReadOnly && draftReportDeliveryMode !== savedReportDeliveryMode;

  const handleSaveFirmPreferences = () => {
    if (isReadOnly || !isPreferencesDirty) return;
    setSavedReportDeliveryMode(draftReportDeliveryMode);
    showToast({
      type: 'success',
      text: `Updated MFE-local Report Delivery & UI Preferences for '${firmDisplayName}' to '${REPORT_DELIVERY_LABELS[draftReportDeliveryMode]}'.`,
      testId: 'ext-preferences-toast',
    });
  };

  const firmAllowedDefinitionsCount = useMemo(() => {
    if (!firmCeiling) return 0;
    const allowedSet = new Set(firmCeiling.activeEntitlements);
    return catalog.filter((d) => d.active && allowedSet.has(d.code)).length;
  }, [catalog, firmCeiling]);

  const unmappedCeilingCount = useMemo(() => {
    if (!firmCeiling) return 0;
    const activeCatalogCodes = new Set(catalog.filter((d) => d.active).map((d) => d.code));
    return new Set(firmCeiling.activeEntitlements.filter((c) => !activeCatalogCodes.has(c))).size;
  }, [catalog, firmCeiling]);

  const pendingCeilingChangesCount = useMemo(() => {
    if (!firmCeiling) return 0;
    return firmCeiling.pendingAdditions.length + firmCeiling.pendingRemovals.length;
  }, [firmCeiling]);

  const activeFirmGroupsCount = useMemo(
    () => firmGroups.filter((g) => g.isActive && g.status === 'ACTIVE').length,
    [firmGroups]
  );

  const activeUsersCount = useMemo(
    () => firmUsers.filter((u) => !u.isDisabled).length,
    [firmUsers]
  );

  const disabledUsersCount = firmUsers.length - activeUsersCount;

  const effectiveTab: ExtAdminTabKey =
    !makerCheckerOn && activeTab === 'approvals' ? 'users' : activeTab;

  const handleSelectTab = (tabKey: ExtAdminTabKey) => {
    dismissToast();
    setActiveTab(tabKey);
  };

  return (
    <div className="space-y-5" data-testid="ext-admin-view">
      {/* Top Workspace Navigation Bar */}
      <div
        className="flex flex-wrap items-center justify-between gap-3 rounded-xl border p-4 shadow-xs"
        style={{
          backgroundColor: 'var(--org-surface-card)',
          borderColor: 'var(--org-border-color)',
        }}
      >
        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            data-testid="ext-tab-users"
            onClick={() => handleSelectTab('users')}
            className={`rounded-lg px-3.5 py-2 text-xs font-semibold transition ${
              effectiveTab === 'users'
                ? 'bg-slate-900 text-white'
                : 'bg-slate-100 text-slate-700 hover:bg-slate-200'
            }`}
          >
            Firm Users &amp; Subsets ({firmUsers.length})
          </button>

          <button
            type="button"
            data-testid="ext-tab-preferences"
            onClick={() => handleSelectTab('preferences')}
            className={`inline-flex items-center gap-2 rounded-lg px-3.5 py-2 text-xs font-semibold transition ${
              effectiveTab === 'preferences'
                ? 'bg-slate-900 text-white'
                : 'bg-slate-100 text-slate-700 hover:bg-slate-200'
            }`}
          >
            <span>Firm Preferences</span>
            {isPreferencesDirty && (
              <span
                className="h-2 w-2 rounded-full bg-amber-400"
                title="Unsaved firm preference changes"
                aria-label="Unsaved firm preference changes"
              />
            )}
          </button>

          {makerCheckerOn && (
            <button
              type="button"
              data-testid="ext-tab-approvals"
              onClick={() => handleSelectTab('approvals')}
              className={`inline-flex items-center gap-2 rounded-lg px-3.5 py-2 text-xs font-semibold transition ${
                effectiveTab === 'approvals'
                  ? 'bg-slate-900 text-white'
                  : 'bg-slate-100 text-slate-700 hover:bg-slate-200'
              }`}
            >
              <span>Pending Approvals</span>
              <span className="rounded-full bg-amber-200 px-2 py-0.5 text-[11px] font-bold text-amber-950">
                {pendingApprovals.length}
              </span>
            </button>
          )}
        </div>

        <div className="flex flex-wrap items-center gap-2 text-xs">
          <span className="rounded bg-slate-100 px-2.5 py-1 font-semibold text-slate-700">
            Tenant: {firmDisplayName}
          </span>
          <StatusBadge
            status={fourEyesBadge.status}
            label={fourEyesBadge.shortLabel}
          />
        </div>
      </div>

      {/* TAB 1: FIRM USERS & SUBSETS (MASTER-DETAIL WORKSPACE) */}
      {effectiveTab === 'users' && (
        <FirmUsersAndSubsetsWidget
          api={api}
          loginId={loginId}
          externalFirm={externalFirm}
          firmUsers={firmUsers}
          loadingUsers={loading}
          firmSettings={firmSettings}
          firmCeiling={firmCeiling}
          firmGroups={firmGroups}
          catalog={catalog}
          mode={mode}
          submittingExternal={submitting}
          onRequestDisableUser={(user) => {
            dismissToast();
            setConfirmDisableUser(user);
          }}
          onDataChanged={loadFirmWorkspace}
        />
      )}

      {/* TAB 2: FIRM-WIDE REPORT DELIVERY & UI PREFERENCES + GOVERNANCE SUMMARY */}
      {effectiveTab === 'preferences' && (
        <div
          className="space-y-5 rounded-xl border p-5 shadow-xs"
          style={{
            backgroundColor: 'var(--org-surface-card)',
            borderColor: 'var(--org-border-color)',
          }}
          data-testid="firm-preferences-panel"
        >
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div className="flex flex-wrap items-center gap-2">
              <h3 className="text-sm font-semibold text-slate-900">
                {firmDisplayName}{' '}
                <span className="font-mono text-xs font-medium text-slate-500">
                  ({externalFirm})
                </span>
              </h3>
              {isReadOnly && (
                <span className="rounded bg-slate-100 px-2.5 py-1 text-xs font-medium text-slate-600">
                  Read-Only View
                </span>
              )}
              {isPreferencesDirty && (
                <span className="rounded bg-amber-100 px-2 py-0.5 text-[10px] font-bold text-amber-800">
                  Unsaved change
                </span>
              )}
            </div>

            {!isReadOnly && (
              <div className="flex items-center gap-2">
                {isPreferencesDirty && (
                  <button
                    type="button"
                    onClick={() => setDraftReportDeliveryMode(savedReportDeliveryMode)}
                    className="rounded-lg border border-slate-300 bg-white px-3.5 py-2 text-xs font-semibold text-slate-700 hover:bg-slate-50"
                  >
                    Reset
                  </button>
                )}
                <button
                  type="button"
                  disabled={!isPreferencesDirty}
                  onClick={handleSaveFirmPreferences}
                  className="rounded-lg px-4 py-2 text-xs font-semibold text-white disabled:opacity-50"
                  style={{ backgroundColor: 'var(--org-brand-primary)' }}
                >
                  Save Firm Preferences
                </button>
              </div>
            )}
          </div>

          <div className="rounded-xl border border-slate-200 bg-slate-50/70 p-4">
            <div className="flex flex-wrap items-center justify-between gap-4">
              <div className="space-y-1 text-xs">
                <label
                  htmlFor="firm-report-delivery-select"
                  className="block font-semibold text-slate-900"
                >
                  Default Treasury &amp; Settlement Report Delivery Channel
                </label>
                <p className="text-slate-600">
                  Applies across <strong>{firmDisplayName}</strong> portal users for scheduled
                  end-of-day statements and settlement confirmations.
                </p>
              </div>

              <select
                id="firm-report-delivery-select"
                disabled={isReadOnly}
                value={isReadOnly ? savedReportDeliveryMode : draftReportDeliveryMode}
                onChange={(e) =>
                  setDraftReportDeliveryMode(e.target.value as ReportDeliveryMode)
                }
                className="rounded-lg border border-slate-300 bg-white px-3.5 py-2 text-xs font-medium text-slate-800 disabled:cursor-not-allowed disabled:opacity-60"
              >
                <option value="EMAIL_PDF">End-of-Day Treasury PDF (Email)</option>
                <option value="PORTAL_CSV">Portal Download Only (CSV / Excel)</option>
                <option value="SFTP">Automated Settlement Feed (SFTP)</option>
              </select>
            </div>
          </div>

          {/* Read-Only Firm Governance & Scope Summary */}
          <div>
            <h4 className="mb-3 text-xs font-semibold uppercase tracking-wide text-slate-500">
              GIDA-Managed Firm Governance &amp; Scope Summary (Read-Only)
            </h4>
            <div className="grid grid-cols-1 gap-3 md:grid-cols-2 lg:grid-cols-4">
              <div className="rounded-lg border border-slate-200 bg-white px-3.5 py-2.5 text-xs">
                <div className="font-semibold uppercase tracking-wide text-slate-500">
                  Region &amp; Upstream EEMS Group
                </div>
                <div className="mt-1 flex flex-wrap items-center gap-2 font-semibold text-slate-900">
                  {loading ? (
                    <span className="text-slate-400">Loading…</span>
                  ) : (
                    <>
                      <span>{firmSettings?.region ?? firmCeiling?.region ?? '—'}</span>
                      <code className="rounded bg-slate-100 px-1.5 py-0.5 font-mono text-[11px] text-slate-700">
                        {firmSettings?.eemsGroup ?? firmCeiling?.eemsGroup ?? '—'}
                      </code>
                    </>
                  )}
                </div>
              </div>

              <div className="rounded-lg border border-slate-200 bg-white px-3.5 py-2.5 text-xs">
                <div className="font-semibold uppercase tracking-wide text-slate-500">
                  Active Firm Entitlement Ceiling
                </div>
                <div className="mt-1 font-semibold text-slate-900">
                  {loading ? (
                    <span className="text-slate-400">Loading…</span>
                  ) : !firmCeiling ? (
                    <span className="text-slate-400">—</span>
                  ) : (
                    <>
                      {firmAllowedDefinitionsCount} delegable capabilities
                      {unmappedCeilingCount > 0 && (
                        <span className="ml-1.5 font-normal text-slate-500">
                          (+{unmappedCeilingCount} not in active catalog)
                        </span>
                      )}
                      {pendingCeilingChangesCount > 0 && (
                        <span className="ml-1.5 rounded bg-amber-100 px-1.5 py-0.5 text-[10px] font-bold text-amber-800">
                          {pendingCeilingChangesCount} pending
                        </span>
                      )}
                    </>
                  )}
                </div>
              </div>

              <div className="rounded-lg border border-slate-200 bg-white px-3.5 py-2.5 text-xs">
                <div className="font-semibold uppercase tracking-wide text-slate-500">
                  Assigned Firm Data Groups
                </div>
                <div className="mt-1 font-semibold text-slate-900">
                  {loading ? (
                    <span className="text-slate-400">Loading…</span>
                  ) : (
                    <>
                      {activeFirmGroupsCount} active Data Group
                      {activeFirmGroupsCount === 1 ? '' : 's'}
                      {firmGroups.length !== activeFirmGroupsCount && (
                        <span className="ml-1.5 font-normal text-slate-500">
                          ({firmGroups.length} total)
                        </span>
                      )}
                    </>
                  )}
                </div>
              </div>

              <div className="rounded-lg border border-slate-200 bg-white px-3.5 py-2.5 text-xs">
                <div className="font-semibold uppercase tracking-wide text-slate-500">
                  Firm User Roster
                </div>
                <div className="mt-1 font-semibold text-slate-900">
                  {loading ? (
                    <span className="text-slate-400">Loading…</span>
                  ) : (
                    <>
                      {firmUsers.length} total ({activeUsersCount} active
                      {disabledUsersCount > 0 ? `, ${disabledUsersCount} disabled` : ''})
                    </>
                  )}
                </div>
              </div>
            </div>
          </div>
        </div>
      )}

      {/* TAB 3: CONDITIONAL PENDING APPROVALS (maker_checker_enabled === true) */}
      {effectiveTab === 'approvals' && makerCheckerOn && (
        <div
          className="overflow-hidden rounded-xl border shadow-xs"
          style={{
            backgroundColor: 'var(--org-surface-card)',
            borderColor: 'var(--org-border-color)',
          }}
        >
          {pendingApprovals.length === 0 ? (
            <div className="p-8 text-center text-sm text-slate-500">
              No pending approvals for <strong>{firmDisplayName}</strong>.
            </div>
          ) : (
            <div className="divide-y divide-slate-100">
              {pendingApprovals.map((item) => {
                const isSelf =
                  item.selfApprovalBlocked ||
                  item.makerId.trim().toLowerCase() === loginId.trim().toLowerCase();
                return (
                  <div
                    key={item.recordId}
                    className="flex flex-wrap items-center justify-between gap-4 p-4 hover:bg-slate-50/70"
                  >
                    <div>
                      <div className="flex items-center gap-2">
                        <StatusBadge status="PENDING_APPROVAL" />
                        <span className="text-sm font-semibold text-slate-900">{item.title}</span>
                      </div>
                      <p className="mt-1 text-xs text-slate-600">
                        {item.summary} &middot; Maker: <code>{item.makerId}</code>
                        {!isReadOnly && isSelf && (
                          <span className="ml-2 font-semibold text-amber-800">
                            (SOD-02: Self-approval disabled)
                          </span>
                        )}
                      </p>
                    </div>
                    {isReadOnly ? (
                      <button
                        type="button"
                        onClick={() => {
                          dismissToast();
                          setSelectedApproval(item);
                        }}
                        className="rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-xs font-semibold text-slate-700 hover:bg-slate-50"
                      >
                        Inspect Diff (Read-Only)
                      </button>
                    ) : (
                      <button
                        type="button"
                        onClick={() => {
                          dismissToast();
                          setSelectedApproval(item);
                        }}
                        className="rounded-lg border border-indigo-300 bg-indigo-50 px-3.5 py-2 text-xs font-semibold text-indigo-800 hover:bg-indigo-100"
                      >
                        Review &amp; Approve / Reject
                      </button>
                    )}
                  </div>
                );
              })}
            </div>
          )}
        </div>
      )}

      {/* PROACTIVE DISABLE USER CONFIRMATION MODAL */}
      <ModalShell
        isOpen={Boolean(confirmDisableUser)}
        onClose={() => setConfirmDisableUser(null)}
        zIndexClass="z-50"
        maxWidthClass="max-w-md"
        testId="disable-user-modal"
        badges={<StatusBadge status="DISABLED" label="Step 1 Proactive Portal Offboarding" />}
        title={
          confirmDisableUser
            ? `Disable ${confirmDisableUser.firstName} ${confirmDisableUser.lastName} (${confirmDisableUser.loginId})?`
            : ''
        }
        footer={
          <div className="ml-auto flex items-center gap-2.5">
            <button
              type="button"
              onClick={() => setConfirmDisableUser(null)}
              className="rounded-lg border border-slate-300 bg-white px-4 py-2 text-xs font-semibold text-slate-700 hover:bg-slate-50"
            >
              Cancel
            </button>
            <button
              type="button"
              disabled={submitting || isReadOnly}
              onClick={() => void handleConfirmDisable()}
              className="rounded-lg bg-rose-700 px-4 py-2 text-xs font-semibold text-white hover:bg-rose-800 disabled:opacity-50"
            >
              Confirm Immediate Disablement
            </button>
          </div>
        }
      >
        {confirmDisableUser && (
          <p className="text-xs leading-relaxed text-slate-600">
            This immediately sets <code>mfe_user_access_status.is_disabled = true</code> and locks{' '}
            <strong>{confirmDisableUser.loginId}</strong> out of all IAS operational and admin
            capabilities fail-closed (<code>USER_DISABLED_BY_FIRM_ADMIN</code>) while GIDA
            completes full enterprise offboarding.
          </p>
        )}
      </ModalShell>

      <ApprovalDiffModal
        item={selectedApproval}
        currentLoginId={loginId}
        readOnly={isReadOnly}
        submitting={submitting}
        onApprove={(id) => void handleApprove(id)}
        onReject={(id) => void handleReject(id)}
        onClose={() => setSelectedApproval(null)}
      />
    </div>
  );
};
