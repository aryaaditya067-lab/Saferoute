"use client";

import { ExternalLink, Search } from "lucide-react";
import { useState } from "react";
import { downloadCsv } from "@/lib/csv";
import { useT } from "@/lib/i18n";
import type { GovDashboard, Incident } from "@/types";
import { count, formatDay, KIND_COLORS, KIND_LABELS } from "./format";
import { controlStyle, DownloadButton } from "./ReportsTab";

export interface NewsFilter {
  /** A crime type id, or "all". */
  type: string;
  text: string;
}

const PAGE = 50;

function matches(i: Incident, filter: NewsFilter): boolean {
  if (filter.type !== "all" && i.crimeType !== filter.type) return false;
  const text = filter.text.trim().toLowerCase();
  return !text || i.locality.toLowerCase().includes(text) || i.headline.toLowerCase().includes(text);
}

/** Every crime report behind the overview's numbers, with its source article. */
export function NewsTab({ dashboard, filter, onFilter }: {
  dashboard: GovDashboard;
  filter: NewsFilter;
  onFilter: (next: NewsFilter) => void;
}) {
  const t = useT();
  const [limit, setLimit] = useState(PAGE);
  const found = dashboard.incidents.filter((i) => matches(i, filter));
  const change = (next: Partial<NewsFilter>) => {
    setLimit(PAGE);
    onFilter({ ...filter, ...next });
  };

  function download() {
    downloadCsv(
      `saferoute-crime-news-${dashboard.from}-to-${dashboard.to}.csv`,
      [t("Date"), t("Type"), t("Category"), t("Area"), t("Headline"), t("Source"), t("Link")],
      found.map((i) => [i.occurredOn, t.known(i.crimeLabel), t(KIND_LABELS[i.category]), i.locality, i.headline, i.sources[0]?.site ?? null, i.sources[0]?.url ?? null]),
    );
  }

  return (
    <div>
      <div className="flex flex-wrap items-center gap-2">
        <div className="relative w-full sm:w-72">
          <Search className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-ink-muted" aria-hidden="true" />
          <input
            type="search"
            value={filter.text}
            onChange={(e) => change({ text: e.target.value })}
            placeholder={t("Area or headline")}
            aria-label={t("Search by area or headline")}
            className={`${controlStyle} w-full pl-9`}
          />
        </div>
        <select aria-label={t("Crime type")} value={filter.type} onChange={(e) => change({ type: e.target.value })} className={controlStyle}>
          <option value="all">{t("All crime types")}</option>
          {filter.type !== "all" && !dashboard.byType.some((kind) => kind.type === filter.type) && <option value={filter.type}>{filter.type.replaceAll("_", " ")}</option>}
          {dashboard.byType.map((kind) => (
            <option key={kind.type} value={kind.type}>{t.known(kind.label)} ({count(kind.count)})</option>
          ))}
        </select>
        <DownloadButton onClick={download} disabled={found.length === 0} />
      </div>
      <p className="mt-3 text-[13px] text-ink-muted" role="status">
        {t(found.length === 1 ? "{n} crime from {from} to {to}" : "{n} crimes from {from} to {to}", {
          n: count(found.length),
          from: formatDay(dashboard.from, t),
          to: formatDay(dashboard.to, t),
        })}
        {dashboard.total > dashboard.incidents.length &&
          ` ${t("(searching the latest {n} of {total})", { n: count(dashboard.incidents.length), total: count(dashboard.total) })}`}
      </p>

      {found.length > 0 && (
        <ul className="mt-2 divide-y divide-line overflow-hidden rounded-[20px] border border-line bg-paper">
          {found.slice(0, limit).map((i) => (
            <li key={i.id} className="gap-4 px-4 py-3 text-[14px] sm:px-5 md:grid md:grid-cols-[6.5rem_9.5rem_9.5rem_1fr]">
              <span className="mr-3 text-ink-muted tabular-nums">{formatDay(i.occurredOn, t)}</span>
              <span className="mr-3 inline-flex items-center gap-1.5 self-start md:flex md:h-[1.5em]">
                <span className="size-2.5 shrink-0 rounded-[3px]" style={{ background: KIND_COLORS[i.category] }} title={t(KIND_LABELS[i.category])} aria-hidden="true" />
                {t.known(i.crimeLabel)}
              </span>
              <span className="text-ink-soft">{i.locality}</span>
              <span className="mt-1 block min-w-0 md:mt-0">
                {i.sources[0] ? (
                  <a href={i.sources[0].url} target="_blank" rel="noreferrer" className="text-ink hover:text-locate hover:underline">
                    {i.headline}
                    <ExternalLink className="ml-1 inline size-3.5 align-[-2px] text-ink-muted" aria-hidden="true" />
                  </a>
                ) : (
                  i.headline
                )}
                <span className="block text-[12.5px] text-ink-muted">
                  {i.sources[0]?.site}
                  {i.sources.length > 1 && ` ${t("and {n} more", { n: i.sources.length - 1 })}`}
                </span>
              </span>
            </li>
          ))}
        </ul>
      )}
      {found.length > limit && (
        <button
          type="button"
          onClick={() => setLimit((n) => n + PAGE)}
          className="mt-3 h-10 w-full rounded-xl border border-line-strong bg-paper text-[14px] font-medium hover:bg-cream"
        >
          {t("Show {n} more", { n: Math.min(PAGE, found.length - limit) })}
        </button>
      )}
      <p className="mt-3 text-[12.5px] text-ink-muted">{t.known(dashboard.sourceNote)}</p>
    </div>
  );
}
