import React from 'react';
import type { DualListOption, StaticDataType } from '../types/admin';
import { DualListBuilder } from './DualListBuilder';

export interface DataGroupEntityMeta {
  staticDataType: StaticDataType;
  tabLabel: string;
  pluralLabel: string;
  singularLabel: string;
}

export const DATA_GROUP_ENTITIES: ReadonlyArray<DataGroupEntityMeta> = [
  {
    staticDataType: 'PRODUCT',
    tabLabel: 'Products',
    pluralLabel: 'Products',
    singularLabel: 'Product',
  },
  {
    staticDataType: 'ISSUING_AGENCY',
    tabLabel: 'Agencies',
    pluralLabel: 'Issuing Agencies',
    singularLabel: 'Agency',
  },
  {
    staticDataType: 'DEALER',
    tabLabel: 'Dealers',
    pluralLabel: 'Dealers',
    singularLabel: 'Dealer',
  },
];

export function getEntityMeta(type: StaticDataType): DataGroupEntityMeta {
  return DATA_GROUP_ENTITIES.find((e) => e.staticDataType === type) ?? DATA_GROUP_ENTITIES[0];
}

export interface DataGroupEntityTabProps {
  entityType: StaticDataType;
  options: DualListOption[];
  selectedIds: string[];
  baselineIds?: string[];
  readOnly?: boolean;
  title?: string;
  availableLabel?: string;
  assignedLabel?: string;
  emptyAvailableText?: string;
  emptyAssignedText?: string;
  helperText?: React.ReactNode;
  onChange: (nextSelectedIds: string[]) => void;
}

/**
 * Reusable independent tab panel for searching and editing a single Data Group entity
 * (Products, Issuing Agencies, or Dealers). Shared by Biz Admin Data Group authoring
 * and Client Admin user item assignment.
 */
export const DataGroupEntityTab: React.FC<DataGroupEntityTabProps> = ({
  entityType,
  options,
  selectedIds,
  baselineIds,
  readOnly = false,
  title,
  availableLabel,
  assignedLabel,
  emptyAvailableText,
  emptyAssignedText,
  helperText,
  onChange,
}) => {
  const meta = getEntityMeta(entityType);

  return (
    <div
      role="tabpanel"
      id={`panel-entity-${entityType}`}
      aria-labelledby={`tab-entity-${entityType}`}
      data-testid={`data-group-entity-tab-${entityType}`}
      className="space-y-3"
    >
      {helperText && <div className="text-xs text-slate-600">{helperText}</div>}

      <DualListBuilder
        title={title ?? `${readOnly ? 'Inspect' : 'Assign'} ${meta.pluralLabel}`}
        availableLabel={availableLabel ?? `Available ${meta.pluralLabel}`}
        assignedLabel={assignedLabel ?? `Assigned ${meta.pluralLabel}`}
        options={options}
        selectedIds={selectedIds}
        baselineIds={baselineIds}
        readOnly={readOnly}
        emptyAvailableText={
          emptyAvailableText ?? `All available ${meta.pluralLabel.toLowerCase()} are assigned`
        }
        emptyAssignedText={
          emptyAssignedText ?? `No ${meta.pluralLabel.toLowerCase()} assigned`
        }
        onChange={onChange}
      />
    </div>
  );
};
