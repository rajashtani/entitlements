import React, { createContext, useCallback, useContext, useEffect, useState } from 'react';
import type { CapabilitiesResponse, Decision, PersonaSummary } from './capabilities';

interface CapabilityContextValue {
  data: CapabilitiesResponse | null;
  personas: PersonaSummary[];
  activeLoginId: string;
  onBehalfOfFirm: string;
  loading: boolean;
  error: string | null;
  setActiveLoginId: (loginId: string) => void;
  setOnBehalfOfFirm: (firm: string) => void;
  refresh: () => Promise<void>;
  isAllowed: (capability: string) => boolean;
  getDecision: (capability: string) => Decision | undefined;
  buildAuthHeaders: () => Record<string, string>;
}

const CapabilityContext = createContext<CapabilityContextValue | null>(null);

function inferDefaultLocation(loginId: string): string {
  const lower = loginId.toLowerCase();
  if (lower.endsWith('_nam') || lower.includes('_nam_')) {
    return 'NAM';
  }
  if (lower.endsWith('_apac') || lower.includes('_apac_')) {
    return 'APAC';
  }
  if (lower.endsWith('_latam') || lower.includes('_latam_')) {
    return 'LATAM';
  }
  return 'EMEA';
}

export const CapabilityProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const [personas, setPersonas] = useState<PersonaSummary[]>([]);
  const [activeLoginId, setActiveLoginIdState] = useState<string>('issuer_emea_baseline');
  const [onBehalfOfFirm, setOnBehalfOfFirm] = useState<string>('');
  const [data, setData] = useState<CapabilitiesResponse | null>(null);
  const [loading, setLoading] = useState<boolean>(true);
  const [error, setError] = useState<string | null>(null);

  const resolvedLocation =
    data && data.profile.loginId === activeLoginId && data.eems.headers.Region
      ? String(data.eems.headers.Region)
      : inferDefaultLocation(activeLoginId);

  const buildAuthHeaders = useCallback((): Record<string, string> => {
    const headers: Record<string, string> = {
      'X-User-LoginId': activeLoginId,
      'X-User-Location': resolvedLocation,
      'X-App-Name': 'IAS',
    };
    if (onBehalfOfFirm.trim()) {
      headers['X-On-Behalf-Of-Firm'] = onBehalfOfFirm.trim();
    }
    return headers;
  }, [activeLoginId, onBehalfOfFirm, resolvedLocation]);

  useEffect(() => {
    fetch('/api/v1/dev/personas')
      .then((res) => (res.ok ? res.json() : []))
      .then((list: PersonaSummary[]) => setPersonas(list))
      .catch(() => setPersonas([]));
  }, []);

  const refresh = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await fetch('/api/v1/me/capabilities', {
        headers: buildAuthHeaders(),
      });
      if (!res.ok) {
        throw new Error(`Failed to fetch capabilities (HTTP ${res.status})`);
      }
      const json: CapabilitiesResponse = await res.json();
      setData(json);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to contact api-service');
    } finally {
      setLoading(false);
    }
  }, [buildAuthHeaders]);

  useEffect(() => {
    void refresh();
  }, [refresh]);

  const setActiveLoginId = useCallback((loginId: string) => {
    setActiveLoginIdState(loginId);
    setOnBehalfOfFirm('');
  }, []);

  const isAllowed = useCallback(
    (capability: string): boolean => data?.decisions[capability]?.allowed ?? false,
    [data]
  );

  const getDecision = useCallback(
    (capability: string): Decision | undefined => data?.decisions[capability],
    [data]
  );

  return (
    <CapabilityContext.Provider
      value={{
        data,
        personas,
        activeLoginId,
        onBehalfOfFirm,
        loading,
        error,
        setActiveLoginId,
        setOnBehalfOfFirm,
        refresh,
        isAllowed,
        getDecision,
        buildAuthHeaders,
      }}
    >
      {children}
    </CapabilityContext.Provider>
  );
};

export function useCapabilities(): CapabilityContextValue {
  const ctx = useContext(CapabilityContext);
  if (!ctx) {
    throw new Error('useCapabilities must be used inside CapabilityProvider');
  }
  return ctx;
}

export const FeatureGate: React.FC<{
  capability: string;
  fallback?: React.ReactNode;
  children: React.ReactNode;
}> = ({ capability, fallback = null, children }) => {
  const { isAllowed } = useCapabilities();
  return isAllowed(capability) ? <>{children}</> : <>{fallback}</>;
};
