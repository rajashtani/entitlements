import React, { useState } from 'react';
import ReactDOM from 'react-dom/client';
import '../src/index.css';
import { MfeAdminRoot, type MfeAdminProps } from '../src/MfeAdminRoot';

const STANDALONE_PERSONAS: Array<{ label: string; props: MfeAdminProps }> = [
  {
    label: 'mfe_admin_biz — Business Admin Maker (EMEA)',
    props: {
      loginId: 'mfe_admin_biz',
      userType: 'Internal',
      functionalUnit: 'OPERATIONS',
      role: 'MFE_ADMIN_BIZ',
      region: 'EMEA',
      groups: ['mfe_admin_biz'],
    },
  },
  {
    label: 'mfe_admin_biz_checker — Business Admin Checker (EMEA)',
    props: {
      loginId: 'mfe_admin_biz_checker',
      userType: 'Internal',
      functionalUnit: 'OPERATIONS',
      role: 'MFE_ADMIN_BIZ',
      region: 'EMEA',
      groups: ['mfe_admin_biz'],
    },
  },
  {
    label: 'mfe_admin_biz_nam — Business Admin Maker (NAM)',
    props: {
      loginId: 'mfe_admin_biz_nam',
      userType: 'Internal',
      functionalUnit: 'OPERATIONS',
      role: 'MFE_ADMIN_BIZ',
      region: 'NAM',
      groups: ['mfe_admin_biz'],
    },
  },
  {
    label: 'mfe_admin_gida — GIDA Admin Maker',
    props: {
      loginId: 'mfe_admin_gida',
      userType: 'Internal',
      functionalUnit: 'GIDA',
      role: 'MFE_ADMIN_GIDA',
      region: 'EMEA',
      groups: ['mfe_admin_gida'],
    },
  },
  {
    label: 'mfe_admin_gida_checker — GIDA Admin Checker',
    props: {
      loginId: 'mfe_admin_gida_checker',
      userType: 'Internal',
      functionalUnit: 'GIDA',
      role: 'MFE_ADMIN_GIDA',
      region: 'NAM',
      groups: ['mfe_admin_gida'],
    },
  },
  {
    label: 'mfe_admin_ext — External Admin Maker (Global_Issuer_PLC, 4-Eyes ON)',
    props: {
      loginId: 'mfe_admin_ext',
      userType: 'External',
      externalFirm: 'Global_Issuer_PLC',
      role: 'MFE_ADMIN_EXT',
      region: 'EMEA',
      groups: ['mfe_admin_ext'],
    },
  },
  {
    label: 'mfe_admin_ext_checker — External Admin Checker (Global_Issuer_PLC, 4-Eyes ON)',
    props: {
      loginId: 'mfe_admin_ext_checker',
      userType: 'External',
      externalFirm: 'Global_Issuer_PLC',
      role: 'MFE_ADMIN_EXT',
      region: 'EMEA',
      groups: ['mfe_admin_ext'],
    },
  },
  {
    label: 'mfe_admin_ext_apex — External Admin (Apex_Dealer_Bank, 4-Eyes OFF)',
    props: {
      loginId: 'mfe_admin_ext_apex',
      userType: 'External',
      externalFirm: 'Apex_Dealer_Bank',
      role: 'MFE_ADMIN_EXT',
      region: 'EMEA',
      groups: ['mfe_admin_ext'],
    },
  },
  {
    label: 'it_support_ro — IT Support (Read-Only)',
    props: {
      loginId: 'it_support_ro',
      userType: 'Internal',
      functionalUnit: 'IT_SUPPORT',
      role: 'IT_SUPPORT_RO',
      region: 'EMEA',
      groups: ['it_support_ro'],
    },
  },
];

const StandaloneHarness: React.FC = () => {
  const [selectedIdx, setSelectedIdx] = useState(0);
  const current = STANDALONE_PERSONAS[selectedIdx];
  const isReadOnly = current.props.role === 'IT_SUPPORT_RO';

  return (
    <div
      className="min-h-screen p-6"
      style={{ backgroundColor: 'var(--org-surface-bg)' }}
    >
      <div className="mx-auto max-w-7xl space-y-5">
        <div
          className="flex flex-wrap items-center justify-between gap-3 rounded-xl border px-4 py-3 shadow-xs"
          style={{
            backgroundColor: 'var(--org-surface-card)',
            borderColor: 'var(--org-border-color)',
          }}
        >
          <span className="text-xs font-semibold text-slate-700">
            Standalone MFE Dev Harness (Port 5174 &rarr; Proxy :8080)
          </span>
          <div className="flex items-center gap-2">
            <label className="text-xs font-medium text-slate-600">Active Persona:</label>
            <select
              value={selectedIdx}
              onChange={(e) => setSelectedIdx(Number(e.target.value))}
              className="rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-xs font-semibold text-slate-900"
            >
              {STANDALONE_PERSONAS.map((p, idx) => (
                <option key={p.props.loginId} value={idx}>
                  {p.label}
                </option>
              ))}
            </select>
          </div>
        </div>

        <MfeAdminRoot
          {...current.props}
          authHeaders={{
            'X-User-LoginId': current.props.loginId,
            'X-User-Location': current.props.region ?? 'EMEA',
            'X-App-Name': 'IAS',
          }}
          decisions={{
            'ui:action:admin:view': {
              allowed: true,
              missing: [],
              reason: 'Allowed: ui:action:admin:view',
            },
            'ui:action:admin:admin': {
              allowed: !isReadOnly,
              missing: isReadOnly ? ['eems:role:MFE_ADMIN'] : [],
              reason: isReadOnly ? 'IT_SUPPORT_RO is read-only' : 'Allowed: ui:action:admin:admin',
            },
          }}
        />
      </div>
    </div>
  );
};

ReactDOM.createRoot(document.getElementById('root')!).render(
  <React.StrictMode>
    <StandaloneHarness />
  </React.StrictMode>
);
