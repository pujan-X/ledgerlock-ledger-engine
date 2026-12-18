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
        className="fixed bottom-[4.75rem] right-3 z-30 inline-flex min-h-[44px] items-center gap-1.5 rounded-lg border border-paper-border bg-paper-card px-3 py-2 text-xs font-medium text-ink shadow-popover transition-colors duration-150 hover:bg-paper-subtle lg:bottom-5 lg:right-5 dark:border-night-border dark:bg-night-surface dark:text-night-ink dark:hover:bg-night-elevated"
      >
        <MessageSquare
          className="h-3.5 w-3.5 text-brass-ink dark:text-brass-dark"
          strokeWidth={1.5}
          aria-hidden="true"
        />
        <span>Feedback</span>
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
            <p className="text-sm text-ink-muted dark:text-night-muted">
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
                className="inline-flex min-h-[44px] items-center justify-center gap-2 rounded-lg bg-ink px-4 py-2 text-sm font-medium text-white transition-colors duration-150 hover:bg-ink-hover dark:bg-night-ink dark:text-ink dark:hover:bg-white"
              >
                <span>Open feedback form</span>
                <ExternalLink className="h-3.5 w-3.5" strokeWidth={1.5} aria-hidden="true" />
              </a>
            </div>
          </div>
        ) : (
          <div className="space-y-4">
            <p className="rounded-lg border border-paper-border bg-paper px-3.5 py-3 text-sm text-ink-muted dark:border-night-border dark:bg-night dark:text-night-muted">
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
