"use client";

import { LogOut, Map as MapIcon, RefreshCw } from "lucide-react";
import Link from "next/link";
import { useMemo, useState, type ReactNode } from "react";
import { LanguageSwitcher } from "@/components/ui/LanguageSwitcher";
import { LogoMark } from "@/components/ui/Logo";
import { Spinner } from "@/components/ui/Spinner";
import { useT } from "@/lib/i18n";
import { fetchGovComplaints, fetchGovDashboard, fetchGovReports } from "@/services/gov";
import type { GovPeriod, GovReport } from "@/types";
import { ComplaintsTab } from "./ComplaintsTab";
import { formatTime, PERIODS } from "./format";
import { NewsTab, type NewsFilter } from "./NewsTab";
import { CrimeOverview, ReportsSummary } from "./Overview";
import { ReportDetail } from "./ReportDetail";
import { ReportsTab } from "./ReportsTab";
import { useGovData } from "./useGovData";

type Tab = "overview" | "reports" | "news" | "complaints";
const NO_REPORTS: GovReport[] = [];
const ALL_NEWS: NewsFilter = { type: "all", text: "" };

export function GovPortal({ officer, token, onSignOut }: {
  officer: { name: string; email: string };
  token: string;
  onSignOut: () => void;
}) {
  const t = useT();
  const [tab, setTab] = useState<Tab>("overview");
  const [period, setPeriod] = useState<GovPeriod>("13w");
  const [news, setNews] = useState<NewsFilter>(ALL_NEWS);
  const [openId, setOpenId] = useState<number | null>(null);
  const [round, setRound] = useState(0);

  const dashboard = useGovData(`${period}|${round}`, (signal) => fetchGovDashboard(period, { token, signal }), onSignOut);
  const reports = useGovData(`${round}`, (signal) => fetchGovReports({ token, signal }), onSignOut);
  const complaints = useGovData("once", (signal) => fetchGovComplaints({ token, signal }), onSignOut);

  const allReports = reports.data ?? NO_REPORTS;
  // Same array while the reports stay the same, so the map isn't redrawn on every render.
  const openReports = useMemo(() => allReports.filter((r) => r.status !== "resolved"), [allReports]);
  const waiting = allReports.filter((r) => r.status === "new").length;
  const opened = openId === null ? undefined : allReports.find((r) => r.id === openId);
  const refreshing = dashboard.loading || reports.loading;

  function show(next: Tab) {
    setTab(next);
    window.scrollTo({ top: 0, behavior: "instant" });
  }

  function showNews(filter: Partial<NewsFilter>) {
    setNews({ ...ALL_NEWS, ...filter });
    show("news");
  }

  const tabs: Array<{ id: Tab; label: string; badge?: number }> = [
    { id: "overview", label: t("Overview") },
    { id: "reports", label: t("Citizen reports"), badge: waiting },
    { id: "news", label: t("Crime news") },
    { id: "complaints", label: t("BBMP complaints") },
  ];

  const periodRow = (
    <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
      <div role="group" aria-label={t("Period")} className="flex gap-1 rounded-xl bg-cream-deep/70 p-1">
        {PERIODS.map((p) => (
          <button
            key={p.id}
            type="button"
            aria-pressed={period === p.id}
            onClick={() => setPeriod(p.id)}
            className={`h-8 rounded-lg px-3 text-[13px] font-medium ${period === p.id ? "bg-paper text-ink shadow-[0_1px_2px_rgb(0_0_0/0.1)]" : "text-ink-soft hover:text-ink"}`}
          >
            {t(p.label)}
          </button>
        ))}
      </div>
      {dashboard.data?.lastUpdatedAt && (
        <span className="text-[12.5px] text-ink-muted">{t("News last checked {time}", { time: formatTime(dashboard.data.lastUpdatedAt, t) })}</span>
      )}
    </div>
  );

  const historyNote = dashboard.data?.historyLoading && (
    <p className="rounded-xl bg-brand-soft px-3.5 py-2.5 text-[13px] text-[#7a3706]">
      {t("Older crime news is still being loaded, so earlier weeks and months will show more crimes later. Don't read a rise into this chart yet.")}
    </p>
  );

  return (
    <div className="min-h-dvh bg-cream text-ink">
      <header className="sticky top-0 z-[1100] border-b border-line bg-paper/90 backdrop-blur-md">
        <div className="mx-auto flex h-14 max-w-6xl items-center gap-2.5 px-4 sm:px-6">
          <LogoMark size={28} />
          <h1 className="text-[15px] leading-tight font-semibold tracking-tight sm:text-[16px]">
            <span className="max-sm:hidden">SafeRoute </span>{t("Government Portal")}
          </h1>
          <div className="ml-auto flex items-center gap-1 text-[13px]">
            <span className="mr-1.5 hidden text-right leading-tight md:block">
              <span className="block font-medium">{officer.name}</span>
              <span className="block text-[12px] text-ink-muted">{officer.email}</span>
            </span>
            <LanguageSwitcher compact className="h-9 min-w-9 rounded-lg font-medium text-ink-soft hover:bg-cream-deep hover:text-ink md:px-2" />
            <HeaderButton label={t("Refresh")} onClick={() => setRound((n) => n + 1)}>
              <RefreshCw className={`size-4 ${refreshing ? "animate-spin motion-reduce:animate-none" : ""}`} aria-hidden="true" />
            </HeaderButton>
            <Link href="/app" title={t("Public map")} aria-label={t("Public map")} className="inline-flex size-9 items-center justify-center rounded-lg text-ink-soft hover:bg-cream-deep hover:text-ink">
              <MapIcon className="size-4" aria-hidden="true" />
            </Link>
            <HeaderButton label={t("Sign out")} onClick={onSignOut}>
              <LogOut className="size-4" aria-hidden="true" />
            </HeaderButton>
          </div>
        </div>
        <nav aria-label={t("Portal")} className="mx-auto [scrollbar-width:none] flex max-w-6xl gap-1 overflow-x-auto px-2 sm:px-4">
          {tabs.map((item) => (
            <button
              key={item.id}
              type="button"
              aria-current={tab === item.id ? "page" : undefined}
              onClick={() => show(item.id)}
              className={`flex h-11 shrink-0 items-center gap-1.5 border-b-2 px-2.5 text-[14px] font-medium outline-offset-[-3px] ${
                tab === item.id ? "border-brand text-ink" : "border-transparent text-ink-muted hover:text-ink"
              }`}
            >
              {item.label}
              {!!item.badge && (
                <span className="rounded-full bg-brand-soft px-1.5 text-[12px] font-semibold text-[#9a4508] tabular-nums">
                  {item.badge}
                  <span className="sr-only"> {t("new")}</span>
                </span>
              )}
            </button>
          ))}
        </nav>
      </header>

      <main className="mx-auto max-w-6xl px-4 py-6 sm:px-6">
        {tab === "overview" && (
          <div className="flex flex-col gap-8">
            <Loaded state={reports} onRetry={() => setRound((n) => n + 1)}>
              <ReportsSummary reports={allReports} onOpen={setOpenId} onShowAll={() => show("reports")} />
            </Loaded>
            <section aria-labelledby="gov-crime" className="flex flex-col gap-3">
              <h2 id="gov-crime" className="text-[19px] font-semibold tracking-tight">{t("Crime in the news")}</h2>
              {periodRow}
              {historyNote}
              <Loaded state={dashboard} onRetry={() => setRound((n) => n + 1)}>
                {dashboard.data && (
                  <CrimeOverview
                    dashboard={dashboard.data}
                    reports={openReports}
                    onOpenReport={setOpenId}
                    onOpenArea={(text) => showNews({ text })}
                    onOpenType={(type) => showNews({ type })}
                  />
                )}
              </Loaded>
            </section>
          </div>
        )}
        {tab === "reports" && (
          <Loaded state={reports} onRetry={() => setRound((n) => n + 1)}>
            <ReportsTab reports={allReports} onOpen={setOpenId} />
          </Loaded>
        )}
        {tab === "news" && (
          <div className="flex flex-col gap-3">
            {periodRow}
            <Loaded state={dashboard} onRetry={() => setRound((n) => n + 1)}>
              {dashboard.data && <NewsTab dashboard={dashboard.data} filter={news} onFilter={setNews} />}
            </Loaded>
          </div>
        )}
        {tab === "complaints" && (
          <Loaded state={complaints}>
            <ComplaintsTab complaints={complaints.data ?? null} />
          </Loaded>
        )}
      </main>

      {opened && (
        <ReportDetail
          key={opened.id}
          report={opened}
          token={token}
          onClose={() => setOpenId(null)}
          onSaved={(updated) => {
            reports.setData(allReports.map((r) => (r.id === updated.id ? updated : r)));
            setOpenId(null);
            setRound((n) => n + 1);
          }}
        />
      )}
    </div>
  );
}

function HeaderButton({ label, onClick, children }: { label: string; onClick: () => void; children: ReactNode }) {
  return (
    <button
      type="button"
      onClick={onClick}
      title={label}
      aria-label={label}
      className="inline-flex size-9 items-center justify-center rounded-lg text-ink-soft hover:bg-cream-deep hover:text-ink"
    >
      {children}
    </button>
  );
}

/** Spinner before the first answer, then the content (dimmed while it is out of date), and any error above it. */
function Loaded({ state, onRetry, children }: {
  state: { data: unknown; error: string | null; loading: boolean };
  onRetry?: () => void;
  children: ReactNode;
}) {
  const t = useT();
  const loaded = state.data !== undefined;
  return (
    <div aria-busy={state.loading}>
      {state.error && !state.loading && (
        <div role="alert" className="mb-3 flex flex-wrap items-center gap-3 rounded-xl bg-danger-soft px-3.5 py-2.5 text-[13px] text-danger">
          {t.known(state.error)}
          {onRetry && (
            <button type="button" onClick={onRetry} className="font-semibold underline underline-offset-2">{t("Try again")}</button>
          )}
        </div>
      )}
      {loaded ? (
        <div className={`transition-opacity ${state.loading || state.error ? "opacity-60" : ""}`}>{children}</div>
      ) : (
        state.loading && (
          <div className="flex items-center justify-center gap-2 py-16 text-[14px] text-ink-muted">
            <Spinner /> {t("Loading…")}
          </div>
        )
      )}
    </div>
  );
}
