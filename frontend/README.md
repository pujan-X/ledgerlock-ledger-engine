# LedgerLock Frontend

Beginner-friendly React + TypeScript UI for the [LedgerLock double-entry ledger API](../README.md). Built with Vite, React Router, TanStack Query, React Hook Form + Zod, Tailwind CSS, and bundled Inter / JetBrains Mono fonts.

---

## Screenshots (Placeholders)

- `[Screenshot placeholder: Landing page with static two-column T-account diagram]`
- `[Screenshot placeholder: Dashboard with per-currency totals, wallet cards, and Quick Tour]`
- `[Screenshot placeholder: Send Money confirmation & Retry Demo replay proof]`
- `[Screenshot placeholder: Account Statement & Transaction Detail double-entry breakdown]`
- `[Screenshot placeholder: Admin Integrity Check & Audit Log]`

---

## Quick Start (Local Dev)

### Prerequisites

- Node.js `20+` (`22` recommended) and `npm`
- LedgerLock backend running locally on `http://localhost:8080` (e.g., via `docker compose up --build` in the repo root)

### Run Dev Server

```bash
cd frontend
cp .env.example .env
npm install
npm run dev
```

Open `http://localhost:5173`.

In development, [vite.config.ts](vite.config.ts) proxies `/api` and `/actuator` directly to `http://localhost:8080`. Make sure your backend `.env` allows the Vite dev origin in `CORS_ALLOWED_ORIGINS` (for example `CORS_ALLOWED_ORIGINS=http://localhost:5173,http://localhost:3000`).

---

## Environment Variables

Copy [`.env.example`](.env.example) to `.env` for local overrides, or set these in Netlify site settings for production builds (`VITE_*` variables are baked in at build time):

| Variable            | Description                                                                                 | Dev Default                                                  |
| ------------------- | ------------------------------------------------------------------------------------------- | ------------------------------------------------------------ |
| `VITE_API_BASE_URL` | Backend base origin in production (leave empty in dev to use Vite `/api` proxy)             | `""`                                                         |
| `VITE_GITHUB_URL`   | Link shown in the Landing page _For developers_ strip                                       | `https://github.com/pujan-x/ledgerlock-ledger-engine`        |
| `VITE_SWAGGER_URL`  | Swagger UI link shown on the Landing page                                                   | `http://localhost:8080/swagger-ui.html`                      |
| `VITE_README_URL`   | README link shown on the Landing page                                                       | `https://github.com/pujan-x/ledgerlock-ledger-engine#readme` |
| `VITE_FEEDBACK_URL` | Optional external feedback form URL; when blank, modal shows _"Feedback form coming soon."_ | `""`                                                         |

---

## Available Scripts

| Command                                   | Purpose                                                                              |
| ----------------------------------------- | ------------------------------------------------------------------------------------ |
| `npm run dev`                             | Start Vite dev server at `http://localhost:5173`                                     |
| `npm run build`                           | Type-check (`tsc -b`) and build optimized production assets into `dist/`             |
| `npm run preview`                         | Preview the built `dist/` bundle locally                                             |
| `npm run lint`                            | Run ESLint (`@eslint/js` + `typescript-eslint` strictTypeChecked, zero `any`)        |
| `npm run format` / `npm run format:check` | Format / check formatting with Prettier                                              |
| `npm test`                                | Run Vitest + React Testing Library unit and integration tests                        |
| `npm run test:e2e`                        | Run Playwright end-to-end smoke tests (`e2e/smoke.spec.ts`)                          |
| `npm run generate:api`                    | Regenerate TypeScript OpenAPI types from running `http://localhost:8080/v3/api-docs` |
| `npm run generate:api:local`              | Regenerate TypeScript OpenAPI types from committed `openapi.json`                    |

---

## Playwright End-to-End Smoke Test

CI runs `npm ci`, formatting, ESLint, Vitest unit/component tests, and `vite build` on every push and pull request. Playwright (`e2e/smoke.spec.ts`) is executed locally against a live backend + PostgreSQL + Redis stack (rather than in unit/build CI) to verify full browser flows cleanly:

1. Start the backend stack (`docker compose up --build` from the repository root).
2. Ensure Playwright Chromium is installed (`npx playwright install chromium` inside `frontend/`).
3. Export admin credentials (never hardcoded in tests):
   ```powershell
   $env:E2E_ADMIN_EMAIL="admin@ledgerlock.local"
   $env:E2E_ADMIN_PASSWORD="your-seeded-admin-password"
   npm run test:e2e
   ```
   _(Bash: `E2E_ADMIN_EMAIL=... E2E_ADMIN_PASSWORD=... npm run test:e2e`)_

What `e2e/smoke.spec.ts` verifies:

- Zero horizontal overflow on landing across `360px`, `768px`, and `1280px` viewports.
- Full user flow: register two unique users, log in, create wallets, deposit `500.00 INR`, transfer `125.00 INR` to the second user, confirm step, click **Retry demo** to verify the `Idempotent-Replayed: true` notice (_"This request was already processed, so you were not charged twice."_), inspect the Statement table & Transaction Detail `Balanced: 125.00 = 125.00` view, and run **Admin Integrity Check** expecting `OK`.

---

## Production Deployment (Netlify) & Required CORS Configuration

[`netlify.toml`](../netlify.toml) at the repository root configures:

- Base directory: `frontend`, build command: `npm run build`, publish: `dist`.
- SPA fallback redirect (`/* -> /index.html`, HTTP `200`).
- Strict security headers (`X-Frame-Options`, `X-Content-Type-Options`, `Referrer-Policy`, `Permissions-Policy`, HSTS, and `Content-Security-Policy`).

### Required Before Going Live

1. **Update `connect-src` in `netlify.toml`**: Replace `https://api.ledgerlock.example.com` with your exact deployed backend origin (matching `VITE_API_BASE_URL`), so browsers allow `fetch` calls under CSP.
2. **Backend `CORS_ALLOWED_ORIGINS` MUST match your exact frontend URL**: Set `CORS_ALLOWED_ORIGINS` on the backend service to your exact Netlify origin (for example `https://your-site-name.netlify.app` — **exact scheme + host, no trailing slash, no `*` wildcard**). Otherwise browser requests—including public endpoints like `POST /api/v1/auth/register`—are rejected with HTTP `403 Invalid CORS request`.

---

## Known Limitations

- **API money serialization as JSON numbers**: SpringDoc / Jackson serializes backend `BigDecimal` fields (`balance`, `amount`, `balanceAfter`, reconciliation totals) as JSON numbers rather than JSON strings. To prevent IEEE-754 rounding drift on the frontend, all form inputs stay validated decimal strings, outgoing requests serialize decimal strings directly, and client-side sums use scale-4 `BigInt` helpers in [`src/lib/money.ts`](src/lib/money.ts).
- **Refresh token storage**: Access tokens live strictly in JavaScript memory, while rotating refresh tokens live in `sessionStorage` because the backend returns refresh tokens in the JSON response body rather than an `HttpOnly` cookie.
- **Test deposit UI cap**: Single test deposits in the UI are capped at `100,000.00` to keep demo balances readable.
- **Single-flight authentication**: Accounts lock for `15` minutes after `5` failed login attempts, and self-registration returns `202` with generic copy (no email enumeration).
