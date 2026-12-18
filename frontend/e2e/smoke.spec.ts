import { expect, test } from '@playwright/test';

const adminEmail = process.env.E2E_ADMIN_EMAIL ?? '';
const adminPassword = process.env.E2E_ADMIN_PASSWORD ?? '';

test.describe('LedgerLock E2E smoke & responsive check', () => {
  test('renders landing without horizontal overflow at 360px, 768px, and 1280px', async ({
    page,
  }) => {
    for (const viewport of [
      { width: 360, height: 800 },
      { width: 768, height: 1024 },
      { width: 1280, height: 800 },
    ]) {
      await page.setViewportSize(viewport);
      await page.goto('/');
      await expect(
        page.getByRole('heading', {
          name: /Every rupee is recorded twice, so the books always balance\./i,
        }),
      ).toBeVisible();

      const overflow = await page.evaluate(
        () => document.documentElement.scrollWidth > window.innerWidth,
      );
      expect(overflow).toBe(false);
    }
  });

  test('register, login, create wallet, add test money, send to second user, retry demo replay, statement, and admin integrity check', async ({
    page,
  }) => {
    test.skip(
      !adminEmail || !adminPassword,
      'Set E2E_ADMIN_EMAIL and E2E_ADMIN_PASSWORD in your environment to execute the admin integrity check step.',
    );

    const suffix = `${Date.now()}-${Math.floor(Math.random() * 100_000)}`;
    const userTwoEmail = `e2e.bob.${suffix}@example.com`;
    const userOneEmail = `e2e.alice.${suffix}@example.com`;
    const demoPass = `LedgerLock-E2E-${suffix}!`;

    // 1. Register & prepare User 2 (recipient) wallet
    await page.goto('/register');
    await page.getByLabel(/Display name/i).fill('E2E Recipient Bob');
    await page.getByLabel(/Throwaway email/i).fill(userTwoEmail);
    await page.getByLabel(/^Password$/i).fill(demoPass);
    await page.getByRole('button', { name: /Submit registration/i }).click();
    await expect(
      page.getByRole('heading', { name: /Registration submitted, now sign in\./i }),
    ).toBeVisible();

    await page.getByRole('link', { name: /Go to sign in/i }).click();
    await page.getByLabel(/^Email$/i).fill(userTwoEmail);
    await page.getByLabel(/^Password$/i).fill(demoPass);
    await page.getByRole('button', { name: /^Sign in$/i }).click();
    await expect(page.getByRole('heading', { name: /Hello, E2E Recipient Bob/i })).toBeVisible();

    await page
      .getByRole('button', { name: /Create wallet/i })
      .first()
      .click();
    const bobDialog = page.getByRole('dialog');
    await bobDialog.getByLabel(/Wallet name/i).fill('Bob INR Wallet');
    await bobDialog.getByLabel(/^Currency$/i).selectOption('INR');
    await bobDialog.getByRole('button', { name: /^Create wallet$/i }).click();

    await expect(page.getByRole('heading', { name: 'Bob INR Wallet' })).toBeVisible();
    const bobAccountIdText = await page
      .locator('span.font-mono')
      .filter({ hasText: /^[0-9a-f]{8}-[0-9a-f]{4}-/i })
      .first()
      .textContent();
    const bobAccountId = (bobAccountIdText ?? '').trim();
    expect(bobAccountId).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i);

    await page
      .getByRole('button', { name: /Sign out/i })
      .first()
      .click();
    await expect(page).toHaveURL(/\/login/);

    // 2. Register & sign in User 1 (sender)
    await page.goto('/register');
    await page.getByLabel(/Display name/i).fill('E2E Sender Alice');
    await page.getByLabel(/Throwaway email/i).fill(userOneEmail);
    await page.getByLabel(/^Password$/i).fill(demoPass);
    await page.getByRole('button', { name: /Submit registration/i }).click();
    await expect(
      page.getByRole('heading', { name: /Registration submitted, now sign in\./i }),
    ).toBeVisible();

    await page.getByRole('link', { name: /Go to sign in/i }).click();
    await page.getByLabel(/^Email$/i).fill(userOneEmail);
    await page.getByLabel(/^Password$/i).fill(demoPass);
    await page.getByRole('button', { name: /^Sign in$/i }).click();
    await expect(page.getByRole('heading', { name: /Hello, E2E Sender Alice/i })).toBeVisible();

    // Create wallet
    await page
      .getByRole('button', { name: /Create wallet/i })
      .first()
      .click();
    const aliceDialog = page.getByRole('dialog');
    await aliceDialog.getByLabel(/Wallet name/i).fill('Alice INR Wallet');
    await aliceDialog.getByLabel(/^Currency$/i).selectOption('INR');
    await aliceDialog.getByRole('button', { name: /^Create wallet$/i }).click();
    await expect(page.getByRole('heading', { name: 'Alice INR Wallet' })).toBeVisible();

    // Add test money (500.00 INR)
    await page
      .getByRole('link', { name: /Add test money/i })
      .first()
      .click();
    await expect(page).toHaveURL(/\/app\/deposit/);
    await page.getByLabel(/Amount \(INR\)/i).fill('500.00');
    await page.getByRole('button', { name: /^Add test money$/i }).click();
    await expect(page.getByText(/Test deposit recorded/i)).toBeVisible();

    // Send money (125.00 INR) to User 2
    await page
      .getByRole('link', { name: /^Send money$/i })
      .first()
      .click();
    await expect(page).toHaveURL(/\/app\/transfer/);
    await page.getByLabel(/Another person's ID/i).click();
    await page.getByLabel(/Recipient account ID/i).fill(bobAccountId);
    await page.getByLabel(/Amount \(INR\)/i).fill('125.00');
    await page.getByRole('button', { name: /Review transfer/i }).click();

    await expect(page.getByRole('heading', { name: /Confirm transfer/i })).toBeVisible();
    await page.getByRole('button', { name: /Confirm and send/i }).click();
    await expect(page.getByRole('heading', { name: /Transfer posted/i })).toBeVisible();

    // Retry demo shows replay notice
    await page.getByRole('button', { name: /^Retry demo$/i }).click();
    await expect(
      page
        .getByText(/This request was already processed, so you were not charged twice\./i)
        .first(),
    ).toBeVisible();
    await expect(page.getByText(/Idempotent-Replayed: true/i)).toBeVisible();

    // Statement shows entries (debit 125.00 + credit 500.00) & Transaction detail balanced
    await page
      .getByRole('link', { name: /Statements/i })
      .first()
      .click();
    await expect(page).toHaveURL(/\/app\/statements/);
    await expect(page.getByText('125.00').first()).toBeVisible();
    await expect(page.getByText('375.00').first()).toBeVisible();

    await page
      .getByRole('link', { name: /View entry/i })
      .first()
      .click();
    await expect(page.getByText(/Balanced: 125\.00 = 125\.00/i)).toBeVisible();

    await page
      .getByRole('button', { name: /Sign out/i })
      .first()
      .click();
    await expect(page).toHaveURL(/\/login/);

    // 3. Sign in as ADMIN (from env vars) and verify Integrity Check -> OK
    await page.getByLabel(/^Email$/i).fill(adminEmail);
    await page.getByLabel(/^Password$/i).fill(adminPassword);
    await page.getByRole('button', { name: /^Sign in$/i }).click();
    await expect(page.getByText('ADMIN ROLE')).toBeVisible();

    await page
      .getByRole('link', { name: /Integrity Check/i })
      .first()
      .click();
    await expect(page).toHaveURL(/\/app\/admin/);
    await page.getByRole('button', { name: /^Run check$/i }).click();
    await expect(page.getByText(/^OK$/).first()).toBeVisible();
  });
});
