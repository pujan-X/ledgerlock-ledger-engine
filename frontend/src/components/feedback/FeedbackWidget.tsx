import { useState } from 'react';
import { ExternalLink, MessageSquarePlus } from 'lucide-react';
import { env } from '../../config/env';
import { Button } from '../ui/Button';
import { Modal } from '../ui/Modal';

export function FeedbackWidget() {
  const [open, setOpen] = useState(false);

  return (
    <>
      <button
        type="button"
        onClick={() => {
          setOpen(true);
        }}
        aria-label="Open feedback"
        className="fixed right-0 top-1/2 z-40 flex min-h-[44px] -translate-y-1/2 items-center gap-1.5 rounded-l-xl border border-r-0 border-emerald-500/40 bg-white/95 px-3 py-2.5 text-xs font-semibold text-slate-900 shadow-lg backdrop-blur-md transition-transform hover:-translate-x-0.5 dark:bg-surface-dark/95 dark:text-slate-100"
      >
        <MessageSquarePlus className="h-4 w-4 text-emerald-500" aria-hidden="true" />
        <span className="hidden sm:inline">Feedback</span>
      </button>

      <Modal
        open={open}
        onClose={() => {
          setOpen(false);
        }}
        title="Share feedback"
        description="Help improve the LedgerLock demo experience."
      >
        {env.feedbackUrl ? (
          <div className="space-y-4">
            <p className="text-sm text-slate-600 dark:text-slate-300">
              Spotted something confusing or want to share a quick suggestion? Open the external
              feedback form in a new tab.
            </p>
            <div className="flex flex-wrap items-center justify-end gap-3">
              <Button
                variant="secondary"
                onClick={() => {
                  setOpen(false);
                }}
              >
                Close
              </Button>
              <a
                href={env.feedbackUrl}
                target="_blank"
                rel="noopener noreferrer"
                className="inline-flex min-h-[44px] items-center justify-center gap-2 rounded-xl bg-emerald-500 px-5 py-2.5 text-sm font-semibold text-slate-950 transition-colors hover:bg-emerald-400"
              >
                <span>Open feedback form</span>
                <ExternalLink className="h-4 w-4" aria-hidden="true" />
              </a>
            </div>
          </div>
        ) : (
          <div className="space-y-4">
            <p className="rounded-xl border border-slate-200 bg-slate-50 px-4 py-3 text-sm text-slate-700 dark:border-slate-800 dark:bg-slate-900/60 dark:text-slate-300">
              Feedback form coming soon.
            </p>
            <div className="flex justify-end">
              <Button
                variant="secondary"
                onClick={() => {
                  setOpen(false);
                }}
              >
                Close
              </Button>
            </div>
          </div>
        )}
      </Modal>
    </>
  );
}
