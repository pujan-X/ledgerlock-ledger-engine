export function Skeleton({ className = '' }: { className?: string }) {
  return (
    <div
      aria-hidden="true"
      className={`animate-pulse rounded-lg bg-paper-subtle dark:bg-night-elevated ${className}`}
    />
  );
}
