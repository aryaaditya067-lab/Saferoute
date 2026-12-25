"use client";

import { createContext, useContext } from "react";
import type { Translate } from "@/lib/i18n";

export type UserRole = "user" | "government";

export interface AuthUser {
  name: string;
  email: string;
  role: UserRole;
  /** Government officers only: the backend session behind the portal. */
  session?: { token: string; expiresAt: string };
}

/** Somebody who chose "Continue without signing in". */
export const GUEST: AuthUser = { name: "Guest", email: "guest@saferoute.app", role: "user" };

export function displayName(user: AuthUser, t: Translate): string {
  return user.email === GUEST.email ? t("Guest") : user.name;
}

/** Where to go after signing in: officers to their portal, unless they opened a shared trip. */
export function homeFor(role: UserRole, search: string): string {
  const params = new URLSearchParams(search);
  params.delete("role");
  const query = params.toString();
  if (role === "government" && !query) return "/gov";
  return query ? `/app?${query}` : "/app";
}

export interface AuthContextValue {
  user: AuthUser | null;
  ready: boolean;
  login: (user: AuthUser) => void;
  logout: () => void;
}

export const AuthContext = createContext<AuthContextValue>({
  user: null,
  ready: false,
  login: () => {},
  logout: () => {},
});

export function useAuth() {
  return useContext(AuthContext);
}

const STORAGE_KEY = "saferoute_user";

export function loadUser(): AuthUser | null {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return null;
    const user = JSON.parse(raw) as AuthUser;
    // An officer without a running session has to sign in again.
    if (user.role === "government" && !(Date.parse(user.session?.expiresAt ?? "") > Date.now())) return null;
    return user;
  } catch {
    return null;
  }
}

export function persistUser(user: AuthUser | null) {
  try {
    if (user) localStorage.setItem(STORAGE_KEY, JSON.stringify(user));
    else localStorage.removeItem(STORAGE_KEY);
  } catch {
    // Storage blocked.
  }
}
