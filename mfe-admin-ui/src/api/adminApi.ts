import type {
  ApprovalActionResponse,
  DataGroup,
  DataGroupAssignment,
  DataGroupAssignmentRequest,
  DataGroupUpsertRequest,
  DataGroupVisibilityPolicy,
  DisableUserResponse,
  EntitlementCatalogResponse,
  ExternalUserChangesRequest,
  ExternalUserChangesResponse,
  FirmEntitlementsResponse,
  FirmSummary,
  PendingApprovalItem,
  StaticDataItem,
  StaticDataType,
  UserEntitlementsResponse,
  UserSearchResult,
} from '../types/admin';

export class AdminApiError extends Error {
  readonly status: number;
  readonly errorCode?: string;
  readonly rule?: string;

  constructor(message: string, status: number, errorCode?: string, rule?: string) {
    super(message);
    this.name = 'AdminApiError';
    this.status = status;
    this.errorCode = errorCode;
    this.rule = rule;
  }
}

export interface AdminClientConfig {
  loginId: string;
  region?: string;
  authHeaders?: Record<string, string>;
  apiBaseUrl?: string;
}

export function createAdminApiClient(config: AdminClientConfig) {
  const baseUrl = (config.apiBaseUrl ?? '').replace(/\/$/, '');

  const buildHeaders = (hasJsonBody: boolean): Record<string, string> => {
    const base: Record<string, string> = {
      ...(config.authHeaders ?? {}),
    };
    if (hasJsonBody) {
      base['Content-Type'] = 'application/json';
    }
    return base;
  };

  async function request<T>(path: string, init?: RequestInit): Promise<T> {
    const hasBody = Boolean(init?.body);
    const res = await fetch(`${baseUrl}${path}`, {
      ...init,
      headers: {
        ...buildHeaders(hasBody),
        ...((init?.headers as Record<string, string> | undefined) ?? {}),
      },
    });

    if (!res.ok) {
      let detail = `Request failed (HTTP ${res.status})`;
      let errorCode: string | undefined;
      let rule: string | undefined;
      try {
        const rawText = (await res.text()).trim();
        if (rawText) {
          try {
            const errJson = JSON.parse(rawText) as Record<string, unknown>;
            if (typeof errJson.reason === 'string' && errJson.reason) {
              detail = errJson.reason;
            } else if (typeof errJson.detail === 'string' && errJson.detail) {
              detail = errJson.detail;
            } else if (typeof errJson.message === 'string' && errJson.message) {
              detail = errJson.message;
            } else if (typeof errJson.error === 'string' && errJson.error) {
              detail = `${errJson.error} (HTTP ${res.status})`;
            } else if (typeof errJson.title === 'string' && errJson.title) {
              detail = errJson.title;
            }
            if (Array.isArray(errJson.missing) && errJson.missing.length > 0) {
              const missingList = errJson.missing.map(String).join(', ');
              detail = `${detail} [Missing: ${missingList}]`;
            }
            if (typeof errJson.errorCode === 'string') errorCode = errJson.errorCode;
            if (typeof errJson.rule === 'string') rule = errJson.rule;
          } catch {
            // Plain-text error body (e.g., "Invalid CORS request" from Spring CorsFilter)
            const snippet = rawText.replace(/\s+/g, ' ').slice(0, 200);
            detail = `Request failed (HTTP ${res.status}): ${snippet}`;
          }
        }
      } catch {
        // Ignore unreadable body
      }
      throw new AdminApiError(detail, res.status, errorCode, rule);
    }

    if (res.status === 204) {
      return undefined as T;
    }
    return (await res.json()) as T;
  }

  return {
    getStaticData(type: StaticDataType, region?: string): Promise<StaticDataItem[]> {
      const qs = region ? `?region=${encodeURIComponent(region)}` : '';
      return request<StaticDataItem[]>(`/api/v1/static-data/${encodeURIComponent(type)}${qs}`);
    },

    getEntitlementCatalog(): Promise<EntitlementCatalogResponse> {
      return request<EntitlementCatalogResponse>('/api/v1/entitlement-definitions');
    },

    searchUsers(query: string, userType?: string): Promise<UserSearchResult[]> {
      const params = new URLSearchParams({ q: query });
      if (userType) params.set('userType', userType);
      return request<UserSearchResult[]>(`/api/v1/users/search?${params.toString()}`);
    },

    searchFirms(query: string): Promise<FirmSummary[]> {
      const params = new URLSearchParams({ q: query });
      return request<FirmSummary[]>(`/api/v1/firms/search?${params.toString()}`);
    },

    listFirms(): Promise<FirmSummary[]> {
      return request<FirmSummary[]>('/api/v1/firms');
    },

    listFirmUsers(firmId: string): Promise<UserSearchResult[]> {
      return request<UserSearchResult[]>(`/api/v1/firms/${encodeURIComponent(firmId)}/users`);
    },

    getDataGroupVisibilityPolicy(params?: {
      firmId?: string;
      userId?: string;
      region?: string;
      userType?: string;
    }): Promise<DataGroupVisibilityPolicy> {
      const qsParams = new URLSearchParams();
      if (params?.firmId) qsParams.set('firmId', params.firmId);
      if (params?.userId) qsParams.set('userId', params.userId);
      if (params?.region) qsParams.set('region', params.region);
      if (params?.userType) qsParams.set('userType', params.userType);
      const qs = qsParams.toString() ? `?${qsParams.toString()}` : '';
      return request<DataGroupVisibilityPolicy>(`/api/v1/data-groups/visibility-policy${qs}`);
    },

    listDataGroups(
      staticDataType?: StaticDataType,
      query?: string
    ): Promise<DataGroup[]> {
      const params = new URLSearchParams();
      if (staticDataType) params.set('staticDataType', staticDataType);
      if (query !== undefined) params.set('q', query);
      const qs = params.toString() ? `?${params.toString()}` : '';
      return request<DataGroup[]>(`/api/v1/data-groups${qs}`);
    },

    createDataGroup(payload: DataGroupUpsertRequest): Promise<DataGroup> {
      return request<DataGroup>('/api/v1/data-groups', {
        method: 'POST',
        body: JSON.stringify(payload),
      });
    },

    updateDataGroup(id: string, payload: DataGroupUpsertRequest): Promise<DataGroup> {
      return request<DataGroup>(`/api/v1/data-groups/${encodeURIComponent(id)}`, {
        method: 'PUT',
        body: JSON.stringify(payload),
      });
    },

    deleteDataGroup(id: string): Promise<void> {
      return request<void>(`/api/v1/data-groups/${encodeURIComponent(id)}`, {
        method: 'DELETE',
      });
    },

    deactivateDataGroup(id: string): Promise<DataGroup> {
      return request<DataGroup>(`/api/v1/data-groups/${encodeURIComponent(id)}/deactivate`, {
        method: 'POST',
      });
    },

    getFirmSettings(firmId: string): Promise<FirmSummary> {
      return request<FirmSummary>(`/api/v1/firms/${encodeURIComponent(firmId)}/settings`);
    },

    updateFirmSettings(firmId: string, makerCheckerEnabled: boolean): Promise<FirmSummary> {
      return request<FirmSummary>(`/api/v1/firms/${encodeURIComponent(firmId)}/settings`, {
        method: 'PUT',
        body: JSON.stringify({ makerCheckerEnabled }),
      });
    },

    getFirmEntitlements(firmId: string): Promise<FirmEntitlementsResponse> {
      return request<FirmEntitlementsResponse>(`/api/v1/firms/${encodeURIComponent(firmId)}/entitlements`);
    },

    updateFirmEntitlements(firmId: string, entitlementCodes: string[]): Promise<FirmEntitlementsResponse> {
      return request<FirmEntitlementsResponse>(`/api/v1/firms/${encodeURIComponent(firmId)}/entitlements`, {
        method: 'PUT',
        body: JSON.stringify({ entitlementCodes }),
      });
    },

    getUserEntitlements(userId: string): Promise<UserEntitlementsResponse> {
      return request<UserEntitlementsResponse>(`/api/v1/users/${encodeURIComponent(userId)}/entitlements`);
    },

    updateUserEntitlements(userId: string, entitlementCodes: string[]): Promise<UserEntitlementsResponse> {
      return request<UserEntitlementsResponse>(`/api/v1/users/${encodeURIComponent(userId)}/entitlements`, {
        method: 'PUT',
        body: JSON.stringify({ entitlementCodes }),
      });
    },

    submitExternalUserChanges(
      userId: string,
      payload: ExternalUserChangesRequest
    ): Promise<ExternalUserChangesResponse> {
      return request<ExternalUserChangesResponse>(
        `/api/v1/users/${encodeURIComponent(userId)}/ext-changes`,
        {
          method: 'PUT',
          body: JSON.stringify(payload),
        }
      );
    },

    listAssignments(filters?: { firmId?: string; userId?: string }): Promise<DataGroupAssignment[]> {
      const params = new URLSearchParams();
      if (filters?.firmId) params.set('firmId', filters.firmId);
      if (filters?.userId) params.set('userId', filters.userId);
      const qs = params.toString() ? `?${params.toString()}` : '';
      return request<DataGroupAssignment[]>(`/api/v1/assignments/data-groups${qs}`);
    },

    assignDataGroup(payload: DataGroupAssignmentRequest): Promise<DataGroupAssignment> {
      return request<DataGroupAssignment>('/api/v1/assignments/data-groups', {
        method: 'POST',
        body: JSON.stringify(payload),
      });
    },

    disableUser(userId: string): Promise<DisableUserResponse> {
      return request<DisableUserResponse>(`/api/v1/users/${encodeURIComponent(userId)}/disable`, {
        method: 'POST',
      });
    },

    listPendingApprovals(): Promise<PendingApprovalItem[]> {
      return request<PendingApprovalItem[]>('/api/v1/approvals/pending');
    },

    approveRecord(recordId: string): Promise<ApprovalActionResponse> {
      return request<ApprovalActionResponse>(`/api/v1/approvals/${encodeURIComponent(recordId)}/approve`, {
        method: 'POST',
      });
    },

    rejectRecord(recordId: string): Promise<ApprovalActionResponse> {
      return request<ApprovalActionResponse>(`/api/v1/approvals/${encodeURIComponent(recordId)}/reject`, {
        method: 'POST',
      });
    },
  };
}

export type AdminApiClient = ReturnType<typeof createAdminApiClient>;
