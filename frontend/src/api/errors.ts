export interface ProblemDetail {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  instance?: string;
  code?: string;
  requestId?: string;
  errors?: Record<string, string>;
}

export interface ApiErrorOptions {
  status: number;
  code: string;
  title: string;
  detail: string;
  friendlyMessage: string;
  requestId?: string;
  fieldErrors?: Record<string, string>;
  retryAfterSeconds?: number;
}

const FRIENDLY_ERROR_MESSAGES: Record<string, string> = {
  INSUFFICIENT_FUNDS:
    "Your wallet doesn't have enough money for that yet. Add test money first or send a smaller amount.",
  CURRENCY_MISMATCH:
    'Both wallets need to use the same currency (for example, USD to USD or INR to INR).',
  ACCOUNT_NOT_ACTIVE: 'This wallet is frozen or closed and cannot move money right now.',
  IDEMPOTENCY_KEY_REUSED:
    'That safety key was already used for a different amount or wallet. Start a fresh request to send a new payment.',
  IDEMPOTENCY_IN_PROGRESS:
    'This request is still finishing on the server. Retrying automatically...',
  IDEMPOTENCY_CONFLICT: 'This request is still finishing on the server. Retrying automatically...',
  RATE_LIMITED: 'Too many requests in a short time. Please wait a moment and try again.',
  UNAUTHORIZED:
    'Your email or password did not match, or your sign-in session ended. After 5 failed attempts, accounts temporarily lock for 15 minutes.',
  FORBIDDEN: "You don't have permission to view or change this resource.",
  CORS_REJECTED:
    'This public request was blocked by the server (HTTP 403), usually because CORS_ALLOWED_ORIGINS does not include your current browser origin.',
  ACCOUNT_NOT_FOUND: 'We could not find that wallet. Check the account ID and try again.',
  RESOURCE_NOT_FOUND: 'We could not find the requested record.',
  VALIDATION_ERROR: 'Please check the highlighted fields and try again.',
  WEAK_PASSWORD:
    'Choose a stronger password (at least 12 characters, not a common word, and without your email).',
  INVALID_AMOUNT: 'Enter a valid positive amount (up to 2 decimal places).',
  INVALID_CURRENCY: 'Pick one of the supported currencies: USD, EUR, INR, or GBP.',
  INVALID_IDEMPOTENCY_KEY:
    'The request safety key had an invalid format. Please start the request again.',
  INVALID_PARAMETER: 'One of the values in the request is invalid.',
  INVALID_REQUEST: 'That request could not be processed as sent.',
  MISSING_HEADER: 'A required safety header was missing from the request.',
  MISSING_REQUEST_PARAMETER: 'A required query parameter was missing.',
  MALFORMED_JSON: 'The request could not be read cleanly. Please check your inputs and try again.',
  PAYLOAD_TOO_LARGE: 'That request is too large for the server to accept.',
  UNSUPPORTED_MEDIA_TYPE: 'Unsupported request format.',
  METHOD_NOT_ALLOWED: 'This action is not supported on this endpoint.',
  TRANSACTION_ALREADY_REVERSED: 'This transaction has already been reversed.',
  REVERSAL_NOT_ALLOWED: 'Only completed transactions can be reversed.',
  REVERSAL_BALANCE_VIOLATION:
    'Cannot reverse this transaction because the receiving wallet no longer has enough funds to return it.',
  DUPLICATE_RESOURCE: 'A matching record already exists.',
  OPTIMISTIC_LOCK_CONFLICT: 'Another update happened at the same time. Please retry in a second.',
  DATA_INTEGRITY_VIOLATION: 'This change conflicts with existing ledger records.',
  INTERNAL_ERROR: 'Something went wrong on the server. Please try again in a moment.',
  NETWORK_ERROR: 'Could not reach the LedgerLock server. Check your connection and try again.',
};

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function asString(value: unknown): string | undefined {
  return typeof value === 'string' && value.length > 0 ? value : undefined;
}

function parseFieldErrors(value: unknown): Record<string, string> | undefined {
  if (!isRecord(value)) {
    return undefined;
  }
  const result: Record<string, string> = {};
  for (const [key, val] of Object.entries(value)) {
    if (typeof val === 'string') {
      result[key] = val;
    }
  }
  return Object.keys(result).length > 0 ? result : undefined;
}

function looksLikeCorsRejection(detail?: string, isPublicEndpoint?: boolean): boolean {
  if (isPublicEndpoint) {
    return true;
  }
  return typeof detail === 'string' && /\bcors\b/i.test(detail);
}

export class LedgerApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly title: string;
  readonly detail: string;
  readonly friendlyMessage: string;
  readonly requestId?: string;
  readonly fieldErrors?: Record<string, string>;
  readonly retryAfterSeconds?: number;

  constructor(options: ApiErrorOptions) {
    super(options.friendlyMessage);
    this.name = 'LedgerApiError';
    this.status = options.status;
    this.code = options.code;
    this.title = options.title;
    this.detail = options.detail;
    this.friendlyMessage = options.friendlyMessage;
    this.requestId = options.requestId;
    this.fieldErrors = options.fieldErrors;
    this.retryAfterSeconds = options.retryAfterSeconds;
  }
}

export function mapErrorCodeToMessage(
  code: string,
  detail?: string,
  retryAfterSeconds?: number,
): string {
  if (code === 'RATE_LIMITED' && retryAfterSeconds && retryAfterSeconds > 0) {
    return `Too many attempts, try again in ${retryAfterSeconds}s.`;
  }
  if (code === 'WEAK_PASSWORD' && detail) {
    return detail;
  }
  return (
    FRIENDLY_ERROR_MESSAGES[code] ??
    (detail || FRIENDLY_ERROR_MESSAGES.INTERNAL_ERROR || 'Something went wrong on the server.')
  );
}

export function fallbackCodeForStatus(status: number): string {
  if (status === 400) return 'VALIDATION_ERROR';
  if (status === 401) return 'UNAUTHORIZED';
  if (status === 403) return 'FORBIDDEN';
  if (status === 404) return 'RESOURCE_NOT_FOUND';
  if (status === 409) return 'IDEMPOTENCY_IN_PROGRESS';
  if (status === 413) return 'PAYLOAD_TOO_LARGE';
  if (status === 415) return 'UNSUPPORTED_MEDIA_TYPE';
  if (status === 422) return 'INVALID_REQUEST';
  if (status === 429) return 'RATE_LIMITED';
  return 'INTERNAL_ERROR';
}

export function buildApiErrorFromPayload(
  status: number,
  payload: unknown,
  retryAfterSeconds?: number,
  options?: { isPublicEndpoint?: boolean; fallbackDetail?: string },
): LedgerApiError {
  const obj = isRecord(payload) ? payload : {};
  const rawDetail =
    asString(obj.detail) ??
    (typeof payload === 'string' && payload.trim().length > 0
      ? payload.trim()
      : options?.fallbackDetail);

  const isPublicOrCors403 =
    status === 403 && looksLikeCorsRejection(rawDetail, options?.isPublicEndpoint);

  const rawCode = asString(obj.code);
  const code =
    isPublicOrCors403 && (!rawCode || rawCode === 'FORBIDDEN')
      ? 'CORS_REJECTED'
      : (rawCode ?? fallbackCodeForStatus(status));

  const title = asString(obj.title) ?? `HTTP ${status}`;
  const detail = rawDetail ?? title;
  const requestId = asString(obj.requestId);
  const fieldErrors = parseFieldErrors(obj.errors);
  const friendlyMessage = isPublicOrCors403
    ? (FRIENDLY_ERROR_MESSAGES.CORS_REJECTED ??
      'This public request was blocked by the server (HTTP 403).')
    : mapErrorCodeToMessage(code, detail, retryAfterSeconds);

  return new LedgerApiError({
    status,
    code,
    title,
    detail,
    friendlyMessage,
    requestId,
    fieldErrors,
    retryAfterSeconds,
  });
}
