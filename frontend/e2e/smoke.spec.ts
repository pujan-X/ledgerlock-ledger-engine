import fs from 'node:fs';
import path from 'node:path';
import { expect, test, type Locator, type Page } from '@playwright/test';

const adminEmail = process.env.E2E_ADMIN_EMAIL ?? '';
const adminPassword = process.env.E2E_ADMIN_PASSWORD ?? '';

const SCREENSHOT_DIR = path.resolve(process.cwd(), 'screenshots');
const VIEWPORTS = [
  { width: 360, height: 800, capture: true },
  { width: 390, height: 844, capture: false },
  { width: 768, height: 1024, capture: true },
  { width: 1024, height: 768, capture: false },
  { width: 1280, height: 800, capture: true },
  { width: 1536, height: 864, capture: false },
] as const;

async function sweepViewportsAndCapture(
  page: Page,
  routeSlug: string,
  locatePrimaryAction: () => Locator,
) {
  fs.mkdirSync(SCREENSHOT_DIR, { recursive: true });

  for (const viewport of VIEWPORTS) {
    await page.setViewportSize({ width: viewport.width, height: viewport.height });
    const primary = locatePrimaryAction().first();
    await expect(primary).toBeVisible();

    const overflow = await page.evaluate(
      () => document.documentElement.scrollWidth > window.innerWidth,
    );
    expect(
      overflow,
      `Expected no horizontal overflow on ${routeSlug} at ${String(viewport.width)}px`,
    ).toBe(false);

    if (viewport.capture) {
      await page.screenshot({
        path: path.join(SCREENSHOT_DIR, `${routeSlug}-${String(viewport.width)}px.png`),
        fullPage: true,
      });
    }
  }

  await page.setViewportSize({ width: 1280, height: 800 });
}

test.describe('LedgerLock full E2E flow, responsiveness, and screenshots', () => {
  test('sweeps all public & authenticated routes at 360px/768px/1280px and verifies end-to-end money + admin flow', async ({
    page,
  }) => {
    test.skip(
      !adminEmail || !adminPassword,
      'Set E2E_ADMIN_EMAIL and E2E_ADMIN_PASSWORD in your environment to execute the admin steps.',
    );

    const suffix = `${Date.now()}-${Math.floor(Math.random() * 100_000)}`;
    const userTwoEmail = `e2e.bob.${suffix}@example.com`;
    const userOneEmail = `e2e.alice.${suffix}@example.com`;
    const demoPass = `LedgerLock-E2E-${suffix}!`;

    // 1. Landing page (/) across 360, 768, 1280
    await page.goto('/');
    await expect(
      page.getByRole('heading', {
        name: /Every rupee is recorded twice, so the books always balance\./i,
      }),
    ).toBeVisible();
    await sweepViewportsAndCapture(page, '01-landing', () =>
      page.getByRole('link', { name: /Try the demo/i }),
    );

    // 2. Register page (/register) across 360, 768, 1280 + create Recipient User 2
    await page.goto('/register');
    await sweepViewportsAndCapture(page, '02-register', () =>
      page.getByRole('button', { name: /Submit registration/i }),
    );

    await page.getByLabel(/Display name/i).fill('E2E Recipient Bob');
    await page.getByLabel(/Throwaway email/i).fill(userTwoEmail);
    await page.getByLabel(/^Password$/i).fill(demoPass);
    await page.getByRole('button', { name: /Submit registration/i }).click();
    await expect(
      page.getByRole('heading', { name: /Registration submitted, now sign in\./i }),
    ).toBeVisible({ timeout: 15_000 });

    // 3. Login page (/login) across 360, 768, 1280 + Sign in User 2
    await page.getByRole('link', { name: /Go to sign in/i }).click();
    await expect(page).toHaveURL(/\/login/);
    await sweepViewportsAndCapture(page, '03-login', () =>
      page.getByRole('button', { name: /^Sign in$/i }),
    );

    await page.getByLabel(/^Email$/i).fill(userTwoEmail);
    await page.getByLabel(/^Password$/i).fill(demoPass);
    await page.getByRole('button', { name: /^Sign in$/i }).click();
    await expect(page.getByRole('heading', { name: /Hello, E2E Recipient Bob/i })).toBeVisible({
      timeout: 15_000,
    });

    // Create Bob's wallet and read full UUID
    await page
      .getByRole('button', { name: /Create wallet/i })
      .first()
      .click();
    const bobDialog = page.getByRole('dialog');
    await bobDialog.getByLabel(/Wallet name/i).fill('Bob INR Wallet');
    await bobDialog.getByLabel(/^Currency$/i).selectOption('INR');
    await bobDialog.getByRole('button', { name: /^Create wallet$/i }).click();

    await expect(page.getByRole('heading', { name: /Bob INR Wallet/i })).toBeVisible({
      timeout: 15_000,
    });
    const bobAccountId = (
      await page.locator('[data-account-id]').first().getAttribute('data-account-id')
    )?.trim();
    expect(bobAccountId).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i);

    await page
      .getByRole('button', { name: /Sign out/i })
      .first()
      .click();
    await expect(page).toHaveURL(/\/login/);

    // 4. Register & sign in User 1 (sender)
    await page.goto('/register');
    await page.getByLabel(/Display name/i).fill('E2E Sender Alice');
    await page.getByLabel(/Throwaway email/i).fill(userOneEmail);
    await page.getByLabel(/^Password$/i).fill(demoPass);
    await page.getByRole('button', { name: /Submit registration/i }).click();
    await expect(
      page.getByRole('heading', { name: /Registration submitted, now sign in\./i }),
    ).toBeVisible({ timeout: 15_000 });

    await page.getByRole('link', { name: /Go to sign in/i }).click();
    await page.getByLabel(/^Email$/i).fill(userOneEmail);
    await page.getByLabel(/^Password$/i).fill(demoPass);
    await page.getByRole('button', { name: /^Sign in$/i }).click();
    await expect(page.getByRole('heading', { name: /Hello, E2E Sender Alice/i })).toBeVisible({
      timeout: 15_000,
    });

    await page
      .getByRole('button', { name: /Create wallet/i })
      .first()
      .click();
    const aliceDialog = page.getByRole('dialog');
    await aliceDialog.getByLabel(/Wallet name/i).fill('Alice INR Wallet');
    await aliceDialog.getByLabel(/^Currency$/i).selectOption('INR');
    await aliceDialog.getByRole('button', { name: /^Create wallet$/i }).click();
    await expect(page.getByRole('heading', { name: /Alice INR Wallet/i })).toBeVisible({
      timeout: 15_000,
    });

    // Dashboard (/app) sweep across 360, 768, 1280
    await sweepViewportsAndCapture(page, '04-dashboard', () =>
      page.getByRole('link', { name: /Send money/i }),
    );

    // 5. Add test money (/app/deposit) sweep + execute 500.00 INR deposit
    await page
      .getByRole('link', { name: /Add test money/i })
      .first()
      .click();
    await expect(page).toHaveURL(/\/app\/deposit/);
    await sweepViewportsAndCapture(page, '05-deposit', () =>
      page.getByRole('button', { name: /^Add test money$/i }),
    );

    await page.getByLabel(/Amount \(INR\)/i).fill('500.00');
    await page.getByRole('button', { name: /^Add test money$/i }).click();
    await expect(page.getByRole('heading', { name: /Test deposit recorded/i })).toBeVisible({
      timeout: 15_000,
    });

    // 6. Send money (/app/transfer) sweep + execute transfer to Bob + Retry Demo
    await page
      .getByRole('link', { name: /^Send money$/i })
      .first()
      .click();
    await expect(page).toHaveURL(/\/app\/transfer/);
    await sweepViewportsAndCapture(page, '06-transfer', () =>
      page.getByRole('button', { name: /Review transfer/i }),
    );

    await page.getByLabel(/Another person's ID/i).click();
    await page.getByLabel(/Recipient account ID/i).fill(bobAccountId ?? '');
    await page.getByLabel(/Amount \(INR\)/i).fill('125.00');
    await page.getByRole('button', { name: /Review transfer/i }).click();

    await expect(page.getByRole('heading', { name: /Confirm transfer/i })).toBeVisible();
    await page.getByRole('button', { name: /Confirm and send/i }).click();
    await expect(page.getByRole('heading', { name: /Transfer posted/i })).toBeVisible({
      timeout: 15_000,
    });

    await page.getByRole('button', { name: /^Retry demo$/i }).click();
    await expect(
      page
        .getByText(/This request was already processed, so you were not charged twice\./i)
        .first(),
    ).toBeVisible({ timeout: 15_000 });
    await expect(page.getByText(/Idempotent-Replayed: true/i)).toBeVisible();

    // 7. Statements (/app/statements) sweep across 360, 768, 1280 (desktop table + mobile cards)
    await page
      .getByRole('link', { name: /Statements/i })
      .first()
      .click();
    await expect(page).toHaveURL(/\/app\/statements/);
    await expect(page.getByText('125.00').first()).toBeVisible({ timeout: 15_000 });
    await sweepViewportsAndCapture(page, '07-statements', () =>
      page.getByRole('link', { name: /Back to dashboard/i }),
    );

    // 8. Transaction detail (/app/transactions/:id) sweep across 360, 768, 1280
    await page
      .getByRole('link', { name: /View entry/i })
      .first()
      .click();
    await expect(page).toHaveURL(/\/app\/transactions\//);
    await expect(page.getByText(/Balanced: 125\.00 = 125\.00/i)).toBeVisible({ timeout: 15_000 });
    await sweepViewportsAndCapture(page, '08-transaction-detail', () =>
      page.getByRole('link', { name: /Back to statements/i }),
    );

    await page
      .getByRole('button', { name: /Sign out/i })
      .first()
      .click();
    await expect(page).toHaveURL(/\/login/);

    // 9. Admin Integrity Check (/app/admin) & Audit Log (/app/admin/audit) sweeps
    await page.getByLabel(/^Email$/i).fill(adminEmail);
    await page.getByLabel(/^Password$/i).fill(adminPassword);
    await page.getByRole('button', { name: /^Sign in$/i }).click();
    await expect(page.locator('header').getByText('ADMIN', { exact: true })).toBeVisible({
      timeout: 15_000,
    });

    await page
      .getByRole('link', { name: /Integrity Check/i })
      .first()
      .click();
    await expect(page).toHaveURL(/\/app\/admin/);
    await page.getByRole('button', { name: /^Run check$/i }).click();
    await expect(page.getByText(/^OK$/).first()).toBeVisible({ timeout: 15_000 });
    await sweepViewportsAndCapture(page, '09-admin-reconciliation', () =>
      page.getByRole('button', { name: /^Run check$/i }),
    );

    await page
      .getByRole('link', { name: /^Audit Log$/i })
      .first()
      .click();
    await expect(page).toHaveURL(/\/app\/admin\/audit/);
    await expect(page.getByRole('heading', { name: /Audit Log/i })).toBeVisible();
    await sweepViewportsAndCapture(page, '10-admin-audit', () =>
      page.getByRole('button', { name: /Apply filters/i }),
    );
  });
});
