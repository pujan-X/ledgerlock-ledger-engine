# LedgerLock UI Design Guide

Purpose: Records the visual identity, tokens, pages, user flows, and rules that keep the React UI consistent.
Last updated: 2026-12-26

## Design Concept

**"The ledger book, modernised."**
The UI looks like a calm, readable accounting tool rather than a marketing site.
The one recurring visual motif is the **double-entry T-account** (`Money out | Money in`) with a quiet **Balanced** seal.

Full frontend component specs also live in `frontend/DESIGN.md`.

## Color Tokens (`frontend/tailwind.config.ts`)

### Light Theme (Default)

| Token | Hex | Usage |
|---|---|---|
| `paper` | `#F6F3EC` | Page background (warm ledger paper) |
| `paper-card` | `#FFFFFF` | Cards, tables, modals, inputs |
| `paper-subtle` | `#EEEAE0` | Subtle section headers, footers, empty states |
| `paper-border` | `#DED8CB` | Primary 1px borders |
| `paper-hairline` | `#EAE5DA` | Internal row rules and dividers |
| `ink` | `#0B1B2B` | Headings, primary buttons, desktop sidebar, Money-in amounts |
| `ink-hover` | `#132B42` | Hover state for navy controls |
| `ink-active` | `#07131F` | Pressed state for navy controls |
| `ink-muted` | `#4A5564` | Secondary copy, small-caps labels, table headers |
| `brass` | `#B7791F` | Links, active sidebar indicator bar, focus rings |
| `brass-ink` | `#8F5B12` | High-contrast brass text on white/paper |
| `brass-soft` | `#FDF6E9` | Highlight/review notice backgrounds |
| `balanced` | `#166534` | **Only** for "Balanced" seals and "OK" reconciliation states |
| `balanced-soft` | `#EDF7F0` | Background tint for Balanced / OK badges |
| `danger` | `#991B1B` | **Only** for errors, destructive alerts, and Money-out amounts |
| `danger-soft` | `#FEF2F2` | Background tint for errors and drift warnings |

### Dark Theme (`darkMode: 'class'`)

| Token | Hex | Usage |
|---|---|---|
| `night` | `#121519` | Page background |
| `night-surface` | `#181C22` | Cards, modals, top bar |
| `night-elevated` | `#20252E` | Table headers and secondary fills |
| `night-border` | `#2B313C` | 1px borders |
| `night-ink` | `#F1EDE4` | Primary text |
| `night-muted` | `#9CA4B0` | Secondary text |
| `brass-dark` | `#D69E2E` | Brass accent on dark surfaces |

## Typography (`frontend/src/index.css`)

All fonts are bundled locally via `@fontsource` (no external CDN):

- **Serif display:** `Source Serif 4` (`400`, `600`, `700`) for page titles and hero balance numbers.
- **UI body:** `Inter` (`400`, `500`, `600`, `700`) for navigation, labels, forms, and descriptions.
- **Monospace / numbers:** `JetBrains Mono` (`400`, `500`, `600`) with `font-variant-numeric: tabular-nums` (`.tabular-figures`) for amounts, IDs, dates, and keys.
- **Inputs:** `16px` (`text-base`) to prevent automatic zoom on mobile iOS browsers.

## Spacing, Shape, Elevation, Motion, Icons

- **Spacing:** `8px` base grid (`4px` hairline gaps, `8`, `16`, `24`, `32`, `48px`).
- **Radius:** `8px` (`rounded-lg`) across cards, inputs, buttons, and modals.
- **Shadows:** `shadow-ledger` (`0 1px 2px rgba(11, 27, 43, 0.05)`) on cards; `shadow-popover` (`0 4px 12px rgba(11, 27, 43, 0.08)`) on floating modals/popovers.
- **Motion:** Functional `150ms` transitions only; wraps app in `<MotionConfig reducedMotion="user">`.
- **Icons:** `lucide-react` exclusively, standardized globally to `stroke-width: 1.5`.

## Shared Component Patterns (`frontend/src/components/`)

- **UI primitives (`ui/`):** `Button`, `Card`, `Input`, `Select`, `Modal`, `Badge`, `Toast`, `Tooltip`, `Skeleton`, `ApiErrorAlert`.
- **Ledger motif (`ledger/`):** `TAccountMotif` renders two columns (`Money out` | `Money in`), serif totals, and an optional green `Balanced` seal.
- **Shell & safety chrome (`layout/`, `feedback/`):**
  - `AppShell`: Dark Ink Navy desktop sidebar with brass active bar, top bar with initials avatar, role badge, theme toggle, and Sign out.
  - `DemoBanner`: Thin strip stating the app uses fake demo money only.
  - `ColdStartBanner`: Shows after a request runs longer than 3 seconds (handles free-tier sleep).
  - `FeedbackWidget`: Floating tab opening a modal linking to the feedback form (`VITE_FEEDBACK_URL`, default Google Form).
  - `ErrorBoundary`: Catches unexpected render errors without showing stack traces.

## Pages and User Flows (`frontend/src/App.tsx`)

| Route | Access | Flow Summary |
|---|---|---|
| `/` (`LandingPage`) | Public | Plain-English promise, static `Example` T-account and mock statement, 3 steps, correctness strip, developer links. |
| `/register` (`RegisterPage`) | Guest | Split layout on desktop. Display name, throwaway email, password with live 12+ char checklist. Always shows generic `202` message ("Registration submitted, now sign in."). |
| `/login` (`LoginPage`) | Guest | Split layout on desktop. Email and password sign-in, `429 Retry-After` countdown, session-expired return redirect. |
| `/app` (`DashboardPage`) | Auth | Serif total balance per currency, wallet cards (currency badge, masked UUID + Copy button, actions), custom SVG empty state, dismissible Quick Tour. Admins see a collapsed **System accounts** section. |
| `/app/wallets` (`DashboardPage`) | Auth | Focused wallet management and creation (`CreateWalletModal`). |
| `/app/deposit` (`DepositPage`) | Auth | Pick wallet, enter fake amount (UI cap `100,000.00`), optional note, receive deposit T-account receipt. |
| `/app/transfer` (`TransferPage`) | Auth | 3-step flow: **Details** -> **Review** (pending T-account summary) -> **Done** (receipt + **Retry demo** button proving `Idempotent-Replayed: true`). Supports own wallet or pasted recipient account ID. |
| `/app/statements` (`StatementsPage`) | Auth | Paginated newest-first ledger table (Date, Description, Money out, Money in, Balance), month dividers, sticky header on desktop. Links to transaction detail. |
| `/app/transactions/:id` (`TransactionDetailPage`) | Auth | Hero T-account receipt (`Money out` vs `Money in`), centered `Balanced` seal, metadata trail (Transaction ID, Idempotency-Key, Request ID, timestamp, status). Shows `Demo bank vault` for deposits/withdrawals. |
| `/app/admin` (`ReconciliationPage`) | Admin | **Run check** button, `OK` or `DRIFT_DETECTED` summary, accounts checked, mismatches, unbalanced count, per-currency totals, report history. |
| `/app/admin/audit` (`AuditLogPage`) | Admin | Filterable (`entity`, `entityId`, `requestId`), paginated append-only audit log viewer (max page size `100`). |
| `*` (`NotFoundPage`) | Public | Safe 404 fallback. |

### Reversal Flow Note

The backend supports admin-only reversals via `POST /api/v1/transactions/{id}/reverse`, and `frontend/src/api/client.ts` includes `reverseTransaction()` plus error mappings in `errors.ts`. `TransactionDetailPage.tsx` displays a brass badge when `status === 'REVERSED'`. There is no reversal button or form in the UI yet — reversals are currently triggered via the API.

## Responsive Behaviour

Tested by `frontend/e2e/smoke.spec.ts` at `360`, `390`, `768`, `1024`, `1280`, and `1536px` with zero horizontal overflow:

- **`>= 1024px`:** Fixed dark Ink Navy sidebar (`240px`), multi-column grids, sticky table headers, split auth layout.
- **`640px–1023px`:** Top bar + slide-over navigation menu + bottom tab bar.
- **`< 640px`:** Tables collapse into stacked expandable row cards, modals become bottom sheets with safe-area padding, all touch targets are `>= 44px`, and inputs use `16px` font.

## Accessibility & States

- **Accessibility:** Semantic headings/landmarks, skip-to-content link, visible brass focus rings, `aria-label` on icon buttons, `aria-live="polite"` on toasts and status notices, WCAG AA text contrast.
- **Loading:** `Skeleton` loaders on dashboards, forms, statements, and detail views.
- **Empty:** Custom SVG `EmptyWalletsIllustration` when a user has no wallets, plus clear empty-table messages.
- **Error:** `ApiErrorAlert` maps RFC 7807 `code` values to plain English, shows a countdown on `429 RATE_LIMITED`, and hides the technical `requestId` inside an expander.

## Do's and Don'ts

### Do
- Keep primary buttons Ink Navy (`#0B1B2B` in light mode) and secondary buttons outlined.
- Use `Source Serif 4` for titles/hero balances and `JetBrains Mono` (`tabular-figures`) for numbers, dates, and IDs.
- Keep plain-language labels next to accounting terms (for example "Money out" / "Money in").
- Keep amounts as validated strings and scale-4 `BigInt` values in UI code.
- Disable submit buttons while requests are in flight to guard against double clicks.

### Don't
- Do not use green for primary CTA buttons (reserve green for `Balanced` / `OK` states).
- Do not use gradients, glow shadows, glassmorphism, or decorative bouncing animations.
- Do not use floats for money calculations or formatting math.
- Do not expose raw stack traces or backend SQL in error UI.
- Do not show admin navigation links to `CUSTOMER` users.
