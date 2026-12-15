import { describe, expect, it } from 'vitest';
import {
  MAX_DEPOSIT_MINOR_UNITS,
  formatCurrencyDisplay,
  normalizeAmountString,
  parsePositiveMinorUnits,
  sumDecimalStrings,
} from '../lib/money';

describe('Money helpers (BigInt, no JS float math)', () => {
  it('avoids floating point rounding errors when summing balances', () => {
    expect(sumDecimalStrings(['0.1', '0.2'])).toBe('0.30');
    expect(sumDecimalStrings([1250.5, '749.5000', '100'])).toBe('2100.00');
  });

  it('validates string decimals and enforces deposit cap', () => {
    expect(normalizeAmountString('45')).toBe('45.00');
    expect(normalizeAmountString('45.5')).toBe('45.50');
    expect(parsePositiveMinorUnits('0')).toBeNull();
    expect(parsePositiveMinorUnits('-10.00')).toBeNull();
    expect(parsePositiveMinorUnits('10.123')).toBeNull();
    expect(parsePositiveMinorUnits('100000.00', MAX_DEPOSIT_MINOR_UNITS)).toBe(10_000_000n);
    expect(parsePositiveMinorUnits('100000.01', MAX_DEPOSIT_MINOR_UNITS)).toBeNull();
  });

  it('formats currencies for display with exact grouping', () => {
    expect(formatCurrencyDisplay('1500.5', 'INR')).toBe('₹1,500.50');
    expect(formatCurrencyDisplay('25000.00', 'USD')).toBe('$25,000.00');
    expect(formatCurrencyDisplay(99.95, 'EUR')).toBe('€99.95');
    expect(formatCurrencyDisplay('0.00', 'GBP')).toBe('£0.00');
  });
});
