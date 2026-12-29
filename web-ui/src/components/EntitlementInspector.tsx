import React, { useState } from 'react';
import { CAPABILITIES } from '../capabilities/capabilities';
import { FeatureGate, useCapabilities } from '../capabilities/CapabilityContext';
import type { NavItem } from './Sidebar';

interface ApiTestResult {
  label: string;
  status: number;
  contentType: string;
  body: unknown;
}

export const EntitlementInspector: React.FC<{ activeNav: NavItem | null }> = ({ activeNav }) => {
  const { data, buildAuthHeaders } = useCapabilities();
  const [filter, setFilter] = useState<'all' | 'menu' | 'feature' | 'action'>('all');
  const [apiResult, setApiResult] = useState<ApiTestResult | null>(null);
  const [testing, setTesting] = useState(false);

  if (!data) {
    return null;
  }

  const runApiTest = async (label: string, url: string, body?: Record<string, unknown>) => {
    setTesting(true);
    try {
      const headers: Record<string, string> = {
        ...buildAuthHeaders(),
        ...(body ? { 'Content-Type': 'application/json' } : {}),
      };
      const res = await fetch(url, {
        method: 'POST',
        headers,
        body: body ? JSON.stringify(body) : undefined,
      });
      const contentType = res.headers.get('content-type') ?? 'unknown';
      const parsed = await res.json().catch(() => ({ raw: 'Non-JSON response' }));
      setApiResult({ label, status: res.status, contentType, body: parsed });
    } catch (err) {
      setApiResult({
        label,
        status: 0,
        contentType: 'error',
        body: { error: err instanceof Error ? err.message : String(err) },
      });
    } finally {
      setTesting(false);
    }
  };

  const decisions = Object.entries(data.decisions).filter(([key]) => {
    if (filter === 'all') return true;
    return key.startsWith(`ui:${filter}:`);
  });

  return (
    <div className="space-y-6">
      {/* Context Header */}
      <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div>
            <span className="text-xs font-semibold uppercase tracking-wide text-sky-700">
              EEMS &amp; MFE Entitlement Inspector
            </span>
            <h1 className="mt-1 text-xl font-semibold text-slate-900">
              {activeNav ? activeNav.label : 'Active Persona Entitlements'}
            </h1>
            <p className="mt-1 text-xs text-slate-500">
              {activeNav
                ? `Selected menu capability: ${activeNav.capability} (EEMS Module: ${activeNav.eemsModule})`
                : 'Select any enabled menu item in the sidebar or switch personas in the top right.'}
            </p>
          </div>
          <div className="flex flex-col items-end gap-1 text-xs">
            <span className="rounded-full bg-slate-100 px-3 py-1 font-mono font-medium text-slate-700">
              mappingVersion: {data.mappingVersion}
            </span>
            {data.profile.onBehalfOfFirm && (
              <span className="rounded-full bg-amber-100 px-3 py-0.5 font-medium text-amber-900">
                Acting On Behalf Of: {data.profile.onBehalfOfFirm}
              </span>
            )}
          </div>
        </div>

        {/* Live Feature Flags */}
        <div className="mt-4 flex flex-wrap gap-2">
          <FeatureGate capability={CAPABILITIES.FEATURE_MANUAL_TRADE}>
            <span className="inline-flex items-center rounded-md bg-indigo-50 px-2.5 py-1 text-xs font-semibold text-indigo-700 ring-1 ring-indigo-200">
              Feature Active: Manual Trade (Role: DEALER)
            </span>
          </FeatureGate>
          <FeatureGate capability={CAPABILITIES.FEATURE_PLACING_DEALER_PAYMENT_RESTRICTED}>
            <span className="inline-flex items-center rounded-md bg-amber-50 px-2.5 py-1 text-xs font-semibold text-amber-800 ring-1 ring-amber-200">
              Restriction Active: Placing Dealer Payment Visibility Restricted
            </span>
          </FeatureGate>
        </div>
      </div>

      {/* Live RFC 9457 & 4-Eyes Policy Tester */}
      <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
        <h2 className="text-sm font-semibold text-slate-900">
          Test Spring Security AuthorizationManager &amp; Runtime 4-Eyes (RFC 9457 ProblemDetail)
        </h2>
        <p className="mt-1 text-xs text-slate-500">
          Trigger real backend endpoints using the current persona&apos;s headers to inspect HTTP 200 or HTTP 403{' '}
          <code>application/problem+json</code> responses.
        </p>

        <div className="mt-3 flex flex-wrap gap-2">
          <button
            type="button"
            disabled={testing}
            onClick={() => runApiTest('POST /api/v1/protected/direct-issuance', '/api/v1/protected/direct-issuance')}
            className="rounded-lg bg-slate-900 px-3 py-1.5 text-xs font-medium text-white hover:bg-slate-800 disabled:opacity-50"
          >
            Test Direct Issuance Endpoint
          </button>
          <button
            type="button"
            disabled={testing}
            onClick={() => runApiTest('POST /api/v1/protected/admin-action', '/api/v1/protected/admin-action')}
            className="rounded-lg bg-slate-900 px-3 py-1.5 text-xs font-medium text-white hover:bg-slate-800 disabled:opacity-50"
          >
            Test Admin Write Endpoint
          </button>
          <button
            type="button"
            disabled={testing}
            onClick={() =>
              runApiTest('4-Eyes Check_L1 on PAY-2026-0002 (maker=ops_supervisor)', '/api/v1/policy/evaluate-4eyes', {
                recordId: 'PAY-2026-0002',
                module: 'Payments',
                action: 'Check_L1',
              })
            }
            className="rounded-lg bg-rose-700 px-3 py-1.5 text-xs font-medium text-white hover:bg-rose-800 disabled:opacity-50"
          >
            Test 4-Eyes Self-Approval (PAY-2026-0002)
          </button>
          <button
            type="button"
            disabled={testing}
            onClick={() =>
              runApiTest('4-Eyes Check_L1 on TRD-EPIM-9001 (maker=SYSTEM_EPIM)', '/api/v1/policy/evaluate-4eyes', {
                recordId: 'TRD-EPIM-9001',
                module: 'Trade_Settlement_Mgmt',
                action: 'Check_L1',
              })
            }
            className="rounded-lg bg-emerald-700 px-3 py-1.5 text-xs font-medium text-white hover:bg-emerald-800 disabled:opacity-50"
          >
            Test SYSTEM_EPIM Affirmation (TRD-EPIM-9001)
          </button>
        </div>

        {apiResult && (
          <div className="mt-4 rounded-lg border border-slate-200 bg-slate-950 p-4 text-xs text-slate-100">
            <div className="mb-2 flex flex-wrap items-center justify-between gap-2 border-b border-slate-800 pb-2">
              <span className="font-mono font-semibold text-sky-300">{apiResult.label}</span>
              <div className="flex items-center gap-2">
                <span className="font-mono text-slate-400">{apiResult.contentType}</span>
                <span
                  className={`rounded px-2 py-0.5 font-mono font-bold ${
                    apiResult.status >= 200 && apiResult.status < 300
                      ? 'bg-emerald-500/20 text-emerald-300'
                      : 'bg-rose-500/20 text-rose-300'
                  }`}
                >
                  HTTP {apiResult.status}
                </span>
              </div>
            </div>
            <pre className="overflow-x-auto font-mono text-[11px] leading-relaxed">
              {JSON.stringify(apiResult.body, null, 2)}
            </pre>
          </div>
        )}
      </div>

      {/* Raw EEMS + Enriched MFE side-by-side */}
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
        <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
          <h2 className="text-sm font-semibold text-slate-900">Raw EEMS Payload (Layer 1 — Coarse-Grained)</h2>
          <pre className="mt-3 max-h-80 overflow-auto rounded-lg bg-slate-950 p-3 font-mono text-[11px] text-emerald-300">
            {JSON.stringify(data.eems, null, 2)}
          </pre>
        </div>

        <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
          <h2 className="text-sm font-semibold text-slate-900">Enriched MFE Context (Layer 2 — Fine-Grained DB)</h2>
          <pre className="mt-3 max-h-80 overflow-auto rounded-lg bg-slate-950 p-3 font-mono text-[11px] text-sky-300">
            {JSON.stringify(data.mfe, null, 2)}
          </pre>
        </div>
      </div>

      {/* Evaluated Decision Table */}
      <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <h2 className="text-sm font-semibold text-slate-900">
            Evaluated Capability Decisions ({decisions.length})
          </h2>
          <div className="flex gap-1">
            {(['all', 'menu', 'feature', 'action'] as const).map((tab) => (
              <button
                key={tab}
                type="button"
                onClick={() => setFilter(tab)}
                className={`rounded-md px-2.5 py-1 text-xs font-medium capitalize ${
                  filter === tab
                    ? 'bg-sky-700 text-white'
                    : 'bg-slate-100 text-slate-700 hover:bg-slate-200'
                }`}
              >
                {tab}
              </button>
            ))}
          </div>
        </div>

        <div className="mt-3 max-h-96 overflow-auto rounded-lg border border-slate-200">
          <table className="min-w-full divide-y divide-slate-200 text-left text-xs">
            <thead className="sticky top-0 bg-slate-50 text-slate-600">
              <tr>
                <th className="px-3 py-2 font-semibold">Capability</th>
                <th className="px-3 py-2 font-semibold">Decision</th>
                <th className="px-3 py-2 font-semibold">Missing</th>
                <th className="px-3 py-2 font-semibold">Reason</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100 bg-white">
              {decisions.map(([key, decision]) => (
                <tr key={key} className="hover:bg-slate-50/70">
                  <td className="whitespace-nowrap px-3 py-2 font-mono text-[11px] font-medium text-slate-800">
                    {key}
                  </td>
                  <td className="whitespace-nowrap px-3 py-2">
                    <span
                      className={`inline-flex rounded-full px-2 py-0.5 text-[10px] font-semibold ${
                        decision.allowed
                          ? 'bg-emerald-50 text-emerald-700 ring-1 ring-emerald-600/20'
                          : 'bg-rose-50 text-rose-700 ring-1 ring-rose-600/20'
                      }`}
                    >
                      {decision.allowed ? 'ALLOWED' : 'DENIED'}
                    </span>
                  </td>
                  <td className="px-3 py-2 font-mono text-[11px] text-slate-500">
                    {decision.missing.length > 0 ? decision.missing.join(', ') : '—'}
                  </td>
                  <td className="px-3 py-2 text-slate-600">{decision.reason}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
};
