export function EmptyWalletsIllustration() {
  return (
    <svg
      viewBox="0 0 180 112"
      className="h-24 w-40 shrink-0 text-ink dark:text-night-ink"
      role="img"
      aria-label="Illustration of an open double-entry ledger book"
    >
      {/* Paper book spread */}
      <rect
        x="14"
        y="16"
        width="152"
        height="82"
        rx="6"
        className="fill-paper stroke-paper-border dark:fill-night dark:stroke-night-border"
        strokeWidth="1.5"
      />
      {/* Spine */}
      <line
        x1="90"
        y1="16"
        x2="90"
        y2="98"
        className="stroke-paper-border dark:stroke-night-border"
        strokeWidth="1.5"
      />
      {/* Bookmark ribbon in warm brass */}
      <path d="M132 16V44L138 39L144 44V16Z" className="fill-brass" />
      {/* Left page T-account sketch */}
      <line x1="26" y1="36" x2="78" y2="36" stroke="currentColor" strokeWidth="1.5" />
      <line x1="52" y1="28" x2="52" y2="76" stroke="currentColor" strokeWidth="1.5" />
      <line
        x1="30"
        y1="48"
        x2="46"
        y2="48"
        className="stroke-danger dark:stroke-red-400"
        strokeWidth="2"
        strokeLinecap="round"
      />
      <line
        x1="58"
        y1="48"
        x2="74"
        y2="48"
        className="stroke-ink dark:stroke-night-ink"
        strokeWidth="2"
        strokeLinecap="round"
      />
      {/* Right page ledger lines */}
      <line
        x1="102"
        y1="52"
        x2="152"
        y2="52"
        className="stroke-paper-border dark:stroke-night-border"
        strokeWidth="1.5"
        strokeLinecap="round"
      />
      <line
        x1="102"
        y1="66"
        x2="146"
        y2="66"
        className="stroke-paper-border dark:stroke-night-border"
        strokeWidth="1.5"
        strokeLinecap="round"
      />
      <line
        x1="102"
        y1="80"
        x2="138"
        y2="80"
        className="stroke-balanced dark:stroke-emerald-400"
        strokeWidth="2"
        strokeLinecap="round"
      />
    </svg>
  );
}
