"use client";

import { Building2 } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect } from "react";
import { GovPortal } from "@/components/gov/GovPortal";
import { displayName, useAuth } from "@/lib/auth";
import { useT } from "@/lib/i18n";

export default function GovPage() {
  const t = useT();
  const { user, ready, logout } = useAuth();
  const router = useRouter();

  useEffect(() => {
    if (ready && !user) router.replace("/login?role=government");
  }, [ready, user, router]);

  if (!ready || !user) return null;

  if (user.role !== "government" || !user.session) {
    return (
      <main className="flex min-h-dvh items-center justify-center bg-cream px-4 text-ink">
        <div className="w-full max-w-sm rounded-[24px] border border-line bg-paper p-7 text-center">
          <Building2 className="mx-auto size-8 text-ink-muted" aria-hidden="true" />
          <h1 className="mt-3 text-[19px] font-semibold tracking-tight">{t("Government Portal")}</h1>
          <p className="mt-1.5 text-[14px] leading-relaxed text-ink-muted">
            {t("This page is for government officers. You're signed in as {name}.", { name: displayName(user, t) })}
          </p>
          <button
            type="button"
            onClick={logout}
            className="mt-5 h-11 w-full rounded-xl bg-brand text-[14px] font-semibold text-white transition-colors hover:bg-brand-strong"
          >
            {t("Sign in as an officer")}
          </button>
          <Link href="/app" className="mt-3 inline-block text-[14px] font-medium text-ink-soft hover:text-brand">
            {t("Back to the map")}
          </Link>
        </div>
      </main>
    );
  }

  return <GovPortal officer={user} token={user.session.token} onSignOut={logout} />;
}
