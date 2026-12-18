import { useState } from 'react';
import { ExternalLink, MessageSquare } from 'lucide-react';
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
        className="fixed bottom-20 right-0 z-40 flex min-h-[44px] items-center gap-1.5 rounded-l-md border border-r-0 border-paper-border bg-white px-2.5 py-2 text-xs font-medium text-paper-muted transition-colors duration-150 hover:bg-paper-subtle hover:text-paper-ink sm:bottom-auto sm:top-1/2 sm:-translate-y-1/2 dark:border-charcoal-border dark:bg-charcoal-surface dark:text-charcoal-muted dark:hover:bg-charcoal-elevated dark:hover:text-charcoal-ink"
      >
        <MessageSquare className="h-3.5 w-3.5" aria-hidden="true" />
        <span className="hidden sm:inline">Feedback</span>
      </button>

      <Modal
        open={open}
        onClose={() => {
          setOpen(false);
        }}
        title="Feedback"
        description="Notes on usability, copy, or errors in this demo."
      >
        {env.feedbackUrl ? (
          <div className="space-y-4">
            <p className="text-sm text-paper-muted dark:text-charcoal-muted">
              Open the feedback form in a new tab to report an issue or share comments.
            </p>
            <div className="flex flex-wrap items-center justify-end gap-2.5">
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
                className="inline-flex min-h-[44px] items-center justify-center gap-2 rounded-md bg-ledger px-4 py-2 text-sm font-medium text-white transition-colors duration-150 hover:bg-ledger-hover dark:bg-ledger-darkAccent dark:hover:bg-ledger"
              >
                <span>Open feedback form</span>
                <ExternalLink className="h-3.5 w-3.5" aria-hidden="true" />
              </a>
            </div>
          </div>
        ) : (
          <div className="space-y-4">
            <p className="rounded-md border border-paper-border bg-paper px-3.5 py-3 text-sm text-paper-muted dark:border-charcoal-border dark:bg-charcoal dark:text-charcoal-muted">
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
