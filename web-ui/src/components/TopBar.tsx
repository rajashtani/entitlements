import React from 'react';
import { useCapabilities } from '../capabilities/CapabilityContext';

const CLIENT_FIRMS = [
  '',
  'Global_Issuer_PLC',
  'Apex_Dealer_Bank',
  'Nordic_Income_Fund',
  'Liberty_Capital_Corp',
  'Euro_Counsel_LLP',
];

export const TopBar: React.FC<{ onToggleSidebar: () => void }> = ({ onToggleSidebar }) => {
  const {
    data,
    personas,
    activeLoginId,
    onBehalfOfFirm,
    setActiveLoginId,
    setOnBehalfOfFirm,
  } = useCapabilities();

  const headers = data?.eems.headers ?? {};
  const userType = String(headers.UserType ?? 'Unknown');
  const functionalUnit = headers.FunctionalUnit ? String(headers.FunctionalUnit) : null;
  const externalFirm = headers.ExternalFirm ? String(headers.ExternalFirm) : null;
  const role = headers.Role ? String(headers.Role) : null;
  const region = headers.Region
    ? String(headers.Region)
    : data?.profile.location
      ? String(data.profile.location)
      : null;
  const isOperations = functionalUnit?.toUpperCase() === 'OPERATIONS';

  return (
    <header
      className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-800 px-4 py-3 text-white shadow-sm"
      style={{ backgroundColor: 'var(--org-topbar-bg, #0b2545)' }}
    >
      <div className="flex items-center gap-3">
        <button
          type="button"
          onClick={onToggleSidebar}
          className="rounded-md border border-slate-600/70 px-2.5 py-1.5 text-xs font-medium text-slate-100 hover:bg-slate-700/60"
          aria-label="Toggle navigation sidebar"
        >
          ☰
        </button>
        <div>
          <div className="flex items-center gap-2">
            <span className="text-sm font-semibold tracking-tight">IAS Portal</span>
            <span className="rounded bg-sky-500/20 px-1.5 py-0.5 text-[10px] font-semibold uppercase tracking-wide text-sky-200">
              Phase 1 Demo
            </span>
          </div>
          <div className="mt-0.5 flex flex-wrap items-center gap-1.5 text-xs text-slate-300">
            <Badge label="UserType" value={userType} />
            {functionalUnit && <Badge label="FunctionalUnit" value={functionalUnit} />}
            {externalFirm && <Badge label="ExternalFirm" value={externalFirm} />}
            {role && <Badge label="Role" value={role} />}
            {region && <Badge label="Region" value={region} />}
          </div>
        </div>
      </div>

      <div className="flex flex-wrap items-center gap-3">
        {isOperations && (
          <div className="flex items-center gap-2 rounded-md border border-amber-400/40 bg-amber-500/10 px-2.5 py-1">
            <label htmlFor="on-behalf-select" className="text-xs font-medium text-amber-200">
              On_Behalf_Of_Firm:
            </label>
            <select
              id="on-behalf-select"
              value={onBehalfOfFirm}
              onChange={(e) => setOnBehalfOfFirm(e.target.value)}
              className="rounded bg-slate-900 px-2 py-1 text-xs text-white ring-1 ring-slate-600 focus:outline-none focus:ring-sky-400"
            >
              {CLIENT_FIRMS.map((firm) => (
                <option key={firm || 'none'} value={firm}>
                  {firm || '(None — Direct OPS)'}
                </option>
              ))}
            </select>
          </div>
        )}

        <div className="flex items-center gap-2">
          <label htmlFor="persona-switcher" className="text-xs font-medium text-slate-300">
            Dev Persona:
          </label>
          <select
            id="persona-switcher"
            value={activeLoginId}
            onChange={(e) => setActiveLoginId(e.target.value)}
            className="max-w-xs rounded-md bg-slate-900 px-2.5 py-1.5 text-xs font-medium text-white ring-1 ring-slate-600 focus:outline-none focus:ring-sky-400"
          >
            {personas.length > 0 ? (
              personas.map((p) => (
                <option key={p.loginId} value={p.loginId}>
                  {p.loginId} — {p.label}
                </option>
              ))
            ) : (
              <option value={activeLoginId}>{activeLoginId}</option>
            )}
          </select>
        </div>
      </div>
    </header>
  );
};

const Badge: React.FC<{ label: string; value: string }> = ({ label, value }) => (
  <span className="inline-flex items-center gap-1 rounded bg-white/10 px-1.5 py-0.5 text-[11px]">
    <span className="text-slate-400">{label}:</span>
    <span className="font-medium text-white">{value}</span>
  </span>
);
