# LedgerLock Design System (`frontend/DESIGN.md`)

**"The ledger book, modernised."**  
Signature motif: **the double-entry T-account** — every money screen shows the equal-and-opposite `Money out | Money in` structure paired with a quiet **Balanced** seal.

---

## 1. Color Tokens

### Light Theme (Default Editorial Ledger Paper)

| Token            | Value     | Usage                                                                                            |
| ---------------- | --------- | ------------------------------------------------------------------------------------------------ |
| `paper`          | `#F6F3EC` | Page canvas background (warm cream ledger paper)                                                 |
| `paper-card`     | `#FFFFFF` | Primary card, table, modal sheet, and input surfaces                                             |
| `paper-subtle`   | `#EEEAE0` | Grouped headers, statement total footers, empty-state fills                                      |
| `paper-border`   | `#DED8CB` | 1px primary card and control borders                                                             |
| `paper-hairline` | `#EAE5DA` | 1px internal dividers and ledger row rules                                                       |
| `ink`            | `#0B1B2B` | Deep ink navy: primary headings, primary CTA fill, active sidebar background, Money-in figures   |
| `ink-hover`      | `#132B42` | Hover state for ink-navy buttons and dark sidebar nav hover                                      |
| `ink-active`     | `#07131F` | Pressed state for ink-navy buttons                                                               |
| `ink-muted`      | `#4A5564` | Secondary copy, small-caps labels, table column headers (`>= 6.5:1` on paper/white)              |
| `brass`          | `#B7791F` | Warm brass/amber accent: links, active sidebar bar, focus rings, highlight tags, step highlights |
| `brass-soft`     | `#FDF6E9` | Subtle warm highlight background (for pending/review or notice boxes)                            |
| `brass-ink`      | `#8F5B12` | High-contrast text variant for brass links on white/paper (`>= 5.1:1`)                           |
| `balanced`       | `#166534` | **Reserved exclusively** for "Balanced" seals and "OK" reconciliation states                     |
| `balanced-soft`  | `#EDF7F0` | Background tint for Balanced / OK seals                                                          |
| `danger`         | `#991B1B` | **Reserved exclusively** for errors, destructive states, and Money-out amounts                   |
| `danger-soft`    | `#FEF2F2` | Background tint for error alerts and drift warnings                                              |

### Dark Theme (Optional Charcoal Ink Surface)

| Token                  | Value                 | Usage                                       |
| ---------------------- | --------------------- | ------------------------------------------- |
| `night`                | `#121519`             | Page canvas background (deep charcoal)      |
| `night-surface`        | `#181C22`             | Card, modal sheet, and top bar surfaces     |
| `night-elevated`       | `#20252E`             | Subtle table headers and secondary fill     |
| `night-border`         | `#2B313C`             | 1px hairline borders                        |
| `night-ink`            | `#F1EDE4`             | Primary warm off-white text                 |
| `night-muted`          | `#9CA4B0`             | Secondary muted text and labels             |
| `brass` / `brass-soft` | `#D69E2E` / `#2A2215` | Same warm brass accent on dark ink surfaces |

### Rules

- **No green primary buttons anywhere.** Primary actions = Ink Navy (`#0B1B2B`) with white text (light) or crisp light paper/ink button (dark); Secondary = `1px` outlined; Tertiary = text/brass link.
- **Green (`#166534`)** appears strictly on `"Balanced"` / `"OK"` verification states.
- **Red (`#991B1B` / `#B91C1C`)** appears strictly on error banners, validation errors, drift alerts, and `Money out` ledger figures.
- **Zero glow shadows, zero gradients, zero backdrop blur.**

---

## 2. Typography

| Role                                      | Family                                          | Weight & Specs                                             | Sizes (Desktop / Mobile)                                                                |
| ----------------------------------------- | ----------------------------------------------- | ---------------------------------------------------------- | --------------------------------------------------------------------------------------- |
| **Display / Page Titles & Hero Balances** | `Source Serif 4` (`@fontsource/source-serif-4`) | `600` (`tracking-tight`, `tabular-nums`)                   | Hero balance: `36px–44px` (`2.25rem–2.75rem`) / `30px`; Page H1: `28px–32px`            |
| **UI Body & Navigation**                  | `Inter` (`@fontsource/inter`)                   | `400`, `500`, `600`                                        | Body: `14px–16px`; Inputs: **`16px`** (`text-base`) everywhere to prevent iOS auto-zoom |
| **Muted Small-Caps Labels**               | `Inter`                                         | `500`, uppercase, `tracking-[0.08em]`                      | `11px–12px` (`text-[11px]` / `text-xs`)                                                 |
| **Monospace / Ledger Figures & IDs**      | `JetBrains Mono` (`@fontsource/jetbrains-mono`) | `400`, `500`, `600` + `font-variant-numeric: tabular-nums` | Statement cells, UUIDs, timestamps, keys: `12px–14px`                                   |

---

## 3. Spacing, Radii, Elevation & Motion

- **Spacing Scale**: Strict `8px` base grid (`4px` hairline micro-gap, `8px`, `16px`, `24px`, `32px`, `48px`). Generous whitespace around page titles and T-accounts.
- **Border Radius**: Unified **`8px`** (`rounded-lg`) across cards, inputs, buttons, badges (`6px–8px`), and modal surfaces.
- **Elevation / Shadow**: Single subtle level `0 1px 2px rgba(11, 27, 43, 0.05)` (`shadow-ledger`) on cards/sheets; `0 4px 12px rgba(11, 27, 43, 0.08)` only for floating modals/popovers.
- **Iconography**: Single icon library (`lucide-react`), **`1.5px` stroke** (`strokeWidth={1.5}`) consistently on every icon.
- **Motion**: `150ms` ease-out CSS/Framer transitions for hovers, focus rings, modal/bottom-sheet reveal, and toast slides; skeleton shimmer/pulse loaders on async fetches; full compliance with `prefers-reduced-motion`.

---

## 4. Layout & Responsive Architecture

| Viewport Breakpoint                        | Navigation & Shell                                                                                                                                                                                                                                     | Tables, Modals & Inputs                                                                                                                                                                                                                                                      |
| ------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `< 640px` (`360px`, `390px`)               | Sticky top bar + page title + user menu drawer/slide-over menu + bottom tab bar with safe-area padding (`pb-[env(safe-area-inset-bottom)]`); thin single-line demo strip; accessible Feedback tab pinned cleanly without clipping                      | Tables collapse into stacked **row cards** (summary line: Date, Description, Amount; expandable `<details>` / button for running balance & receipt link); Modals anchor as **bottom sheets** (`items-end rounded-t-xl`); all touch targets `>= 44px`; all inputs `16px` font |
| `640px–1023px` (`768px`)                   | Top navigation bar + slide-over navigation drawer + bottom quick bar if helpful; full single-row tables inside responsive containers                                                                                                                   | Stacked or compact responsive columns; zero horizontal page overflow                                                                                                                                                                                                         |
| `>= 1024px` (`1024px`, `1280px`, `1536px`) | Fixed dark **Ink Navy (`#0B1B2B`) sidebar** (`240px`) with light paper text, icon + label nav items, warm **Brass (`#B7791F`) active left bar**, slim top bar with active page title + user menu (initials avatar, role badge, theme toggle, Sign out) | Multi-column editorial grids, sticky ledger table headers (`position: sticky`), split Desktop Login/Register layout                                                                                                                                                          |

### Signature Screens

1. **T-Account Component (`TAccountMotif`)**: Reusable two-column ledger block (`Money out | Money in`) separated by crisp Ink Navy T-bars (`2px` top rule + `1px` center vertical rule), large serif figures, and an optional centered **Balanced** seal. Used on Landing, Wallet preview, Send Money review/receipt, and Transaction Detail hero.
2. **Dashboard**: Large serif **Total balance** hero per currency -> Account-card wallets (currency badge, masked account ID e.g. `1111••••1111` + one-click copy, serif balance, two actions) -> Custom editorial SVG empty state when 0 wallets -> Separate collapsed **System accounts** disclosure for Admins -> Wallet names disambiguated with short ID / owner badge.
3. **Statements**: Sticky table header, thin horizontal rules, month divider rows (`December 2026`), right-aligned tabular mono figures (`Money in` in Ink Navy, `Money out` in muted Red), running balance column, stacked mobile row cards below `640px`.
4. **Transaction Detail**: Hero screen featuring full-width T-account, serif figures, centered **Balanced** seal badge, and metadata timeline strip (`Transaction ID`, `Idempotency-Key`, `Request ID`, `Timestamp`, `Status`).
5. **Send Money**: Clear **3-step progress strip (`1. Details` · `2. Review` · `3. Done`)** leading from the details form into a T-account review summary card before commit, and finishing with the receipt + `Retry demo` replay verification.
6. **Landing & Auth**: Honest product landing with realistic `Example` T-account + mock ledger statement table, 3-step explainer, `Built for correctness` strip; split 2-column Login/Register (`form left`, calm dark-navy T-account brand panel `right`).
