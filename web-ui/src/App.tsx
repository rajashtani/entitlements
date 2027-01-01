import React, { Suspense, useEffect, useState } from 'react';
import { CapabilityProvider, useCapabilities } from './capabilities/CapabilityContext';
import { TopBar } from './components/TopBar';
import { Sidebar, type NavItem } from './components/Sidebar';
import { EntitlementInspector } from './components/EntitlementInspector';
import { MfeErrorBoundary } from './components/MfeErrorBoundary';

const MfeAdminRoot = React.lazy(() =>
  import('mfeAdmin/MfeAdminRoot').then((mod) => ({ default: mod.MfeAdminRoot }))
);

const PortalShell: React.FC = () => {
  const { data, loading, error, isAllowed } = useCapabilities();
  const [sidebarCollapsed, setSidebarCollapsed] = useState(false);
  const [activeNav, setActiveNav] = useState<NavItem | null>(null);

  // Reset selected menu item if persona switch revokes it
  useEffect(() => {
    if (activeNav && !isAllowed(activeNav.capability)) {
      setActiveNav(null);
    }
  }, [activeNav, data, isAllowed]);

  const headers = data?.eems.headers ?? {};
  const isAdminView = activeNav?.id === 'admin';

  return (
    <div className="flex min-h-screen flex-col" style={{ backgroundColor: 'var(--org-surface-bg, #f8fafc)' }}>
      <TopBar onToggleSidebar={() => setSidebarCollapsed((c) => !c)} />

      <div className="flex flex-1">
        <Sidebar
          collapsed={sidebarCollapsed}
          activeNavId={activeNav?.id ?? ''}
          onSelect={setActiveNav}
        />

        <main className="flex-1 overflow-auto p-6">
          {loading && !data && (
            <div className="rounded-xl border border-slate-200 bg-white p-8 text-center text-sm text-slate-500">
              Loading EEMS &amp; MFE capabilities from api-service...
            </div>
          )}

          {error && (
            <div className="mb-4 rounded-xl border border-rose-200 bg-rose-50 p-4 text-sm text-rose-800">
              <strong>API Connection Error:</strong> {error}. Make sure{' '}
              <code className="rounded bg-rose-100 px-1">./gradlew :api-service:bootRun</code> is running on port 8080.
            </div>
          )}

          {data && isAdminView ? (
            <MfeErrorBoundary resetKey={data.profile.loginId}>
              <Suspense
                fallback={
                  <div className="rounded-xl border border-slate-200 bg-white p-8 text-center text-sm text-slate-500">
                    Loading Admin MFE...
                  </div>
                }
              >
                <MfeAdminRoot
                  loginId={data.profile.loginId}
                  userType={headers.UserType ? String(headers.UserType) : undefined}
                  functionalUnit={headers.FunctionalUnit ? String(headers.FunctionalUnit) : undefined}
                  externalFirm={headers.ExternalFirm ? String(headers.ExternalFirm) : undefined}
                  role={headers.Role ? String(headers.Role) : undefined}
                  region={headers.Region ? String(headers.Region) : data.profile.location}
                  groups={Array.isArray(headers.Groups) ? headers.Groups.map(String) : []}
                  decisions={data.decisions}
                  authHeaders={{
                    'X-User-LoginId': data.profile.loginId,
                    'X-User-Location': headers.Region ? String(headers.Region) : data.profile.location,
                    'X-App-Name': 'IAS',
                  }}
                />
              </Suspense>
            </MfeErrorBoundary>
          ) : (
            <EntitlementInspector activeNav={activeNav} />
          )}
        </main>
      </div>
    </div>
  );
};

export const App: React.FC = () => (
  <CapabilityProvider>
    <PortalShell />
  </CapabilityProvider>
);

export default App;
