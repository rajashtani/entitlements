import React, { useEffect } from 'react';

export interface ToastMessage {
  type: 'success' | 'error';
  text: string;
}

export interface FloatingToastProps {
  toast: ToastMessage | null;
  onDismiss: () => void;
  durationMs?: number;
  testId?: string;
}

/**
 * Bottom-right floating toast notification with auto-dismiss and manual close.
 * Prevents layout shift for panel/modal-closing actions (delete, deactivate, approve, reject).
 */
export const FloatingToast: React.FC<FloatingToastProps> = ({
  toast,
  onDismiss,
  durationMs = 5000,
  testId,
}) => {
  useEffect(() => {
    if (!toast || durationMs <= 0) return;
    const timer = window.setTimeout(onDismiss, durationMs);
    return () => window.clearTimeout(timer);
  }, [toast, durationMs, onDismiss]);

  if (!toast) return null;

  return (
    <div
      role={toast.type === 'error' ? 'alert' : 'status'}
      data-testid={testId}
      className={`fixed bottom-5 right-5 z-50 flex max-w-md items-start gap-2.5 rounded-xl border px-4 py-3 text-xs font-medium shadow-lg ${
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
