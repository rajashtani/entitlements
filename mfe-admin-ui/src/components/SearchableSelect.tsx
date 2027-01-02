import React, { useEffect, useId, useMemo, useRef, useState } from 'react';

export interface SearchableSelectOption {
  value: string;
  label: string;
  sublabel?: string;
  badge?: string;
  searchText?: string;
}

export interface SearchableSelectProps {
  id?: string;
  options: SearchableSelectOption[];
  value: string;
  onChange: (nextValue: string) => void;
  placeholder?: string;
  searchPlaceholder?: string;
  emptyText?: string;
  disabled?: boolean;
  ariaLabel?: string;
  testId?: string;
}

/**
 * Lightweight, zero-dependency searchable combobox for large option lists (100+ items).
 * Supports multi-field client-side filtering, keyboard navigation, clear action,
 * and structured two-line option rows.
 */
export const SearchableSelect: React.FC<SearchableSelectProps> = ({
  id,
  options,
  value,
  onChange,
  placeholder = 'Select an option...',
  searchPlaceholder = 'Search...',
  emptyText = 'No matching options found',
  disabled = false,
  ariaLabel,
  testId,
}) => {
  const generatedId = useId();
  const listboxId = `${id ?? generatedId}-listbox`;

  const [isOpen, setIsOpen] = useState(false);
  const [search, setSearch] = useState('');
  const [highlightedIdx, setHighlightedIdx] = useState(0);

  const containerRef = useRef<HTMLDivElement | null>(null);
  const searchInputRef = useRef<HTMLInputElement | null>(null);
  const listRef = useRef<HTMLDivElement | null>(null);

  const selectedOption = useMemo(
    () => options.find((opt) => opt.value === value) ?? null,
    [options, value]
  );

  const filteredOptions = useMemo(() => {
    const q = search.trim().toLowerCase();
    if (!q) return options;
    return options.filter((opt) => {
      if (opt.searchText) {
        return opt.searchText.toLowerCase().includes(q);
      }
      return (
        opt.label.toLowerCase().includes(q) ||
        opt.value.toLowerCase().includes(q) ||
        (opt.sublabel?.toLowerCase().includes(q) ?? false) ||
        (opt.badge?.toLowerCase().includes(q) ?? false)
      );
    });
  }, [options, search]);

  // Reset highlight when filter results change
  useEffect(() => {
    if (!isOpen) return;
    const selectedIdx = filteredOptions.findIndex((opt) => opt.value === value);
    setHighlightedIdx(selectedIdx >= 0 ? selectedIdx : 0);
  }, [isOpen, filteredOptions, value]);

  // Focus search input when opening
  useEffect(() => {
    if (isOpen) {
      requestAnimationFrame(() => {
        searchInputRef.current?.focus();
      });
    } else {
      setSearch('');
    }
  }, [isOpen]);

  // Close on outside click
  useEffect(() => {
    if (!isOpen) return;
    const handleClickOutside = (e: MouseEvent) => {
      if (containerRef.current && !containerRef.current.contains(e.target as Node)) {
        setIsOpen(false);
      }
    };
    document.addEventListener('mousedown', handleClickOutside);
    return () => document.removeEventListener('mousedown', handleClickOutside);
  }, [isOpen]);

  // Scroll highlighted option into view
  useEffect(() => {
    if (!isOpen || !listRef.current) return;
    const activeEl = listRef.current.querySelector<HTMLElement>(
      `[data-option-index="${highlightedIdx}"]`
    );
    activeEl?.scrollIntoView({ block: 'nearest' });
  }, [isOpen, highlightedIdx]);

  const handleSelect = (nextValue: string) => {
    onChange(nextValue);
    setIsOpen(false);
  };

  const handleClear = (e: React.MouseEvent) => {
    e.stopPropagation();
    if (disabled) return;
    onChange('');
  };

  const handleKeyDown = (e: React.KeyboardEvent) => {
    if (disabled) return;

    if (!isOpen) {
      if (e.key === 'ArrowDown' || e.key === 'Enter' || e.key === ' ') {
        e.preventDefault();
        setIsOpen(true);
      }
      return;
    }

    if (e.key === 'Escape') {
      e.preventDefault();
      setIsOpen(false);
    } else if (e.key === 'ArrowDown') {
      e.preventDefault();
      setHighlightedIdx((prev) =>
        filteredOptions.length === 0 ? 0 : (prev + 1) % filteredOptions.length
      );
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      setHighlightedIdx((prev) =>
        filteredOptions.length === 0
          ? 0
          : (prev - 1 + filteredOptions.length) % filteredOptions.length
      );
    } else if (e.key === 'Enter') {
      e.preventDefault();
      const target = filteredOptions[highlightedIdx];
      if (target) {
        handleSelect(target.value);
      }
    }
  };

  return (
    <div ref={containerRef} className="relative" data-testid={testId}>
      <button
        id={id}
        type="button"
        role="combobox"
        aria-expanded={isOpen}
        aria-haspopup="listbox"
        aria-controls={listboxId}
        aria-label={ariaLabel}
        disabled={disabled}
        onClick={() => !disabled && setIsOpen((prev) => !prev)}
        onKeyDown={handleKeyDown}
        className={`flex w-full items-center justify-between gap-2 rounded-lg border px-3 py-2 text-left text-xs transition focus:outline-none ${
          disabled
            ? 'cursor-not-allowed border-slate-300 bg-slate-100 text-slate-700'
            : isOpen
              ? 'border-indigo-500 bg-white text-slate-900 ring-2 ring-indigo-500/20'
              : 'border-slate-300 bg-white text-slate-900 hover:border-slate-400'
        }`}
      >
        <span className="flex min-w-0 flex-1 items-center gap-2">
          {selectedOption ? (
            <>
              <span className="truncate font-medium text-slate-900">
                {selectedOption.label}
              </span>
              {selectedOption.badge && (
                <span className="shrink-0 rounded bg-indigo-50 px-1.5 py-0.5 text-[10px] font-semibold text-indigo-700">
                  {selectedOption.badge}
                </span>
              )}
              {selectedOption.sublabel && (
                <span className="hidden truncate text-[11px] text-slate-500 sm:inline">
                  {selectedOption.sublabel}
                </span>
              )}
            </>
          ) : (
            <span className="truncate text-slate-400">{placeholder}</span>
          )}
        </span>

        <span className="flex shrink-0 items-center gap-1.5">
          {selectedOption && !disabled && (
            <span
              role="button"
              tabIndex={-1}
              aria-label="Clear selection"
              title="Clear selection"
              onClick={handleClear}
              className="inline-flex h-4 w-4 items-center justify-center rounded-full text-slate-400 transition hover:bg-slate-200 hover:text-slate-700"
            >
              &times;
            </span>
          )}
          <span
            aria-hidden="true"
            className={`text-[10px] text-slate-400 transition-transform ${
              isOpen ? 'rotate-180' : ''
            }`}
          >
            &#9662;
          </span>
        </span>
      </button>

      {isOpen && !disabled && (
        <div
          className="absolute left-0 right-0 z-30 mt-1 overflow-hidden rounded-lg border border-slate-200 bg-white shadow-lg"
          data-testid={testId ? `${testId}-popover` : undefined}
        >
          <div className="border-b border-slate-200 bg-slate-50/70 p-2">
            <input
              ref={searchInputRef}
              type="text"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              onKeyDown={handleKeyDown}
              placeholder={searchPlaceholder}
              aria-label={searchPlaceholder}
              className="w-full rounded-md border border-slate-300 bg-white px-2.5 py-1.5 text-xs text-slate-900 placeholder-slate-400 focus:border-indigo-500 focus:outline-none"
            />
            <div className="mt-1 flex items-center justify-between px-0.5 text-[10px] text-slate-500">
              <span>
                {search.trim()
                  ? `Showing ${filteredOptions.length} of ${options.length}`
                  : `${options.length} available`}
              </span>
              {search && (
                <button
                  type="button"
                  onClick={() => setSearch('')}
                  className="font-semibold text-indigo-600 hover:text-indigo-800"
                >
                  Clear filter
                </button>
              )}
            </div>
          </div>

          <div
            ref={listRef}
            id={listboxId}
            role="listbox"
            className="max-h-60 overflow-y-auto divide-y divide-slate-100 p-1"
          >
            {filteredOptions.length === 0 ? (
              <div className="px-3 py-6 text-center text-xs text-slate-400">
                {emptyText}
              </div>
            ) : (
              filteredOptions.map((opt, idx) => {
                const isSelected = opt.value === value;
                const isHighlighted = idx === highlightedIdx;
                return (
                  <button
                    key={opt.value}
                    type="button"
                    role="option"
                    aria-selected={isSelected}
                    data-option-index={idx}
                    onMouseEnter={() => setHighlightedIdx(idx)}
                    onClick={() => handleSelect(opt.value)}
                    className={`flex w-full items-center justify-between gap-2 rounded-md px-2.5 py-2 text-left text-xs transition ${
                      isSelected
                        ? 'bg-indigo-50 text-indigo-950'
                        : isHighlighted
                          ? 'bg-slate-100 text-slate-900'
                          : 'text-slate-700 hover:bg-slate-50'
                    }`}
                  >
                    <div className="min-w-0 flex-1">
                      <div className="flex items-center gap-1.5">
                        <span className="truncate font-semibold">{opt.label}</span>
                        {opt.badge && (
                          <span className="shrink-0 rounded bg-slate-100 px-1.5 py-0.5 text-[10px] font-semibold text-slate-600">
                            {opt.badge}
                          </span>
                        )}
                      </div>
                      {opt.sublabel && (
                        <div className="truncate text-[11px] text-slate-500">
                          {opt.sublabel}
                        </div>
                      )}
                    </div>
                    {isSelected && (
                      <span
                        aria-hidden="true"
                        className="shrink-0 text-xs font-bold text-indigo-600"
                      >
                        &#10003;
                      </span>
                    )}
                  </button>
                );
              })
            )}
          </div>
        </div>
      )}
    </div>
  );
};
