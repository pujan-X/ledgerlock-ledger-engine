import { motion, useReducedMotion } from 'framer-motion';
import { ArrowRight, CheckCircle2, Lock } from 'lucide-react';
import { useEffect, useState } from 'react';

export function DoubleEntryVisual() {
  const reducedMotion = useReducedMotion();
  const [phase, setPhase] = useState(0);

  useEffect(() => {
    if (reducedMotion) {
      setPhase(2);
      return;
    }
    const interval = window.setInterval(() => {
      setPhase((prev) => (prev + 1) % 3);
    }, 2200);
    return () => {
      window.clearInterval(interval);
    };
  }, [reducedMotion]);

  const entriesVisible = reducedMotion || phase >= 1;
  const balancedLit = reducedMotion || phase >= 2;

  return (
    <div
      className="relative overflow-hidden rounded-3xl border border-slate-200/90 bg-white/95 p-6 shadow-xl backdrop-blur-md dark:border-slate-800 dark:bg-surface-dark/90 dark:shadow-glow"
      aria-label="Animated double-entry ledger illustration showing 500.00 INR leaving Wallet A and entering Wallet B with matching ledger lines"
    >
      <div className="mb-5 flex items-center justify-between">
        <span className="inline-flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wider text-emerald-600 dark:text-emerald-400">
          <Lock className="h-3.5 w-3.5" aria-hidden="true" />
          Live Double-Entry Flow
        </span>
        <motion.div
          animate={balancedLit ? { scale: 1, opacity: 1 } : { scale: 0.96, opacity: 0.55 }}
          transition={{ duration: 0.35 }}
          className={`inline-flex items-center gap-1.5 rounded-full border px-3 py-1 text-xs font-semibold ${
            balancedLit
              ? 'border-emerald-500/40 bg-emerald-500/15 text-emerald-700 dark:text-emerald-300'
              : 'border-slate-300 bg-slate-100 text-slate-600 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-400'
          }`}
        >
          <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" />
          <span>Balanced: 500.00 = 500.00</span>
        </motion.div>
      </div>

      {/* Wallets row */}
      <div className="grid grid-cols-1 items-center gap-3 sm:grid-cols-[1fr_auto_1fr]">
        <div className="rounded-2xl border border-slate-200 bg-slate-50 p-4 dark:border-slate-800 dark:bg-slate-900/70">
          <p className="text-xs font-medium text-slate-500 dark:text-slate-400">
            Wallet A (Sender)
          </p>
          <p className="mt-1 font-mono text-lg font-semibold text-slate-900 dark:text-slate-100">
            ₹1,500.00
          </p>
          <p className="mt-0.5 font-mono text-xs font-medium text-rose-600 dark:text-rose-400">
            - ₹500.00 out
          </p>
        </div>

        <div className="flex items-center justify-center py-1">
          <motion.div
            animate={reducedMotion ? undefined : { x: [0, 6, 0] }}
            transition={{ repeat: Infinity, duration: 1.8, ease: 'easeInOut' }}
            className="flex items-center gap-1.5 rounded-full border border-emerald-500/30 bg-emerald-500/10 px-3 py-1.5 text-xs font-semibold text-emerald-700 dark:text-emerald-300"
          >
            <span className="font-mono">₹500.00</span>
            <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
          </motion.div>
        </div>

        <div className="rounded-2xl border border-slate-200 bg-slate-50 p-4 dark:border-slate-800 dark:bg-slate-900/70">
          <p className="text-xs font-medium text-slate-500 dark:text-slate-400">
            Wallet B (Recipient)
          </p>
          <p className="mt-1 font-mono text-lg font-semibold text-slate-900 dark:text-slate-100">
            ₹500.00
          </p>
          <p className="mt-0.5 font-mono text-xs font-medium text-emerald-600 dark:text-emerald-400">
            + ₹500.00 in
          </p>
        </div>
      </div>

      {/* Matching ledger lines */}
      <div className="mt-4 space-y-2">
        <p className="text-xs font-semibold text-slate-500 dark:text-slate-400">
          Two matching permanent ledger records
        </p>
        <motion.div
          initial={false}
          animate={{ opacity: entriesVisible ? 1 : 0.45, y: entriesVisible ? 0 : 4 }}
          transition={{ duration: 0.3 }}
          className="flex items-center justify-between rounded-xl border border-rose-500/20 bg-rose-500/5 px-3.5 py-2.5 text-xs"
        >
          <span className="font-medium text-slate-800 dark:text-slate-200">
            Line 1 · Money out (Debit) · Wallet A
          </span>
          <span className="font-mono font-semibold text-rose-600 dark:text-rose-400">-₹500.00</span>
        </motion.div>
        <motion.div
          initial={false}
          animate={{ opacity: entriesVisible ? 1 : 0.45, y: entriesVisible ? 0 : 4 }}
          transition={{ duration: 0.3, delay: reducedMotion ? 0 : 0.1 }}
          className="flex items-center justify-between rounded-xl border border-emerald-500/25 bg-emerald-500/10 px-3.5 py-2.5 text-xs"
        >
          <span className="font-medium text-slate-800 dark:text-slate-200">
            Line 2 · Money in (Credit) · Wallet B
          </span>
          <span className="font-mono font-semibold text-emerald-600 dark:text-emerald-400">
            +₹500.00
          </span>
        </motion.div>
      </div>
    </div>
  );
}
