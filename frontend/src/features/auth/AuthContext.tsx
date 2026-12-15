import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react';
import {
  apiClient,
  type LoginRequest,
  type RegisterRequest,
  type RegistrationResponse,
  type UserResponse,
} from '../../api/client';
import { AuthContext, type AuthContextValue } from './authContextValue';

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<UserResponse | null>(null);
  const [isBootstrapping, setIsBootstrapping] = useState<boolean>(() =>
    apiClient.hasRefreshToken(),
  );
  const [sessionExpiredNotice, setSessionExpiredNotice] = useState<string | null>(null);

  useEffect(() => {
    const unsubscribe = apiClient.subscribeSessionExpired(() => {
      setUser(null);
      setSessionExpiredNotice('Your session expired. Please sign in again to continue.');
    });
    return unsubscribe;
  }, []);

  useEffect(() => {
    if (!apiClient.hasRefreshToken()) {
      setIsBootstrapping(false);
      return;
    }

    let cancelled = false;
    // Uses apiClient's single-flight refresh lock so React StrictMode double-mounts never collide.
    apiClient
      .refreshSession()
      .then((auth) => {
        if (!cancelled) {
          setUser(auth.user ?? null);
        }
      })
      .catch(() => {
        if (!cancelled) {
          setUser(null);
        }
      })
      .finally(() => {
        if (!cancelled) {
          setIsBootstrapping(false);
        }
      });

    return () => {
      cancelled = true;
    };
  }, []);

  const login = useCallback(async (credentials: LoginRequest): Promise<UserResponse> => {
    const auth = await apiClient.login(credentials);
    if (!auth.user) {
      throw new Error('Authentication response did not include a user profile.');
    }
    setUser(auth.user);
    setSessionExpiredNotice(null);
    return auth.user;
  }, []);

  const register = useCallback(async (payload: RegisterRequest): Promise<RegistrationResponse> => {
    return apiClient.register(payload);
  }, []);

  const logout = useCallback(async (): Promise<void> => {
    setUser(null);
    setSessionExpiredNotice(null);
    await apiClient.logout();
  }, []);

  const clearSessionExpiredNotice = useCallback(() => {
    setSessionExpiredNotice(null);
  }, []);

  const value = useMemo<AuthContextValue>(() => {
    const isAuthenticated = user !== null;
    const isAdmin = user?.roles?.includes('ADMIN') ?? false;
    return {
      user,
      isAuthenticated,
      isAdmin,
      isBootstrapping,
      sessionExpiredNotice,
      login,
      register,
      logout,
      clearSessionExpiredNotice,
    };
  }, [
    user,
    isBootstrapping,
    sessionExpiredNotice,
    login,
    register,
    logout,
    clearSessionExpiredNotice,
  ]);

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}
