export function formatTimestamp(iso?: string): string {
  if (!iso) {
    return '—';
  }
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) {
    return iso;
  }
  return date.toISOString().replace('T', ' ').slice(0, 19) + ' UTC';
}

export function formatShortDate(iso?: string): string {
  if (!iso) {
    return '—';
  }
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) {
    return iso;
  }
  return date.toISOString().replace('T', ' ').slice(0, 16);
}

const MONTHS = [
  'January',
  'February',
  'March',
  'April',
  'May',
  'June',
  'July',
  'August',
  'September',
  'October',
  'November',
  'December',
];

export function getMonthGroupKey(iso?: string): string {
  if (!iso) {
    return 'undated';
  }
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) {
    return 'undated';
  }
  const year = date.getUTCFullYear();
  const month = String(date.getUTCMonth() + 1).padStart(2, '0');
  return `${year}-${month}`;
}

export function formatMonthHeading(monthKey: string): string {
  const match = /^(\d{4})-(\d{2})$/.exec(monthKey);
  if (!match) {
    return 'Earlier entries';
  }
  const year = match[1];
  const monthIdx = Number.parseInt(match[2] ?? '1', 10) - 1;
  const monthName = MONTHS[monthIdx] ?? 'Month';
  return `${monthName} ${year}`;
}
