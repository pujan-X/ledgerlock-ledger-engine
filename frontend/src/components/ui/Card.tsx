import type { HTMLAttributes, ReactNode } from 'react';

interface CardProps extends HTMLAttributes<HTMLDivElement> {
  children: ReactNode;
}

export function Card({ children, className = '', ...props }: CardProps) {
  return (
    <div
      className={`rounded-lg border border-paper-border bg-paper-card p-5 shadow-ledger sm:p-6 dark:border-night-border dark:bg-night-surface ${className}`}
      {...props}
    >
      {children}
    </div>
  );
}
