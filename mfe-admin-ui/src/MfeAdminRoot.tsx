import React, { useMemo, useState } from 'react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import './index.css';
import { createAdminApiClient } from './api/adminApi';
import { ToastProvider } from './components/FloatingToast';
import { StatusBadge } from './components/StatusBadge';
import { ExtAdminView } from './views/ExtAdminView';
import { InternalAdminWorkspace } from './views/InternalAdminWorkspace';

export interface MfeAdminDecision {
  allowed: boolean;
  missing: string[];
  reason: string;
}

export interface MfeAdminProps {
  loginId: string;
  userType?: string;
  functionalUnit?: string;
  externalFirm?: string;
  role?: string;
  region?: string;
  groups?: string[];
  decisions?: Record<string, MfeAdminDecision>;
  authHeaders?: Record<string, string>;
  apiBaseUrl?: string;
}

const ROLE_TITLES: Record<string, { title: string; subtitle: string; sodNote: string }> = {
  MFE_ADMIN_BIZ: {
    title: 'Fine Grained Entitlements Administration (Master User)',
    subtitle:
      'Author versioned Data Groups (Products, Issuing Agencies & Dealers) as Generic Templates or Client-specific groups with 4-eyes Maker/Checker lifecycle.',
    sodNote: 'SOD-02 Mandatory (Maker != Checker) · SOD-03 Isolated from transactional actions',
  },
  MFE_ADMIN_GIDA: {
    title: 'GIDA Entitlement Administration',
    subtitle:
      'Assign approved Data Groups to Client firms, manage internal user fine-grained entitlements, EEMS-bounded firm ceilings, and opt-in Client Maker/Checker settings.',
    sodNote: 'SOD-02 Mandatory (Maker != Checker) · SOD-03 Zero business-processing module access',
  },
  MFE_ADMIN_EXT: {
    title: 'Entitlement and Data Group Administration',
    subtitle:
      'Manage users, delegate fine-grained entitlements within firm ceiling, assign Data Group subsets, and proactively disable firm users.',
    sodNote: 'Tenant-Locked to own ExternalFirm · Conditional SOD-02 per firm_settings',
  },
  IT_SUPPORT_RO: {
    title: 'IT Support — Read-Only Diagnostics',
    subtitle:
      'Inspect User Entitlements, Data Groups, Firm Settings/Ceilings, and Pending Queues without mutation rights.',
    sodNote: 'SOD-10 Read-Only Isolation (View Only)',
  },
};

/**
 * Standalone & Host-Mountable MFE Admin Root Component (Phase 1.1).
 */
export const MfeAdminRoot: React.FC<MfeAdminProps> = ({
  loginId,
  userType,
  functionalUnit,
  externalFirm,
  role,
  region = 'EMEA',
  groups = [],
  decisions = {},
  authHeaders,
  apiBaseUrl,
}) => {
  const normalizedRole = (role ?? '').trim().toUpperCase();
  const roleMeta = ROLE_TITLES[normalizedRole];
  const canWriteAdmin = decisions['ui:action:admin:admin']?.allowed ?? normalizedRole !== 'IT_SUPPORT_RO';
  const canViewAdmin = decisions['ui:action:admin:view']?.allowed ?? Boolean(roleMeta);

  const [queryClient] = useState(
    () =>
      new QueryClient({
        defaultOptions: {
          queries: {
            retry: false,
            refetchOnWindowFocus: false,
          },
        },
      })
  );

  const api = useMemo(
    () =>
      createAdminApiClient({
        loginId,
        region,
        authHeaders,
        apiBaseUrl,
      }),
    [loginId, region, authHeaders, apiBaseUrl]
  );

  if (!canViewAdmin || !roleMeta) {
    return (
      <section className="space-y-4" data-testid="mfe-admin-root">
        <div className="rounded-xl border border-rose-200 bg-rose-50 p-6 text-sm text-rose-900">
          <strong>Access Denied:</strong> Active persona <code>{loginId}</code> does not hold an
          authorized MFE Admin or IT Support Read-Only role (<code>MFE_ADMIN_BIZ</code>,{' '}
          <code>MFE_ADMIN_GIDA</code>, <code>MFE_ADMIN_EXT</code>, or <code>IT_SUPPORT_RO</code>).
        </div>
      </section>
    );
  }

  return (
    <QueryClientProvider client={queryClient}>
      <section className="relative" data-testid="mfe-admin-root">
        <ToastProvider>
          <div className="space-y-5">
            {/* Admin Context Banner */}
      <div
        className="rounded-xl border p-5 shadow-xs"
        style={{
          backgroundColor: 'var(--org-surface-card)',
          borderColor: 'var(--org-border-color)',
        }}
      >
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div>
            <div className="flex flex-wrap items-center gap-2">
              <span className="inline-flex items-center rounded-full bg-indigo-50 px-2.5 py-0.5 text-xs font-semibold text-indigo-700">
                IAS Administration
              </span>
              <StatusBadge
                status={canWriteAdmin ? 'ACTIVE' : 'INFO'}
                label={
                  canWriteAdmin ? 'WRITE ENABLED (Action: Admin)' : 'READ-ONLY (Action: View)'
                }
              />
            </div>
            <h2
              className="mt-2 text-lg font-semibold"
              style={{ color: 'var(--org-text-primary)' }}
            >
              {roleMeta.title}
            </h2>
            <p className="mt-0.5 text-xs" style={{ color: 'var(--org-text-muted)' }}>
              {roleMeta.subtitle}
            </p>
          </div>
        </div>
      </div>

      {/* Role-Routed Admin Workspace */}
      {(normalizedRole === 'MFE_ADMIN_BIZ' ||
        normalizedRole === 'MFE_ADMIN_GIDA' ||
        normalizedRole === 'IT_SUPPORT_RO') && (
        <InternalAdminWorkspace
          key={`${normalizedRole}:${region}`}
          role={normalizedRole}
          api={api}
          loginId={loginId}
          defaultRegion={region}
        />
      )}

      {normalizedRole === 'MFE_ADMIN_EXT' && (
        <ExtAdminView
          api={api}
          loginId={loginId}
          externalFirm={externalFirm ?? ''}
          mode={canWriteAdmin ? 'edit' : 'readonly'}
        />
      )}
          </div>
        </ToastProvider>
      </section>
    </QueryClientProvider>
  );
};
