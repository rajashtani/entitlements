import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { AdminApiClient } from '../api/adminApi';
import type { PendingApprovalItem } from '../types/admin';
import { ApprovalDiffModal } from '../components/ApprovalDiffModal';
import { DataGroupManagementWidget } from '../components/DataGroupManagementWidget';
import { FirmSettingsWidget } from '../components/FirmSettingsWidget';
import { FloatingToast, type ToastMessage } from '../components/FloatingToast';
import { StatusBadge } from '../components/StatusBadge';
import { UserEntitlementDataGroupWidget } from '../components/UserEntitlementDataGroupWidget';

export type InternalAdminRole = 'MFE_ADMIN_GIDA' | 'MFE_ADMIN_BIZ' | 'IT_SUPPORT_RO';
export type WorkspaceTabKey = 'users' | 'groups' | 'firms' | 'approvals';
export type WidgetAccessMode = 'edit' | 'readonly' | 'hidden';

export interface InternalAdminWorkspaceProps {
  role: InternalAdminRole;
  api: AdminApiClient;
  loginId: string;
  defaultRegion?: string;
}

interface RoleWorkspacePolicy {
  defaultTab: WorkspaceTabKey;
  testId: string;
  emptyApprovalsText: string;
  tabs: {
    users: WidgetAccessMode;
    groups: WidgetAccessMode;
    firms: WidgetAccessMode;
    approvals: 'edit' | 'readonly';
  };
}

const ROLE_POLICIES: Record<InternalAdminRole, RoleWorkspacePolicy> = {
  MFE_ADMIN_GIDA: {
    defaultTab: 'users',
    testId: 'gida-admin-view',
    emptyApprovalsText: 'No pending GIDA approvals in queue.',
    tabs: {
      users: 'edit',
      groups: 'readonly',
      firms: 'edit',
      approvals: 'edit',
    },
  },
  IT_SUPPORT_RO: {
    defaultTab: 'users',
    testId: 'it-support-ro-view',
    emptyApprovalsText: 'No pending items across MFE_Admin queues.',
    tabs: {
      users: 'readonly',
      groups: 'readonly',
      firms: 'readonly',
      approvals: 'readonly',
    },
  },
  MFE_ADMIN_BIZ: {
    defaultTab: 'groups',
    testId: 'biz-admin-view',
    emptyApprovalsText: 'No pending Data Group approvals in queue.',
    tabs: {
      users: 'hidden',
      groups: 'edit',
      firms: 'readonly',
      approvals: 'edit',
    },
  },
};

const TAB_DEFINITIONS: ReadonlyArray<{ key: WorkspaceTabKey; label: string }> = [
  { key: 'users', label: 'User Entitlements' },
  { key: 'groups', label: 'Data Groups' },
  { key: 'firms', label: 'Firm Settings' },
  { key: 'approvals', label: 'Pending Approvals' },
];

/**
 * Unified workspace for internal MFE Admin & IT Support personas (`MFE_ADMIN_GIDA`, `IT_SUPPORT_RO`, `MFE_ADMIN_BIZ`).
 * Enforces a consistent 4-tab sequence (`User Entitlements` -> `Data Groups` -> `Firm Settings` -> `Pending Approvals`)
 * while controlling tab enablement, default landing tab, and edit vs. read-only mode per user profile.
 */
export const InternalAdminWorkspace: React.FC<InternalAdminWorkspaceProps> = ({
  role,
  api,
  loginId,
  defaultRegion = 'EMEA',
}) => {
  const policy = ROLE_POLICIES[role];
  const isApprovalsReadOnly = policy.tabs.approvals === 'readonly';

  const queryClient = useQueryClient();
  const queryKey = useMemo(() => ['internal-workspace', role, loginId] as const, [role, loginId]);

  const [activeTab, setActiveTab] = useState<WorkspaceTabKey>(policy.defaultTab);
  const [selectedApproval, setSelectedApproval] = useState<PendingApprovalItem | null>(null);
  const [banner, setBanner] = useState<{ type: 'success' | 'error'; text: string } | null>(null);
  const [approvalToast, setApprovalToast] = useState<ToastMessage | null>(null);

  // Reset active tab and transient modal/banner state whenever persona role or loginId changes
  useEffect(() => {
    setActiveTab(ROLE_POLICIES[role].defaultTab);
    setSelectedApproval(null);
    setBanner(null);
    setApprovalToast(null);
  }, [role, loginId]);

  // Synchronous guard so a hidden tab can never render even on the exact frame a role prop changes
  const effectiveTab: WorkspaceTabKey =
    policy.tabs[activeTab] === 'hidden' ? policy.defaultTab : activeTab;

  const { data: workspaceData, error: loadError } = useQuery({
    queryKey,
    queryFn: async () => {
      const [catRes, allGroups, pendingApprovals] = await Promise.all([
        api.getEntitlementCatalog(),
        api.listDataGroups(),
        api.listPendingApprovals(),
      ]);
      return { catalog: catRes.entitlements, allGroups, pendingApprovals };
    },
  });

  useEffect(() => {
    if (loadError) {
      setBanner({
        type: 'error',
        text: loadError instanceof Error ? loadError.message : 'Failed to load workspace reference data',
      });
    }
  }, [loadError]);

  const catalog = workspaceData?.catalog ?? [];
  const allGroups = workspaceData?.allGroups ?? [];
  const pendingApprovals = workspaceData?.pendingApprovals ?? [];

  const activeGroups = useMemo(
    () => allGroups.filter((g) => g.status === 'ACTIVE'),
    [allGroups]
  );

  const loadReferenceData = useCallback(async () => {
    await queryClient.invalidateQueries({ queryKey });
  }, [queryClient, queryKey]);

  const handleSelectTab = (tabKey: WorkspaceTabKey) => {
    if (policy.tabs[tabKey] === 'hidden') return;
    setBanner(null);
    setApprovalToast(null);
    setActiveTab(tabKey);
  };

  const approveMutation = useMutation({
    mutationFn: (recordId: string) => api.approveRecord(recordId),
    onMutate: () => setApprovalToast(null),
    onSuccess: async (res) => {
      setSelectedApproval(null);
      setApprovalToast({
        type: 'success',
        text: `Approved '${res.recordId}' -> atomically promoted to ACTIVE (logged to entitlement_audit_log).`,
      });
      await loadReferenceData();
    },
    onError: (err) => {
      setApprovalToast({
        type: 'error',
        text: err instanceof Error ? err.message : 'Approval failed',
      });
    },
  });

  const rejectMutation = useMutation({
    mutationFn: (recordId: string) => api.rejectRecord(recordId),
    onMutate: () => setApprovalToast(null),
    onSuccess: async (res) => {
      setSelectedApproval(null);
      setApprovalToast({
        type: 'success',
        text: `Rejected pending request '${res.recordId}'.`,
      });
      await loadReferenceData();
    },
    onError: (err) => {
      setApprovalToast({
        type: 'error',
        text: err instanceof Error ? err.message : 'Rejection failed',
      });
    },
  });

  const submitting = approveMutation.isPending || rejectMutation.isPending;

  const handleApprove = (recordId: string) => {
    if (!isApprovalsReadOnly) approveMutation.mutate(recordId);
  };

  const handleReject = (recordId: string) => {
    if (!isApprovalsReadOnly) rejectMutation.mutate(recordId);
  };

  return (
    <div className="space-y-5" data-testid={policy.testId}>
      {/* Consistent 4-Tab Navigation Bar */}
      <div
        className="flex flex-wrap items-center gap-2 rounded-xl border p-4 shadow-xs"
        style={{
          backgroundColor: 'var(--org-surface-card)',
          borderColor: 'var(--org-border-color)',
        }}
      >
        {TAB_DEFINITIONS.filter(({ key }) => policy.tabs[key] !== 'hidden').map(({ key, label }) => {
          const tabMode = policy.tabs[key];
          const isActive = effectiveTab === key;
          const isApprovalsTab = key === 'approvals';

          return (
            <button
              key={key}
              type="button"
              data-testid={`workspace-tab-${key}`}
              title={tabMode === 'readonly' ? `${label} (Read-Only)` : label}
              onClick={() => handleSelectTab(key)}
              className={`inline-flex items-center gap-2 rounded-lg px-3.5 py-2 text-xs font-semibold transition ${
                isActive
                  ? 'bg-slate-900 text-white'
                  : 'bg-slate-100 text-slate-700 hover:bg-slate-200'
              }`}
            >
              <span>{label}</span>
              {isApprovalsTab && (
                <span className="rounded-full bg-amber-200 px-2 py-0.5 text-[11px] font-bold text-amber-950">
                  {pendingApprovals.length}
                </span>
              )}
            </button>
          );
        })}
      </div>

      {banner && (
        <div
          role="status"
          className={`flex items-start justify-between gap-2 rounded-lg border px-4 py-3 text-xs font-medium ${
            banner.type === 'success'
              ? 'border-emerald-200 bg-emerald-50 text-emerald-900'
              : 'border-rose-200 bg-rose-50 text-rose-900'
          }`}
        >
          <span>{banner.text}</span>
          <button
            type="button"
            onClick={() => setBanner(null)}
            aria-label="Dismiss notification"
            className="shrink-0 rounded px-1 opacity-70 transition hover:bg-black/5 hover:opacity-100"
          >
            &times;
          </button>
        </div>
      )}

      {/* TAB 1: USER ENTITLEMENTS */}
      {effectiveTab === 'users' && policy.tabs.users !== 'hidden' && (
        <UserEntitlementDataGroupWidget
          api={api}
          mode={policy.tabs.users}
          catalog={catalog}
          approvedGroups={policy.tabs.users === 'edit' ? activeGroups : allGroups}
          onDataChanged={policy.tabs.users === 'edit' ? loadReferenceData : undefined}
          onNotify={policy.tabs.users === 'edit' ? setBanner : undefined}
        />
      )}

      {/* TAB 2: DATA GROUPS */}
      {effectiveTab === 'groups' && policy.tabs.groups !== 'hidden' && (
        <DataGroupManagementWidget
          api={api}
          mode={policy.tabs.groups}
          onDataChanged={policy.tabs.groups === 'edit' ? loadReferenceData : undefined}
        />
      )}

      {/* TAB 3: FIRM SETTINGS */}
      {effectiveTab === 'firms' && policy.tabs.firms !== 'hidden' && (
        <FirmSettingsWidget
          api={api}
          mode={policy.tabs.firms}
          catalog={catalog}
          approvedGroups={policy.tabs.firms === 'edit' ? activeGroups : allGroups}
          onDataChanged={policy.tabs.firms === 'edit' ? loadReferenceData : undefined}
          onNotify={policy.tabs.firms === 'edit' ? setBanner : undefined}
        />
      )}

      {/* TAB 4: PENDING APPROVALS */}
      {effectiveTab === 'approvals' && (
        <div
          className="overflow-hidden rounded-xl border shadow-xs"
          style={{
            backgroundColor: 'var(--org-surface-card)',
            borderColor: 'var(--org-border-color)',
          }}
        >
          {pendingApprovals.length === 0 ? (
            <div className="p-8 text-center text-sm text-slate-500">
              {policy.emptyApprovalsText}
            </div>
          ) : (
            <div className="divide-y divide-slate-100">
              {pendingApprovals.map((item) => {
                const isSelf =
                  item.selfApprovalBlocked ||
                  item.makerId.toLowerCase() === loginId.toLowerCase();
                const approvalStaticTypes =
                  item.dataGroupDiff?.proposedVersion.staticDataTypes?.length
                    ? item.dataGroupDiff.proposedVersion.staticDataTypes
                    : item.dataGroupDiff?.activeVersion?.staticDataTypes?.length
                      ? item.dataGroupDiff.activeVersion.staticDataTypes
                      : Array.from(
                          new Set(
                            (
                              item.dataGroupDiff?.proposedVersion.items ??
                              item.dataGroupDiff?.activeVersion?.items ??
                              []
                            ).map((it) => it.staticDataType)
                          )
                        );

                return (
                  <div
                    key={item.recordId}
                    className="flex flex-wrap items-center justify-between gap-4 p-4 hover:bg-slate-50/70"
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
                        {approvalStaticTypes.map((st) => (
                          <span
                            key={st}
                            data-testid="pending-approval-static-type-badge"
                            className="rounded border border-slate-200 bg-slate-100 px-2 py-0.5 font-mono text-[11px] font-semibold text-slate-700"
                          >
                            {st}
                          </span>
                        ))}
                        <span className="text-sm font-semibold text-slate-900">{item.title}</span>
                      </div>
                      <p className="mt-1 text-xs text-slate-600">
                        {item.summary} &middot; Maker: <code>{item.makerId}</code>
                        {!isApprovalsReadOnly && isSelf && (
                          <span className="ml-2 font-semibold text-amber-800">
                            (SOD-02: Self-approval disabled)
                          </span>
                        )}
                      </p>
                    </div>

                    {isApprovalsReadOnly ? (
                      <button
                        type="button"
                        onClick={() => {
                          setApprovalToast(null);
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
                          setApprovalToast(null);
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

      <FloatingToast
        toast={approvalToast}
        onDismiss={() => setApprovalToast(null)}
        testId="pending-approval-toast"
      />

      <ApprovalDiffModal
        item={selectedApproval}
        currentLoginId={loginId}
        readOnly={isApprovalsReadOnly}
        submitting={submitting}
        onApprove={(id) => void handleApprove(id)}
        onReject={(id) => void handleReject(id)}
        onClose={() => setSelectedApproval(null)}
      />
    </div>
  );
};
