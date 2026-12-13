import { z } from 'zod';
import { COMMON_PASSWORDS, MAX_PASSWORD_LENGTH, MIN_PASSWORD_LENGTH } from './passwordPolicy';

export const registerSchema = z
  .object({
    fullName: z
      .string()
      .trim()
      .min(2, 'Full name must be at least 2 characters')
      .max(150, 'Full name must not exceed 150 characters'),
    email: z
      .string()
      .trim()
      .min(1, 'Email is required')
      .email('Enter a valid email address')
      .max(255, 'Email must not exceed 255 characters'),
    password: z
      .string()
      .min(MIN_PASSWORD_LENGTH, `Password must be at least ${MIN_PASSWORD_LENGTH} characters`)
      .max(MAX_PASSWORD_LENGTH, `Password must not exceed ${MAX_PASSWORD_LENGTH} characters`),
  })
  .superRefine((data, ctx) => {
    const lowerPassword = data.password.toLowerCase();
    if (COMMON_PASSWORDS.has(lowerPassword)) {
      ctx.addIssue({
        code: z.ZodIssueCode.custom,
        path: ['password'],
        message: 'Password is too common; choose a stronger passphrase',
      });
    }
    const lowerEmail = data.email.trim().toLowerCase();
    const atIndex = lowerEmail.indexOf('@');
    const localPart = atIndex >= 3 ? lowerEmail.slice(0, atIndex) : '';
    if (
      lowerEmail.length > 0 &&
      (lowerPassword.includes(lowerEmail) ||
        (localPart.length >= 3 && lowerPassword.includes(localPart)))
    ) {
      ctx.addIssue({
        code: z.ZodIssueCode.custom,
        path: ['password'],
        message: 'Password must not contain your email or email username',
      });
    }
  });

export type RegisterFormValues = z.infer<typeof registerSchema>;

export const loginSchema = z.object({
  email: z
    .string()
    .trim()
    .min(1, 'Email is required')
    .email('Enter a valid email address')
    .max(255, 'Email must not exceed 255 characters'),
  password: z
    .string()
    .min(1, 'Password is required')
    .max(MAX_PASSWORD_LENGTH, `Password must not exceed ${MAX_PASSWORD_LENGTH} characters`),
});

export type LoginFormValues = z.infer<typeof loginSchema>;
