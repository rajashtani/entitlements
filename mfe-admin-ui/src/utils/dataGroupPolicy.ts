import type {
  DataGroupScope,
  DataGroupVisibilityPolicy,
  StaticDataType,
} from '../types/admin';

export interface DataGroupScopeMeta {
  value: DataGroupScope;
  label: string;
  shortLabel: string;
  description: string;
  allowedTypes: StaticDataType[];
}

export const DATA_GROUP_SCOPE_OPTIONS: ReadonlyArray<DataGroupScopeMeta> = [
  {
    value: 'PRODUCT_ONLY',
    label: 'Products Only',
    shortLabel: 'Products',
    description: 'Includes Products only (aligned with NAM / US-style product group model).',
    allowedTypes: ['PRODUCT'],
  },
  {
    value: 'AGENCY_DEALER_ONLY',
    label: 'Agencies & Dealers Only',
    shortLabel: 'Agencies & Dealers',
    description: 'Includes Issuing Agencies and Dealers only (aligned with EMEA / APAC / LATAM model).',
    allowedTypes: ['ISSUING_AGENCY', 'DEALER'],
  },
  {
    value: 'ALL',
    label: 'All (Products, Agencies & Dealers)',
    shortLabel: 'All Entities',
    description: 'Includes Products, Issuing Agencies, and Dealers.',
    allowedTypes: ['PRODUCT', 'ISSUING_AGENCY', 'DEALER'],
  },
];

export function getScopeMeta(scope: DataGroupScope | string | undefined): DataGroupScopeMeta {
  return (
    DATA_GROUP_SCOPE_OPTIONS.find((opt) => opt.value === scope) ??
    DATA_GROUP_SCOPE_OPTIONS[2]
  );
}

export function allowedTypesForScope(scope: DataGroupScope | string | undefined): StaticDataType[] {
  return getScopeMeta(scope).allowedTypes;
}

export function isScopeCompatibleWithPolicy(
  scope: DataGroupScope | string | undefined,
  policy: DataGroupVisibilityPolicy | null | undefined
): boolean {
  if (!policy) return true;
  const visibleSet = new Set(policy.visibleStaticDataTypes);
  return allowedTypesForScope(scope).some((t) => visibleSet.has(t));
}

export function defaultScopeForRegionFlags(
  policy: DataGroupVisibilityPolicy | null | undefined,
  region?: string | null,
  userType: 'Internal' | 'External' = 'External'
): DataGroupScope {
  if (!policy) return 'ALL';
  const normalizedRegion = (region ?? policy.region ?? 'EMEA').trim().toUpperCase();
  const entry = policy.regionMatrix?.[normalizedRegion];
  const flags = entry
    ? userType === 'External'
      ? entry.external
      : entry.internal
    : { productEnabled: policy.productEnabled, agencyDealerEnabled: policy.agencyDealerEnabled };

  let preferred: DataGroupScope = 'ALL';
  if (flags.productEnabled && !flags.agencyDealerEnabled) {
    preferred = 'PRODUCT_ONLY';
  } else if (!flags.productEnabled && flags.agencyDealerEnabled) {
    preferred = 'AGENCY_DEALER_ONLY';
  }
  if (policy.allowedCreationScopes.includes(preferred)) {
    return preferred;
  }
  return policy.defaultCreationScope ?? 'ALL';
}

export function formatVisibilitySummary(policy: DataGroupVisibilityPolicy): string {
  if (policy.productEnabled && policy.agencyDealerEnabled) {
    return 'Products, Agencies & Dealers enabled';
  }
  if (policy.productEnabled) {
    return 'Products enabled · Agencies & Dealers hidden';
  }
  if (policy.agencyDealerEnabled) {
    return 'Agencies & Dealers enabled · Products hidden';
  }
  return 'All entity assignments hidden';
}
