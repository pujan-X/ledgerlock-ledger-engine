import { createContext, useContext } from 'react';
import type {
  LoginRequest,
  RegisterRequest,
  RegistrationResponse,
  UserResponse,
} from '../../api/client';

export interface AuthContextValue {
  user: UserResponse | null;
  isAuthenticated: boolean;
  isAdmin: boolean;
  isBootstrapping: boolean;
  sessionExpiredNotice: string | null;
  login: (credentials: LoginRequest) => Promise<UserResponse>;
  register: (payload: RegisterRequest) => Promise<RegistrationResponse>;
  logout: () => Promise<void>;
  clearSessionExpiredNotice: () => void;
}

export const AuthContext = createContext<AuthContextValue | null>(null);

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error('useAuth must be used within AuthProvider');
  }
  return ctx;
}
