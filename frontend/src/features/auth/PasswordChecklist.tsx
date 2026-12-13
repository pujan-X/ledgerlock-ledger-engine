import { CheckCircle2, Circle } from 'lucide-react';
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
      className="rounded-xl border border-slate-200 bg-slate-50/90 p-3.5 dark:border-slate-800 dark:bg-slate-900/50"
      aria-label="Password requirements"
    >
      <div className="mb-2.5 flex items-center justify-between text-xs">
        <span className="font-semibold text-slate-700 dark:text-slate-300">Password strength</span>
        <span className="font-mono text-slate-600 dark:text-slate-400">
          {passedCount}/{rules.length} checks
        </span>
      </div>
      <div className="mb-3 grid grid-cols-4 gap-1.5" aria-hidden="true">
        {rules.map((rule, idx) => (
          <div
            key={rule.id}
            className={`h-1.5 rounded-full transition-colors ${
              idx < passedCount
                ? passedCount === rules.length
                  ? 'bg-emerald-500'
                  : 'bg-teal-500'
                : 'bg-slate-200 dark:bg-slate-700'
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
                ? 'text-emerald-700 dark:text-emerald-400'
                : 'text-slate-600 dark:text-slate-400'
            }`}
          >
            {rule.passed ? (
              <CheckCircle2 className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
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
