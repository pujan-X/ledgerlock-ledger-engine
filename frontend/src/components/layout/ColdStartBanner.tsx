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
          initial={reducedMotion ? undefined : { opacity: 0, y: -8 }}
          animate={reducedMotion ? undefined : { opacity: 1, y: 0 }}
          exit={reducedMotion ? undefined : { opacity: 0, y: -8 }}
          className="border-b border-teal-500/30 bg-teal-500/10 px-4 py-2.5 text-center text-xs font-medium text-teal-950 dark:bg-teal-950/50 dark:text-teal-200"
        >
          <div className="mx-auto flex max-w-6xl items-center justify-center gap-2">
            <Loader2 className="h-4 w-4 shrink-0 animate-spin text-teal-500" aria-hidden="true" />
            <span>Waking up the server, this can take up to a minute on the free plan...</span>
          </div>
        </motion.div>
      )}
    </AnimatePresence>
  );
}
