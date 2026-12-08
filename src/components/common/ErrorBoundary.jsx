import React from 'react';
import enTranslations from '../../locales/en.json';
import taTranslations from '../../locales/ta.json';

/**
 * ErrorBoundary Component
 * Catches unhandled client-side render exceptions in child components.
 * Prevents full-screen React crashes, preserves navigation, and provides an accessible retry mechanism.
 */
export class ErrorBoundary extends React.Component {
  constructor(props) {
    super(props);
    this.state = { hasError: false, error: null, errorRefId: null, componentStack: null };
  }

  static getDerivedStateFromError(error) {
    return { hasError: true, error };
  }

  componentDidCatch(error, errorInfo) {
    const errorRefId = `CF-UI-${Date.now().toString(36).toUpperCase()}`;
    const componentStack = errorInfo?.componentStack || null;
    this.setState({ errorRefId, componentStack });
    console.error(`[CivicFix ErrorBoundary] [${errorRefId}] Caught UI rendering exception:`, error, errorInfo);
  }

  handleReload = () => {
    window.location.reload();
  };

  handleReset = () => {
    if (this.props.onReset) {
      this.props.onReset();
      this.setState({ hasError: false, error: null, errorRefId: null, componentStack: null });
    } else {
      this.setState({ hasError: false, error: null, errorRefId: null, componentStack: null });
      window.location.href = '/';
    }
  };

  render() {
    if (this.state.hasError) {
      if (this.props.fallback) {
        return typeof this.props.fallback === 'function'
          ? this.props.fallback({ error: this.state.error, reset: this.handleReset })
          : this.props.fallback;
      }

      let isTamil = false;
      try {
        isTamil = typeof window !== 'undefined' && window.localStorage.getItem('civicfix_language') === 'ta';
      } catch {
        isTamil = false;
      }
      const copy = (isTamil ? taTranslations : enTranslations).errorBoundary || enTranslations.errorBoundary;

      const isDev = (typeof import.meta !== 'undefined' && import.meta.env?.DEV) ||
        (typeof process !== 'undefined' && process.env?.NODE_ENV === 'development');
      const refId = this.state.errorRefId || 'CF-UI-ERR';

      // Scoped mode for embedded widgets/panels
      if (this.props.scoped) {
        return (
          <div
            role="alert"
            aria-live="assertive"
            className="p-4 rounded-xl bg-surface-container-low border border-error/20 text-on-surface my-2"
          >
            <div className="flex items-start gap-3">
              <span className="material-symbols-outlined text-error text-xl shrink-0 mt-0.5">warning</span>
              <div className="flex-1 min-w-0">
                <h3 className="font-semibold text-sm text-on-surface">
                  {this.props.title || copy?.scopedTitle || 'Component Error'}
                </h3>
                <p className="text-xs text-on-surface-variant mt-1">
                  {copy?.scopedDesc || 'An error occurred loading this component. Other features remain unaffected.'}
                </p>
                <p className="text-[11px] font-mono text-tertiary mt-1">
                  Reference ID: {refId}
                </p>
                {isDev && this.state.error?.message && (
                  <p className="text-[11px] font-mono text-error mt-1 break-words">
                    {this.state.error.message}
                  </p>
                )}
                <div className="mt-2.5 flex items-center gap-2">
                  <button
                    type="button"
                    onClick={this.handleReset}
                    className="px-3 py-1 text-xs rounded-lg bg-primary text-on-primary font-medium hover:bg-primary/90 transition-all"
                  >
                    {copy?.retry || 'Retry'}
                  </button>
                </div>
              </div>
            </div>
          </div>
        );
      }

      return (
        <div
          role="alert"
          aria-live="assertive"
          className="min-h-screen bg-surface flex items-center justify-center p-6 text-on-surface"
        >
          <div className="max-w-md w-full bg-surface-container-lowest p-8 rounded-2xl shadow-xl border border-outline-variant/30 text-center space-y-6">
            <div className="w-16 h-16 mx-auto rounded-full bg-error-container text-on-error-container flex items-center justify-center">
              <span className="material-symbols-outlined text-3xl">warning</span>
            </div>

            <div className="space-y-2">
              <h1 className="text-2xl font-bold font-headline tracking-tight text-on-surface">
                {copy?.title || 'Something went wrong'}
              </h1>
              <p className="text-sm text-on-surface-variant leading-relaxed">
                {copy?.desc || 'An unexpected interface error occurred. Your submitted complaints and profile data are safe on the server.'}
              </p>
              <p className="text-xs font-mono text-tertiary">
                Reference ID: {refId}
              </p>
              {isDev && this.state.error?.message && (
                <div className="mt-2 p-2.5 rounded-lg bg-error-container/30 text-left text-xs font-mono text-on-error-container break-words">
                  <div>{this.state.error.message}</div>
                  {this.state.componentStack && (
                    <pre className="mt-1 text-[10px] whitespace-pre-wrap opacity-80">{this.state.componentStack}</pre>
                  )}
                </div>
              )}
            </div>

            <div className="flex flex-col sm:flex-row gap-3 justify-center pt-2">
              <button
                type="button"
                onClick={this.handleReload}
                className="px-5 py-2.5 rounded-xl bg-primary text-on-primary font-medium text-sm hover:bg-primary/90 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary focus-visible:ring-offset-2 transition-all"
              >
                {copy?.reload || 'Reload Page'}
              </button>
              <button
                type="button"
                onClick={this.handleReset}
                className="px-5 py-2.5 rounded-xl border border-outline-variant/60 text-on-surface hover:bg-surface-container-low font-medium text-sm focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary focus-visible:ring-offset-2 transition-all"
              >
                {copy?.goHome || 'Go to Home'}
              </button>
            </div>
          </div>
        </div>
      );
    }

    return this.props.children;
  }
}

export default ErrorBoundary;
