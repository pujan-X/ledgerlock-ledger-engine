import { AnimatePresence, motion, useReducedMotion } from 'framer-motion';
import { Loader2 } from 'lucide-react';

export function ColdStartBanner({ visible }: { visible: boolean }) {
  const reducedMotion = useReducedMotion();

  return (
    <AnimatePresence>
      {visible && (
        <motion.div
          role="status"
          aria-live="polite"
          initial={reducedMotion ? undefined : { opacity: 0 }}
          animate={reducedMotion ? undefined : { opacity: 1 }}
          exit={reducedMotion ? undefined : { opacity: 0 }}
          transition={{ duration: 0.15 }}
          className="border-b border-brass/30 bg-brass-soft px-4 py-2 text-center text-xs text-ink dark:border-brass-dark/30 dark:bg-amber-950/30 dark:text-night-ink"
        >
          <div className="mx-auto flex max-w-6xl items-center justify-center gap-2">
            <Loader2
              className="h-3.5 w-3.5 shrink-0 animate-spin text-brass-ink dark:text-brass-dark"
              strokeWidth={1.5}
              aria-hidden="true"
            />
            <span>Waking up the server, this can take up to a minute on the free plan...</span>
          </div>
        </motion.div>
      )}
    </AnimatePresence>
  );
}
