import React from 'react';

export interface UnsavedChangesBannerProps {
  message: React.ReactNode;
  confirmLabel: string;
  onStay: () => void;
  onConfirm: () => void;
  testId?: string;
}

export const UnsavedChangesBanner: React.FC<UnsavedChangesBannerProps> = ({
  message,
  confirmLabel,
  onStay,
  onConfirm,
  testId,
}) => (
  <div
    role="alert"
    data-testid={testId}
    className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-amber-300 bg-amber-50 px-4 py-3 text-xs text-amber-950 shadow-xs"
  >
    <span>{message}</span>
    <div className="flex items-center gap-2">
      <button
        type="button"
        onClick={onStay}
        className="rounded-lg border border-amber-300 bg-white px-3 py-1.5 font-semibold text-amber-900 hover:bg-amber-100"
      >
        Stay
      </button>
      <button
        type="button"
        onClick={onConfirm}
        className="rounded-lg bg-amber-700 px-3 py-1.5 font-semibold text-white hover:bg-amber-800"
      >
        {confirmLabel}
      </button>
    </div>
  </div>
);
