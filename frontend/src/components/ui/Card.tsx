import type { HTMLAttributes, ReactNode } from 'react';

interface CardProps extends HTMLAttributes<HTMLDivElement> {
  children: ReactNode;
  glow?: boolean;
}

export function Card({ children, glow = false, className = '', ...props }: CardProps) {
  return (
    <div
      className={`rounded-2xl border border-slate-200/90 bg-white/90 p-6 backdrop-blur-md dark:border-slate-800/80 dark:bg-surface-dark/80 ${
        glow ? 'shadow-glow' : 'shadow-sm dark:shadow-glass'
      } ${className}`}
      {...props}
    >
      {children}
    </div>
  );
}
