/**
 * Canonical IAS Phase 1 capability keys aligned with entitlement-mappings-kotlin/capabilities.json.
 */
export const CAPABILITIES = {
  MENU_DASHBOARD: 'ui:menu:dashboard',
  MENU_ISSUANCE_PROGRAMS: 'ui:menu:issuance:programs',
  MENU_ISSUANCE_DIRECT: 'ui:menu:issuance:direct',
  MENU_TRADE_SETTLEMENT: 'ui:menu:trade-settlement',
  MENU_PAYMENTS: 'ui:menu:payments',
  MENU_CORPORATE_ACTIONS: 'ui:menu:corporate-actions',
  MENU_LEDGER: 'ui:menu:ledger',
  MENU_RECONCILIATION: 'ui:menu:reconciliation',
  MENU_REPORTS: 'ui:menu:reports',
  MENU_ADMIN: 'ui:menu:admin',

  FEATURE_MANUAL_TRADE: 'ui:feature:manual-trade',
  FEATURE_PLACING_DEALER_PAYMENT_RESTRICTED: 'ui:feature:placing-dealer-payment-restricted',
} as const;

export interface UserProfile {
  loginId: string;
  location: string;
  applicationId: string;
  onBehalfOfFirm: string | null;
}

export interface EemsPayload {
  headers: Record<string, unknown>;
  entitlements: Record<string, string[]>;
}

export interface MfeContext {
  dataGroups: string[];
  elevatedActions: Record<string, string[]>;
}

export interface Decision {
  allowed: boolean;
  missing: string[];
  reason: string;
  mappingVersion: string;
}

export interface CapabilitiesResponse {
  profile: UserProfile;
  eems: EemsPayload;
  mfe: MfeContext;
  decisions: Record<string, Decision>;
  mappingVersion: string;
  userDisabled: boolean;
}

export type StaticDataType = 'PRODUCT' | 'DEALER' | 'ISSUING_AGENCY';
export type DataGroupScope = 'PRODUCT_ONLY' | 'AGENCY_DEALER_ONLY' | 'ALL';

export interface VisibilityFlagSet {
  productEnabled: boolean;
  agencyDealerEnabled: boolean;
}

export interface RegionalFlagMatrixEntry {
  internal: VisibilityFlagSet;
  external: VisibilityFlagSet;
}

export interface DataGroupVisibilityPolicy {
  region: string;
  userType: string;
  legalEntityCode: string | null;
  regionSource: string;
  productEnabled: boolean;
  agencyDealerEnabled: boolean;
  visibleStaticDataTypes: StaticDataType[];
  scopeToggleEnabled: boolean;
  allowedCreationScopes: DataGroupScope[];
  defaultCreationScope: DataGroupScope;
  regionMatrix: Record<string, RegionalFlagMatrixEntry>;
}

export interface PersonaSummary {
  loginId: string;
  label: string;
  userType: string;
  unitOrFirm: string;
  role: string | null;
}
