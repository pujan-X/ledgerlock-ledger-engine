import type { HTMLAttributes, ReactNode } from 'react';

interface CardProps extends HTMLAttributes<HTMLDivElement> {
  children: ReactNode;
}

export function Card({ children, className = '', ...props }: CardProps) {
  return (
    <div
      className={`rounded-lg border border-paper-border bg-white p-5 sm:p-6 dark:border-charcoal-border dark:bg-charcoal-surface ${className}`}
      {...props}
    >
      {children}
    </div>
  );
}
