import React, { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react';

export interface ToastMessage {
  type: 'success' | 'error';
  text: string;
  testId?: string;
  durationMs?: number;
}

export interface FloatingToastProps {
  toast: ToastMessage | null;
  onDismiss: () => void;
  durationMs?: number;
  testId?: string;
}

interface ToastContextValue {
  showToast: (toast: ToastMessage) => void;
  dismissToast: () => void;
}

const ToastContext = createContext<ToastContextValue>({
  showToast: () => {},
  dismissToast: () => {},
});

/**
 * Access the MFE-scoped top-right floating toast from any child view or widget.
 */
export function useToast(): ToastContextValue {
  return useContext(ToastContext);
}

/**
 * Toast card with auto-dismiss and manual close button.
 * Rendered inside ToastProvider's host-agnostic zero-height sticky top-right overlay.
 */
export const FloatingToast: React.FC<FloatingToastProps> = ({
  toast,
  onDismiss,
  durationMs = 5000,
  testId,
}) => {
  const effectiveDuration = toast?.durationMs ?? durationMs;

  useEffect(() => {
    if (!toast || effectiveDuration <= 0) return;
    const timer = window.setTimeout(onDismiss, effectiveDuration);
    return () => window.clearTimeout(timer);
  }, [toast, effectiveDuration, onDismiss]);

  if (!toast) return null;

  return (
    <div
      role={toast.type === 'error' ? 'alert' : 'status'}
      data-testid={toast.testId ?? testId}
      className={`pointer-events-auto flex max-w-md items-start gap-2.5 rounded-xl border px-4 py-3 text-xs font-medium shadow-lg ${
        toast.type === 'success'
          ? 'border-emerald-200 bg-emerald-50 text-emerald-950'
          : 'border-rose-200 bg-rose-50 text-rose-950'
      }`}
    >
      <span
        aria-hidden="true"
        className={`mt-0.5 inline-flex h-4 w-4 shrink-0 items-center justify-center rounded-full text-[10px] font-bold ${
          toast.type === 'success'
            ? 'bg-emerald-600 text-white'
            : 'bg-rose-600 text-white'
        }`}
      >
        {toast.type === 'success' ? '✓' : '!'}
      </span>
      <span className="flex-1 leading-relaxed">{toast.text}</span>
      <button
        type="button"
        onClick={onDismiss}
        aria-label="Dismiss notification"
        className="shrink-0 rounded px-1 opacity-70 transition hover:bg-black/5 hover:opacity-100"
      >
        &times;
      </button>
    </div>
  );
};

/**
 * Provides a single MFE-scoped top-right floating toast anchored via a zero-height
 * sticky container so it automatically clears any host portal header without shifting layout.
 * Hosts with fixed/sticky top bars can optionally set `--org-header-height`.
 */
export const ToastProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const [toast, setToast] = useState<ToastMessage | null>(null);

  const showToast = useCallback((next: ToastMessage) => {
    setToast(next);
  }, []);

  const dismissToast = useCallback(() => {
    setToast(null);
  }, []);

  const value = useMemo(
    () => ({ showToast, dismissToast }),
    [showToast, dismissToast]
  );

  return (
    <ToastContext.Provider value={value}>
      <div
        className="pointer-events-none sticky z-[60] flex h-0 justify-end overflow-visible pr-1"
        style={{ top: 'calc(var(--org-header-height, 0px) + 0.75rem)' }}
      >
        <div className="pt-1">
          <FloatingToast toast={toast} onDismiss={dismissToast} />
        </div>
      </div>
      {children}
    </ToastContext.Provider>
  );
};
