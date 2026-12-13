export const SUPPORTED_CURRENCIES = ['USD', 'EUR', 'INR', 'GBP'] as const;
export type SupportedCurrency = (typeof SUPPORTED_CURRENCIES)[number];

/**
 * Validates up to 2 decimal places for UI input; never uses JavaScript floats for math.
 */
export const UI_AMOUNT_REGEX = /^(?:0|[1-9]\d{0,9})(?:\.\d{1,2})?$/;

/** Maximum single UI entry: 1,000,000,000.00 (well inside NUMERIC(19,4)) */
const MAX_MINOR_UNITS = 100_000_000_000n;

/**
 * Converts a validated decimal string (up to 2 decimal places) to integer minor units using BigInt.
 * Returns null if invalid or <= 0 or above the sane UI cap.
 */
export function parsePositiveMinorUnits(raw: string): bigint | null {
  const trimmed = raw.trim();
  if (!UI_AMOUNT_REGEX.test(trimmed)) {
    return null;
  }
  const [whole = '0', frac = ''] = trimmed.split('.');
  const paddedFrac = frac.padEnd(2, '0');
  const minor = BigInt(whole) * 100n + BigInt(paddedFrac);
  if (minor <= 0n || minor > MAX_MINOR_UNITS) {
    return null;
  }
  return minor;
}

/**
 * Normalizes a valid decimal input string to fixed 2-decimal string form without using float math.
 */
export function normalizeAmountString(raw: string): string | null {
  const minor = parsePositiveMinorUnits(raw);
  if (minor === null) {
    return null;
  }
  const whole = minor / 100n;
  const cents = (minor % 100n).toString().padStart(2, '0');
  return `${whole.toString()}.${cents}`;
}

/**
 * Formats an API amount (string or JSON numeric representation) using Intl.NumberFormat for display only.
 */
export function formatCurrencyDisplay(amount: string | number, currency: string): string {
  const raw = typeof amount === 'number' ? amount.toString() : amount.trim();
  const normalized = raw.replace(/,/g, '');
  if (!/^-?\d+(?:\.\d+)?$/.test(normalized)) {
    return `${raw} ${currency}`;
  }

  const decimalPart = normalized.split('.')[1] ?? '';
  const minDigits = 2;
  const maxDigits = Math.min(4, Math.max(2, decimalPart.replace(/0+$/, '').length));

  try {
    return new Intl.NumberFormat('en-US', {
      style: 'currency',
      currency,
      minimumFractionDigits: minDigits,
      maximumFractionDigits: maxDigits,
    }).format(normalized as unknown as number);
  } catch {
    return `${normalized} ${currency}`;
  }
}
