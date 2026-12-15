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
      className="rounded-md border border-paper-border bg-paper p-3.5 dark:border-charcoal-border dark:bg-charcoal"
      aria-label="Password requirements"
    >
      <div className="mb-2 flex items-center justify-between text-xs">
        <span className="font-medium text-paper-ink dark:text-charcoal-ink">
          Password requirements
        </span>
        <span className="font-mono text-paper-muted tabular-figures dark:text-charcoal-muted">
          {passedCount}/{rules.length} checks
        </span>
      </div>
      <div className="mb-3 grid grid-cols-4 gap-1.5" aria-hidden="true">
        {rules.map((rule, idx) => (
          <div
            key={rule.id}
            className={`h-1 rounded-sm transition-colors duration-150 ${
              idx < passedCount
                ? 'bg-ledger dark:bg-ledger-darkAccent'
                : 'bg-paper-border dark:bg-charcoal-border'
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
                ? 'text-ledger dark:text-emerald-400'
                : 'text-paper-muted dark:text-charcoal-muted'
            }`}
          >
            {rule.passed ? (
              <Check className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
            ) : (
              <Circle className="h-3.5 w-3.5 shrink-0 opacity-60" aria-hidden="true" />
            )}
            <span>{rule.label}</span>
          </li>
        ))}
      </ul>
    </div>
  );
}
