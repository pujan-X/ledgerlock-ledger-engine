export const SUPPORTED_CURRENCIES = ['USD', 'EUR', 'INR', 'GBP'] as const;
export type SupportedCurrency = (typeof SUPPORTED_CURRENCIES)[number];

/**
 * Validates up to 2 decimal places for UI input; never uses JavaScript floats for math.
 */
export const UI_AMOUNT_REGEX = /^(?:0|[1-9]\d{0,9})(?:\.\d{1,2})?$/;

/** Maximum single transfer in UI: 1,000,000,000.00 (in minor 2-decimal cents) */
export const MAX_TRANSFER_MINOR_UNITS = 100_000_000_000n;

/** Sane maximum per test deposit in UI: 100,000.00 (10,000,000 minor cents) */
export const MAX_DEPOSIT_MINOR_UNITS = 10_000_000n;
export const MAX_DEPOSIT_DISPLAY = '100,000.00';

const SCALE_4_FACTOR = 10_000n;

const CURRENCY_SYMBOLS: Record<string, string> = {
  USD: '$',
  EUR: '€',
  INR: '₹',
  GBP: '£',
};

/**
 * Converts a validated decimal string (up to 2 decimal places) to integer minor units using BigInt.
 * Returns null if invalid or <= 0 or above the provided cap.
 */
export function parsePositiveMinorUnits(
  raw: string,
  maxMinorUnits: bigint = MAX_TRANSFER_MINOR_UNITS,
): bigint | null {
  const trimmed = raw.trim();
  if (!UI_AMOUNT_REGEX.test(trimmed)) {
    return null;
  }
  const [whole = '0', frac = ''] = trimmed.split('.');
  const paddedFrac = frac.padEnd(2, '0');
  const minor = BigInt(whole) * 100n + BigInt(paddedFrac);
  if (minor <= 0n || minor > maxMinorUnits) {
    return null;
  }
  return minor;
}

/**
 * Converts an arbitrary API balance/amount (number or decimal string, up to 4 fractional digits)
 * to a scaled BigInt (10^-4 units) without ever using float math.
 */
export function parseDecimalToScale4BigInt(value: string | number | undefined): bigint {
  if (value === undefined) {
    return 0n;
  }
  const raw = (typeof value === 'number' ? value.toString() : value).trim().replace(/,/g, '');
  const match = /^(-)?(\d+)(?:\.(\d+))?$/.exec(raw);
  if (!match) {
    return 0n;
  }
  const negative = Boolean(match[1]);
  const whole = BigInt(match[2] ?? '0');
  const fracRaw = (match[3] ?? '').slice(0, 4).padEnd(4, '0');
  const scaled = whole * SCALE_4_FACTOR + BigInt(fracRaw);
  return negative ? -scaled : scaled;
}

/**
 * Converts a normalized 2-decimal UI input ("250.50") to scaled BigInt (10^-4 units) for comparisons.
 */
export function minorCentsToScale4(minorCents: bigint): bigint {
  return minorCents * 100n;
}

/**
 * Sums a list of balances using exact BigInt arithmetic (scale 4) and formats back to canonical decimal string.
 */
export function sumDecimalStrings(values: Array<string | number | undefined>): string {
  let total = 0n;
  for (const val of values) {
    total += parseDecimalToScale4BigInt(val);
  }
  return formatScale4BigInt(total);
}

/**
 * Converts a scale-4 BigInt back to decimal string (2 decimals if trailing 00, else up to 4).
 */
export function formatScale4BigInt(scaled: bigint): string {
  const negative = scaled < 0n;
  const abs = negative ? -scaled : scaled;
  const whole = abs / SCALE_4_FACTOR;
  const frac4 = (abs % SCALE_4_FACTOR).toString().padStart(4, '0');
  const trimmedFrac = frac4.replace(/0+$/, '');
  const fracDisplay = trimmedFrac.length <= 2 ? frac4.slice(0, 2) : trimmedFrac;
  return `${negative ? '-' : ''}${whole.toString()}.${fracDisplay}`;
}

/**
 * Normalizes a valid decimal input string to fixed 2-decimal string form without using float math.
 */
export function normalizeAmountString(
  raw: string,
  maxMinorUnits: bigint = MAX_TRANSFER_MINOR_UNITS,
): string | null {
  const minor = parsePositiveMinorUnits(raw, maxMinorUnits);
  if (minor === null) {
    return null;
  }
  const whole = minor / 100n;
  const cents = (minor % 100n).toString().padStart(2, '0');
  return `${whole.toString()}.${cents}`;
}

function addThousandsSeparators(digits: string): string {
  return digits.replace(/\B(?=(\d{3})+(?!\d))/g, ',');
}

/**
 * Formats an API amount or normalized string for human display without float precision loss.
 * Uses pure BigInt-safe integer grouping + currency symbol lookup.
 */
export function formatCurrencyDisplay(
  amount: string | number | undefined,
  currency: string,
): string {
  if (amount === undefined) {
    return formatCurrencyDisplay('0.00', currency);
  }
  const raw = (typeof amount === 'number' ? amount.toString() : amount).trim().replace(/,/g, '');
  const match = /^(-)?(\d+)(?:\.(\d+))?$/.exec(raw);
  if (!match) {
    return `${raw} ${currency}`;
  }

  const negative = Boolean(match[1]);
  const wholeGrouped = addThousandsSeparators(match[2] ?? '0');
  const frac = (match[3] ?? '').slice(0, 4).padEnd(2, '0');
  const trimmedFrac = frac.length > 2 ? frac.replace(/0+$/, '').padEnd(2, '0') : frac;
  const upperCurrency = currency.toUpperCase();
  const symbol = CURRENCY_SYMBOLS[upperCurrency];

  if (symbol) {
    return `${negative ? '-' : ''}${symbol}${wholeGrouped}.${trimmedFrac}`;
  }
  return `${negative ? '-' : ''}${wholeGrouped}.${trimmedFrac} ${upperCurrency}`;
}

/**
 * Formats plain numeric amount (no currency symbol) for aligned statement columns.
 */
export function formatPlainDecimal(amount: string | number | undefined): string {
  if (amount === undefined) {
    return '0.00';
  }
  const raw = (typeof amount === 'number' ? amount.toString() : amount).trim().replace(/,/g, '');
  const match = /^(-)?(\d+)(?:\.(\d+))?$/.exec(raw);
  if (!match) {
    return raw;
  }
  const negative = Boolean(match[1]);
  const wholeGrouped = addThousandsSeparators(match[2] ?? '0');
  const frac = (match[3] ?? '').slice(0, 4).padEnd(2, '0');
  const trimmedFrac = frac.length > 2 ? frac.replace(/0+$/, '').padEnd(2, '0') : frac;
  return `${negative ? '-' : ''}${wholeGrouped}.${trimmedFrac}`;
}
