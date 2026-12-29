import React from 'react';

interface MfeErrorBoundaryProps {
  children: React.ReactNode;
  resetKey?: string;
}

interface MfeErrorBoundaryState {
  hasError: boolean;
  message: string;
}

export class MfeErrorBoundary extends React.Component<
  MfeErrorBoundaryProps,
  MfeErrorBoundaryState
> {
  constructor(props: MfeErrorBoundaryProps) {
    super(props);
    this.state = { hasError: false, message: '' };
  }

  static getDerivedStateFromError(error: unknown): MfeErrorBoundaryState {
    return {
      hasError: true,
      message: error instanceof Error ? error.message : 'Unable to load remote MFE module.',
    };
  }

  componentDidUpdate(prevProps: MfeErrorBoundaryProps): void {
    if (this.state.hasError && prevProps.resetKey !== this.props.resetKey) {
      this.setState({ hasError: false, message: '' });
    }
  }

  render(): React.ReactNode {
    if (this.state.hasError) {
      return (
        <div
          className="rounded-xl border border-rose-200 bg-rose-50 p-6 text-sm text-rose-900"
          data-testid="mfe-load-error"
        >
          <div className="font-semibold">Failed to load Admin MFE</div>
          <p className="mt-1 text-xs text-rose-800">{this.state.message}</p>
          <button
            type="button"
            onClick={() => this.setState({ hasError: false, message: '' })}
            className="mt-3 rounded-lg border border-rose-300 bg-white px-3 py-1.5 text-xs font-medium text-rose-900 hover:bg-rose-100"
          >
            Retry
          </button>
        </div>
      );
    }

    return this.props.children;
  }
}
