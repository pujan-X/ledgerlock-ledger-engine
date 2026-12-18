import { Check, Circle } from 'lucide-react';
import { evaluatePasswordPolicy } from './passwordPolicy';

interface PasswordChecklistProps {
  password: string;
  email: string;
}

export function PasswordChecklist({ password, email }: PasswordChecklistProps) {
  const rules = evaluatePasswordPolicy(password, email);
  const passedCount = rules.filter((r) => r.passed).length;

  return (
    <div
      className="rounded-lg border border-paper-border bg-paper p-3.5 dark:border-night-border dark:bg-night"
      aria-label="Password requirements"
    >
      <div className="mb-2 flex items-center justify-between text-xs">
        <span className="font-medium text-ink dark:text-night-ink">Password requirements</span>
        <span className="font-mono text-ink-muted tabular-figures dark:text-night-muted">
          {passedCount}/{rules.length} checks
        </span>
      </div>
      <div className="mb-3 grid grid-cols-4 gap-1.5" aria-hidden="true">
        {rules.map((rule, idx) => (
          <div
            key={rule.id}
            className={`h-1 rounded-sm transition-colors duration-150 ${
              idx < passedCount
                ? passedCount === rules.length
                  ? 'bg-balanced dark:bg-emerald-500'
                  : 'bg-brass dark:bg-brass-dark'
                : 'bg-paper-border dark:bg-night-border'
            }`}
          />
        ))}
      </div>
      <ul className="space-y-1.5 text-xs">
        {rules.map((rule) => (
          <li
            key={rule.id}
            className={`flex items-center gap-2 ${
              rule.passed
                ? 'text-balanced dark:text-emerald-400'
                : 'text-ink-muted dark:text-night-muted'
            }`}
          >
            {rule.passed ? (
              <Check className="h-3.5 w-3.5 shrink-0" strokeWidth={1.5} aria-hidden="true" />
            ) : (
              <Circle
                className="h-3.5 w-3.5 shrink-0 opacity-60"
                strokeWidth={1.5}
                aria-hidden="true"
              />
            )}
            <span>{rule.label}</span>
          </li>
        ))}
      </ul>
    </div>
  );
}
