import { useCallback, useMemo, useState, type ReactNode } from 'react';
import { AlertCircle, CheckCircle2, Info, X } from 'lucide-react';
import { ToastContext, type ToastItem, type ToastTone } from './toastContext';

const TONE_STYLES: Record<ToastTone, string> = {
  success:
    'border-emerald-500/40 bg-emerald-50 text-emerald-950 dark:bg-emerald-950/90 dark:text-emerald-100',
  error: 'border-rose-500/40 bg-rose-50 text-rose-950 dark:bg-rose-950/90 dark:text-rose-100',
  info: 'border-teal-500/40 bg-white text-slate-900 dark:bg-slate-900/95 dark:text-slate-100',
};

function ToastIcon({ tone }: { tone: ToastTone }) {
  if (tone === 'success') {
    return <CheckCircle2 className="h-5 w-5 shrink-0 text-emerald-500" aria-hidden="true" />;
  }
  if (tone === 'error') {
    return <AlertCircle className="h-5 w-5 shrink-0 text-rose-500" aria-hidden="true" />;
  }
  return <Info className="h-5 w-5 shrink-0 text-teal-500" aria-hidden="true" />;
}

export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<ToastItem[]>([]);

  const dismissToast = useCallback((id: string) => {
    setToasts((prev) => prev.filter((item) => item.id !== id));
  }, []);

  const pushToast = useCallback(
    (toast: Omit<ToastItem, 'id'>) => {
      const id =
        typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
          ? crypto.randomUUID()
          : String(Date.now());
      setToasts((prev) => [...prev.slice(-3), { ...toast, id }]);
      window.setTimeout(() => {
        dismissToast(id);
      }, 5000);
    },
    [dismissToast],
  );

  const value = useMemo(() => ({ pushToast, dismissToast }), [pushToast, dismissToast]);

  return (
    <ToastContext.Provider value={value}>
      {children}
      <div
        aria-live="polite"
        aria-atomic="true"
        className="pointer-events-none fixed bottom-4 right-4 z-50 flex w-full max-w-sm flex-col gap-2.5 px-4 sm:px-0"
      >
        {toasts.map((item) => (
          <div
            key={item.id}
            role={item.tone === 'error' ? 'alert' : 'status'}
            className={`pointer-events-auto flex items-start gap-3 rounded-2xl border p-4 shadow-xl backdrop-blur-md ${TONE_STYLES[item.tone]}`}
          >
            <ToastIcon tone={item.tone} />
            <div className="min-w-0 flex-1">
              <p className="text-sm font-semibold">{item.title}</p>
              {item.description && <p className="mt-0.5 text-xs opacity-90">{item.description}</p>}
            </div>
            <button
              type="button"
              onClick={() => {
                dismissToast(item.id);
              }}
              aria-label="Dismiss notification"
              className="inline-flex min-h-[36px] min-w-[36px] items-center justify-center rounded-lg opacity-75 hover:opacity-100"
            >
              <X className="h-4 w-4" aria-hidden="true" />
            </button>
          </div>
        ))}
      </div>
    </ToastContext.Provider>
  );
}
