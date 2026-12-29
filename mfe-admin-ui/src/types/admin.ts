export type StaticDataType = 'PRODUCT' | 'DEALER' | 'ISSUING_AGENCY';

export interface StaticDataItem {
  id: string;
  code: string;
  name: string;
  region: string;
  active: boolean;
  attributes: Record<string, unknown>;
}

export interface EntitlementDefinition {
  entitlementId: string;
  workflowId: string;
  workflowCode: string;
  workflowName: string;
  code: string;
  action: string | null;
  description: string;
  active: boolean;
}

export interface EntitlementCatalogResponse {
  entitlements: EntitlementDefinition[];
  eemsGroupDelegableActions: Record<string, string[]>;
}

export interface UserSearchResult {
  loginId: string;
  firstName: string;
  lastName: string;
  email: string;
  userType: 'Internal' | 'External' | string;
  functionalUnit: string | null;
  externalFirm: string | null;
  firmName?: string | null;
  region: string;
  role: string | null;
  eemsGroups: string[];
  isDisabled: boolean;
  currentEntitlements: string[];
  pendingEntitlements: string[];
  pendingRemovals?: string[];
}

export interface FirmSummary {
  firmId: string;
  name: string;
  firmName: string;
  region: string;
  eemsGroup: string;
  makerCheckerEnabled: boolean;
  active: boolean;
  updatedBy: string;
  updatedAt: string | null;
}

export interface DataGroupItem {
  id: string;
  staticDataType: StaticDataType;
  staticDataId: string;
  code: string;
  name: string;
  region: string | null;
}

export interface DataGroupItemInput {
  staticDataType: StaticDataType;
  staticDataId: string;
}

export interface DataGroupUpsertRequest {
  groupCode?: string;
  name: string;
  region: string;
  groupType: string;
  isReusable: boolean;
  targetFirmId?: string | null;
  allowsDirectIssuance: boolean;
  placingDealerRestricted: boolean;
  items: DataGroupItemInput[];
}

export interface PendingDraftSummary {
  draftId: string;
  version: number;
  name: string;
  groupType: string;
  staticDataType?: StaticDataType | null;
  isReusable: boolean;
  targetFirmId: string | null;
  allowsDirectIssuance: boolean;
  placingDealerRestricted: boolean;
  makerId: string;
  items: DataGroupItem[];
}

export interface DataGroup {
  id: string;
  groupCode: string;
  version: number;
  parentGroupId: string | null;
  name: string;
  region: string;
  groupType: string;
  staticDataType?: StaticDataType | null;
  isReusable: boolean;
  targetFirmId: string | null;
  allowsDirectIssuance: boolean;
  placingDealerRestricted: boolean;
  status: 'ACTIVE' | 'PENDING_APPROVAL' | 'SUPERSEDED' | string;
  isActive: boolean;
  makerId: string;
  checkerId: string | null;
  items: DataGroupItem[];
  hasPendingEdit: boolean;
  pendingDraft: PendingDraftSummary | null;
}

export interface FirmEntitlementsResponse {
  firmId: string;
  firmName: string;
  region: string;
  eemsGroup: string;
  makerCheckerEnabled: boolean;
  eemsCeilingCodes: string[];
  activeEntitlements: string[];
  pendingAdditions: string[];
  pendingRemovals: string[];
  pendingMakerId: string | null;
}

export interface UserEntitlementsResponse {
  userId: string;
  firstName: string;
  lastName: string;
  email: string;
  userType: string;
  externalFirm: string | null;
  region: string;
  role: string | null;
  isDisabled: boolean;
  makerCheckerRequired: boolean;
  assignableCodes: string[];
  activeEntitlements: string[];
  pendingEntitlements: string[];
  pendingRemovals?: string[];
  pendingMakerId: string | null;
  eemsGroups: string[];
  eemsEntitlements: Record<string, string[]>;
}

export interface DataGroupAssignmentRequest {
  targetType: 'FIRM' | 'USER';
  userId?: string | null;
  externalFirm?: string | null;
  dataGroupId: string;
  subsetItemIds?: string[];
}

export interface DataGroupAssignment {
  id: string;
  targetType: 'FIRM' | 'USER' | string;
  userId: string | null;
  externalFirm: string | null;
  dataGroupId: string;
  dataGroupName: string;
  region: string;
  subsetItemIds: string[];
  status: 'ACTIVE' | 'PENDING_APPROVAL' | string;
  makerId: string;
  checkerId: string | null;
}

export interface DisableUserResponse {
  userId: string;
  externalFirm: string;
  isDisabled: boolean;
  disabledBy: string;
  disabledAt: string;
}

export interface DataGroupSnapshot {
  id: string;
  version: number;
  name: string;
  region: string;
  groupType: string;
  staticDataType?: StaticDataType | null;
  isReusable: boolean;
  targetFirmId: string | null;
  allowsDirectIssuance: boolean;
  placingDealerRestricted: boolean;
  items: DataGroupItem[];
}

export interface DataGroupDiff {
  activeVersion: DataGroupSnapshot | null;
  proposedVersion: DataGroupSnapshot;
  addedItems: DataGroupItem[];
  removedItems: DataGroupItem[];
  unchangedItems: DataGroupItem[];
}

export interface EntitlementSetDiff {
  currentActiveCodes: string[];
  proposedAddCodes: string[];
  proposedRemoveCodes: string[];
}

export interface PendingApprovalItem {
  recordId: string;
  entityType: 'DATA_GROUP' | 'DATA_GROUP_ASSIGNMENT' | 'FIRM_CEILING' | 'USER_ENTITLEMENT' | string;
  title: string;
  summary: string;
  region: string | null;
  targetFirm: string | null;
  targetUserId: string | null;
  status: string;
  makerId: string;
  selfApprovalBlocked: boolean;
  dataGroupDiff: DataGroupDiff | null;
  entitlementDiff: EntitlementSetDiff | null;
  assignmentDetail: DataGroupAssignment | null;
}

export interface ApprovalActionResponse {
  recordId: string;
  entityType: string;
  action: string;
  newStatus: string;
  actorId: string;
}

export interface DualListOption {
  id: string;
  label: string;
  sublabel?: string;
  badge?: string;
  metaType?: string;
}
