import React from 'react';
import { CAPABILITIES } from '../capabilities/capabilities';
import { FeatureGate, useCapabilities } from '../capabilities/CapabilityContext';

export interface NavItem {
  id: string;
  label: string;
  capability: string;
  eemsModule: string;
  group: 'Work Queue' | 'Issuance & Asset Servicing' | 'Administration';
}

export const Sidebar: React.FC<{
  collapsed: boolean;
  activeNavId: string;
  onSelect: (item: NavItem) => void;
}> = ({ collapsed, activeNavId, onSelect }) => {
  const { data } = useCapabilities();
  const isExternal = String(data?.eems.headers.UserType ?? '').toLowerCase() === 'external';

  const navItems: NavItem[] = [
    {
      id: 'dashboard',
      label: 'Dashboard / Work Queue',
      capability: CAPABILITIES.MENU_DASHBOARD,
      eemsModule: 'Dashboards',
      group: 'Work Queue',
    },
    {
      id: 'issuance-programs',
      label: '1. Programs & Issuance',
      capability: CAPABILITIES.MENU_ISSUANCE_PROGRAMS,
      eemsModule: 'Issuance_Mgmt',
      group: 'Issuance & Asset Servicing',
    },
    {
      id: 'issuance-direct',
      label: '2. Direct Issuance (ISIN/CUSIP)',
      capability: CAPABILITIES.MENU_ISSUANCE_DIRECT,
      eemsModule: 'Issuance_Mgmt',
      group: 'Issuance & Asset Servicing',
    },
    {
      id: 'trade-settlement',
      label: '3. Trade & Settlement',
      capability: CAPABILITIES.MENU_TRADE_SETTLEMENT,
      eemsModule: 'Trade_Settlement_Mgmt',
      group: 'Issuance & Asset Servicing',
    },
    {
      id: 'payments',
      label: '4. Payments & Rates',
      capability: CAPABILITIES.MENU_PAYMENTS,
      eemsModule: 'Payments',
      group: 'Issuance & Asset Servicing',
    },
    {
      id: 'corporate-actions',
      label: '5. Corporate Actions',
      capability: CAPABILITIES.MENU_CORPORATE_ACTIONS,
      eemsModule: 'Corporate_Actions',
      group: 'Issuance & Asset Servicing',
    },
    {
      id: 'ledger',
      label: isExternal ? '6. Balances & Positions' : '6. Ledger',
      capability: CAPABILITIES.MENU_LEDGER,
      eemsModule: 'Ledger',
      group: 'Issuance & Asset Servicing',
    },
    {
      id: 'reconciliation',
      label: '6b. Reconciliation',
      capability: CAPABILITIES.MENU_RECONCILIATION,
      eemsModule: 'Reconciliation',
      group: 'Issuance & Asset Servicing',
    },
    {
      id: 'reports',
      label: '7. Reports & Documents',
      capability: CAPABILITIES.MENU_REPORTS,
      eemsModule: 'Reports',
      group: 'Issuance & Asset Servicing',
    },
    {
      id: 'admin',
      label: 'User & Role Management',
      capability: CAPABILITIES.MENU_ADMIN,
      eemsModule: 'MFE_Admin',
      group: 'Administration',
    },
  ];

  if (collapsed) {
    return null;
  }

  const groups: NavItem['group'][] = [
    'Work Queue',
    'Issuance & Asset Servicing',
    'Administration',
  ];

  return (
    <aside
      className="w-64 shrink-0 border-r border-slate-200 p-4"
      style={{ backgroundColor: 'var(--org-sidebar-bg, #ffffff)' }}
    >
      <nav className="space-y-5" aria-label="IAS Portal Navigation">
        {groups.map((groupName) => {
          const items = navItems.filter((item) => item.group === groupName);
          return (
            <div key={groupName}>
              <div className="mb-1.5 px-2 text-[11px] font-semibold uppercase tracking-wider text-slate-400">
                {groupName}
              </div>
              <ul className="space-y-1">
                {items.map((item) => (
                  <FeatureGate key={item.id} capability={item.capability}>
                    <li>
                      <button
                        type="button"
                        onClick={() => onSelect(item)}
                        className={`flex w-full items-center justify-between rounded-lg px-3 py-2 text-left text-sm transition ${
                          activeNavId === item.id
                            ? 'bg-sky-50 font-semibold text-sky-900 ring-1 ring-sky-200'
                            : 'text-slate-700 hover:bg-slate-100'
                        }`}
                      >
                        <span className="truncate">{item.label}</span>
                      </button>
                    </li>
                  </FeatureGate>
                ))}
              </ul>
            </div>
          );
        })}
      </nav>

      <div className="mt-6 rounded-lg border border-slate-200 bg-slate-50 p-3 text-[11px] text-slate-500">
        <div className="font-semibold text-slate-700">Phase 1 Feature Flags</div>
        <p className="mt-1">
          <code className="text-[10px]">Corporate_Actions</code> &amp;{' '}
          <code className="text-[10px]">Reconciliation</code> are gated OFF in compiled Kotlin policy.
        </p>
      </div>
    </aside>
  );
};
