import React, { useEffect } from 'react';

export interface ModalShellProps {
  isOpen: boolean;
  onClose: () => void;
  title: React.ReactNode;
  subtitle?: React.ReactNode;
  badges?: React.ReactNode;
  footer?: React.ReactNode;
  maxWidthClass?: string;
  zIndexClass?: string;
  testId?: string;
  closeOnBackdropClick?: boolean;
  closeOnEscape?: boolean;
  onSubmit?: React.FormEventHandler<HTMLFormElement>;
  children: React.ReactNode;
}

/**
 * Reusable state-driven modal wrapper matching the mfe-admin-ui theme tokens.
 * Supports optional form wrapping, Escape/backdrop dismissal, sticky header/footer,
 * and a scrollable body area.
 */
export const ModalShell: React.FC<ModalShellProps> = ({
  isOpen,
  onClose,
  title,
  subtitle,
  badges,
  footer,
  maxWidthClass = 'max-w-4xl',
  zIndexClass = 'z-40',
  testId,
  closeOnBackdropClick = true,
  closeOnEscape = true,
  onSubmit,
  children,
}) => {
  useEffect(() => {
    if (!isOpen || !closeOnEscape) return;
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        onClose();
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [isOpen, closeOnEscape, onClose]);

  if (!isOpen) return null;

  const panelClassName = `flex max-h-[92vh] w-full ${maxWidthClass} flex-col overflow-hidden rounded-xl border shadow-xl`;
  const panelStyle: React.CSSProperties = {
    backgroundColor: 'var(--org-surface-card)',
    borderColor: 'var(--org-border-color)',
  };

  const innerContent = (
    <>
      <div
        className="flex items-start justify-between gap-4 border-b px-6 py-4"
        style={{ borderColor: 'var(--org-border-color)' }}
      >
        <div className="min-w-0">
          {badges && <div className="mb-1.5 flex flex-wrap items-center gap-2">{badges}</div>}
          <h3 className="text-base font-semibold text-slate-900">{title}</h3>
          {subtitle && <p className="mt-0.5 text-xs text-slate-500">{subtitle}</p>}
        </div>
        <button
          type="button"
          onClick={onClose}
          className="shrink-0 rounded-lg px-2.5 py-1 text-xs font-semibold text-slate-500 hover:bg-slate-100 hover:text-slate-800"
        >
          Close
        </button>
      </div>

      <div className="flex-1 space-y-5 overflow-y-auto p-6">{children}</div>

      {footer && (
        <div
          className="flex flex-wrap items-center justify-between gap-3 border-t px-6 py-4"
          style={{
            backgroundColor: 'var(--org-surface-subtle)',
            borderColor: 'var(--org-border-color)',
          }}
        >
          {footer}
        </div>
      )}
    </>
  );

  return (
    <div
      className={`fixed inset-0 ${zIndexClass} flex items-center justify-center bg-slate-900/50 p-4`}
      role="dialog"
      aria-modal="true"
      data-testid={testId}
      onClick={closeOnBackdropClick ? onClose : undefined}
    >
      {onSubmit ? (
        <form
          onSubmit={onSubmit}
          onClick={(e) => e.stopPropagation()}
          className={panelClassName}
          style={panelStyle}
        >
          {innerContent}
        </form>
      ) : (
        <div
          onClick={(e) => e.stopPropagation()}
          className={panelClassName}
          style={panelStyle}
        >
          {innerContent}
        </div>
      )}
    </div>
  );
};
