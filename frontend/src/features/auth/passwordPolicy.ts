/**
 * Mirrors backend com.ledgerlock.validation.PasswordPolicyValidator exactly.
 */
export const MIN_PASSWORD_LENGTH = 12;
export const MAX_PASSWORD_LENGTH = 128;

export const COMMON_PASSWORDS = new Set<string>([
  'password1234',
  'password12345',
  'password1234!',
  '123456789012',
  '1234567890123',
  'qwerty123456',
  'qwertyuiop12',
  'admin1234567',
  'admin12345678',
  'administrator',
  'letmein12345',
  'welcome12345',
  'changeme1234',
  'changeme1234!',
  'iloveyou1234',
  'ledgerlock12',
  'ledgerlock123',
  'supersecret12',
  'aa1234567890',
  'passw0rd1234',
  'trustno12345',
  'dragon123456',
  'monkey123456',
  'football1234',
  'baseball1234',
  'princess1234',
  'sunshine1234',
]);

export interface PasswordRuleResult {
  id: 'length' | 'maxLength' | 'notCommon' | 'noEmail';
  label: string;
  passed: boolean;
}

export function evaluatePasswordPolicy(password: string, email: string): PasswordRuleResult[] {
  const lowerPassword = password.toLowerCase();
  const trimmedEmail = email.trim().toLowerCase();
  const atIndex = trimmedEmail.indexOf('@');
  const localPart = atIndex >= 3 ? trimmedEmail.slice(0, atIndex) : '';

  const containsEmail =
    trimmedEmail.length > 0 &&
    (lowerPassword.includes(trimmedEmail) ||
      (localPart.length >= 3 && lowerPassword.includes(localPart)));

  return [
    {
      id: 'length',
      label: `At least ${MIN_PASSWORD_LENGTH} characters`,
      passed: password.length >= MIN_PASSWORD_LENGTH,
    },
    {
      id: 'maxLength',
      label: `At most ${MAX_PASSWORD_LENGTH} characters`,
      passed: password.length <= MAX_PASSWORD_LENGTH,
    },
    {
      id: 'notCommon',
      label: 'Not a common weak password',
      passed: password.length > 0 && !COMMON_PASSWORDS.has(lowerPassword),
    },
    {
      id: 'noEmail',
      label: 'Does not contain your email or username',
      passed: password.length > 0 && !containsEmail,
    },
  ];
}

export function isPasswordPolicySatisfied(password: string, email: string): boolean {
  return evaluatePasswordPolicy(password, email).every((rule) => rule.passed);
}
