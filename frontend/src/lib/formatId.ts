export function maskAccountId(id?: string): string {
  if (!id) {
    return '—';
  }
  const clean = id.trim();
  if (clean.length <= 12) {
    return clean;
  }
  return `${clean.slice(0, 8)}····${clean.slice(-4)}`;
}

export function shortAccountId(id?: string): string {
  if (!id) {
    return '—';
  }
  const clean = id.trim();
  if (clean.length <= 8) {
    return clean;
  }
  return clean.slice(0, 8);
}

export function getInitials(name?: string): string {
  if (!name) {
    return 'LL';
  }
  const parts = name
    .trim()
    .split(/\s+/)
    .filter((p) => p.length > 0);
  const first = parts[0];
  if (!first) {
    return 'LL';
  }
  if (parts.length === 1) {
    return first.slice(0, 2).toUpperCase();
  }
  const last = parts[parts.length - 1];
  return `${first.charAt(0)}${last ? last.charAt(0) : ''}`.toUpperCase();
}
