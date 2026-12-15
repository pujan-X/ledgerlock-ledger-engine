import { AnimatePresence, motion, useReducedMotion } from 'framer-motion';
import { useCallback, useMemo, useState, type ReactNode } from 'react';
import { AlertCircle, Check, Info, X } from 'lucide-react';
import { ToastContext, type ToastItem, type ToastTone } from './toastContext';

const TONE_STYLES: Record<ToastTone, string> = {
  success:
    'border-paper-border bg-white text-paper-ink dark:border-charcoal-border dark:bg-charcoal-surface dark:text-charcoal-ink',
  error:
    'border-red-300 bg-red-50 text-red-950 dark:border-red-900 dark:bg-charcoal-surface dark:text-red-200',
  info: 'border-paper-border bg-white text-paper-ink dark:border-charcoal-border dark:bg-charcoal-surface dark:text-charcoal-ink',
};

function ToastIcon({ tone }: { tone: ToastTone }) {
  if (tone === 'success') {
    return (
      <Check
        className="mt-0.5 h-4 w-4 shrink-0 text-ledger dark:text-ledger-darkAccent"
        aria-hidden="true"
      />
    );
  }
  if (tone === 'error') {
    return (
      <AlertCircle
        className="mt-0.5 h-4 w-4 shrink-0 text-red-700 dark:text-red-400"
        aria-hidden="true"
      />
    );
  }
  return (
    <Info
      className="mt-0.5 h-4 w-4 shrink-0 text-paper-muted dark:text-charcoal-muted"
      aria-hidden="true"
    />
  );
}

export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<ToastItem[]>([]);
  const reducedMotion = useReducedMotion();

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
        className="pointer-events-none fixed bottom-4 right-4 z-50 flex w-full max-w-sm flex-col gap-2 px-4 sm:px-0"
      >
        <AnimatePresence>
          {toasts.map((item) => (
            <motion.div
              key={item.id}
              initial={reducedMotion ? undefined : { opacity: 0, y: 6 }}
              animate={reducedMotion ? undefined : { opacity: 1, y: 0 }}
              exit={reducedMotion ? undefined : { opacity: 0, y: 6 }}
              transition={{ duration: 0.16 }}
              role={item.tone === 'error' ? 'alert' : 'status'}
              className={`pointer-events-auto flex items-start gap-3 rounded-lg border p-3.5 shadow-sm ${TONE_STYLES[item.tone]}`}
            >
              <ToastIcon tone={item.tone} />
              <div className="min-w-0 flex-1">
                <p className="text-sm font-medium">{item.title}</p>
                {item.description && (
                  <p className="mt-0.5 text-xs text-paper-muted dark:text-charcoal-muted">
                    {item.description}
                  </p>
                )}
              </div>
              <button
                type="button"
                onClick={() => {
                  dismissToast(item.id);
                }}
                aria-label="Dismiss notification"
                className="inline-flex min-h-[36px] min-w-[36px] items-center justify-center rounded-md text-paper-muted hover:text-paper-ink dark:text-charcoal-muted dark:hover:text-charcoal-ink"
              >
                <X className="h-4 w-4" aria-hidden="true" />
              </button>
            </motion.div>
          ))}
        </AnimatePresence>
      </div>
    </ToastContext.Provider>
  );
}
