const DEFAULT_GITHUB_URL = 'https://github.com/pujan-x/ledgerlock-ledger-engine';
const DEFAULT_SWAGGER_URL = 'http://localhost:8080/swagger-ui.html';
const DEFAULT_README_URL = 'https://github.com/pujan-x/ledgerlock-ledger-engine#readme';
const DEFAULT_FEEDBACK_URL = 'https://forms.gle/9odokcGBZFX5P1uD7';

export function sanitizeHttpUrl(raw: string | undefined, fallback = ''): string {
  const trimmed = raw?.trim();
  if (!trimmed) {
    return fallback;
  }
  try {
    const parsed = new URL(trimmed);
    if (parsed.protocol === 'http:' || parsed.protocol === 'https:') {
      return trimmed.replace(/\/+$/, '');
    }
  } catch {
    return fallback;
  }
  return fallback;
}

export const env = {
  apiBaseUrl: sanitizeHttpUrl(import.meta.env.VITE_API_BASE_URL, ''),
  githubUrl: sanitizeHttpUrl(import.meta.env.VITE_GITHUB_URL, DEFAULT_GITHUB_URL),
  swaggerUrl: sanitizeHttpUrl(import.meta.env.VITE_SWAGGER_URL, DEFAULT_SWAGGER_URL),
  readmeUrl: sanitizeHttpUrl(import.meta.env.VITE_README_URL, DEFAULT_README_URL),
  feedbackUrl: sanitizeHttpUrl(import.meta.env.VITE_FEEDBACK_URL, DEFAULT_FEEDBACK_URL),
} as const;
