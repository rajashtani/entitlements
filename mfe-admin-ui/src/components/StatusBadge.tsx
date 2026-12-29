import React from 'react';

export type BadgeVariant =
  | 'ACTIVE'
  | 'PENDING_APPROVAL'
  | 'HAS_PENDING_EDIT'
  | 'SUPERSEDED'
  | 'DISABLED'
  | 'READ_ONLY'
  | 'INFO';

interface StatusBadgeProps {
  status: BadgeVariant | string;
  label?: string;
}

export const StatusBadge: React.FC<StatusBadgeProps> = ({ status, label }) => {
  const normalized = status.toUpperCase();
  const display = label ?? normalized.replace(/_/g, ' ');

  let styleVars: React.CSSProperties;
  switch (normalized) {
    case 'ACTIVE':
      styleVars = {
        backgroundColor: 'var(--org-status-active-bg)',
        color: 'var(--org-status-active-text)',
        borderColor: 'var(--org-status-active-border)',
      };
      break;
    case 'PENDING_APPROVAL':
      styleVars = {
        backgroundColor: 'var(--org-status-pending-bg)',
        color: 'var(--org-status-pending-text)',
        borderColor: 'var(--org-status-pending-border)',
      };
      break;
    case 'HAS_PENDING_EDIT':
    case 'INFO':
      styleVars = {
        backgroundColor: 'var(--org-status-info-bg)',
        color: 'var(--org-status-info-text)',
        borderColor: 'var(--org-status-info-border)',
      };
      break;
    case 'DISABLED':
      styleVars = {
        backgroundColor: 'var(--org-status-danger-bg)',
        color: 'var(--org-status-danger-text)',
        borderColor: 'var(--org-status-danger-border)',
      };
      break;
    default:
      styleVars = {
        backgroundColor: 'var(--org-surface-subtle)',
        color: 'var(--org-text-muted)',
        borderColor: 'var(--org-border-color)',
      };
      break;
  }

  return (
    <span
      className="inline-flex items-center rounded-full border px-2.5 py-0.5 text-xs font-semibold tracking-tight"
      style={styleVars}
    >
      {display}
    </span>
  );
};
