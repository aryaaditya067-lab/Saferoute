"use client";

import { ChevronRight, Download } from "lucide-react";
import { useState } from "react";
import { downloadCsv } from "@/lib/csv";
import { formatCoordinates } from "@/lib/geo";
import { useT } from "@/lib/i18n";
import { categoryEmoji, REPORT_CATEGORIES } from "@/services/community";
import type { GovReport, GovReportStatus, ReportCategory } from "@/types";
import { formatDay, formatTime, STATUS_LABELS } from "./format";
import { StatusBadge } from "./StatusBadge";

export const controlStyle =
  "h-10 rounded-xl border border-line-strong bg-paper px-3 text-[14px] text-ink outline-none focus-visible:border-brand";

export function DownloadButton({ onClick, disabled }: { onClick: () => void; disabled: boolean }) {
  const t = useT();
  return (
    <button
      type="button"
      onClick={onClick}
      disabled={disabled}
      className="ml-auto inline-flex h-10 items-center gap-1.5 rounded-xl border border-line-strong bg-paper px-3 text-[14px] font-medium text-ink hover:bg-cream disabled:opacity-50"
    >
      <Download className="size-4" aria-hidden="true" />
      {t("Download CSV")}
    </button>
  );
}

export function ReportRow({ report, onOpen }: { report: GovReport; onOpen: (id: number) => void }) {
  const t = useT();
  return (
    <button type="button" onClick={() => onOpen(report.id)} className="flex w-full items-center gap-3 px-4 py-3 text-left hover:bg-cream sm:px-5">
      <span className="text-xl leading-none" aria-hidden="true">{categoryEmoji(report.category)}</span>
      <span className="min-w-0 flex-1">
        <span className="block text-[14px] font-medium text-ink">
          {t.known(report.categoryLabel)}
          <span className="font-normal text-ink-soft"> · {report.area ?? formatCoordinates(report)}</span>
        </span>
        <span className="block truncate text-[12.5px] text-ink-muted">
          {t(report.reporters === 1 ? "{n} person" : "{n} people", { n: report.reporters })} · {t("latest {date}", { date: formatDay(report.latestAt.slice(0, 10), t) })}
          {report.confirmed && report.status !== "resolved" && ` · ${t("affects routes")}`}
          {report.notes[0] && ` · “${report.notes[0]}”`}
        </span>
      </span>
      <StatusBadge status={report.status} />
      <ChevronRight className="hidden size-4 shrink-0 text-ink-muted sm:block" aria-hidden="true" />
    </button>
  );
}

type StatusFilter = "open" | "all" | GovReportStatus;

export function ReportsTab({ reports, onOpen }: { reports: GovReport[]; onOpen: (id: number) => void }) {
  const t = useT();
  const [status, setStatus] = useState<StatusFilter>("open");
  const [category, setCategory] = useState<ReportCategory | "all">("all");

  const inCategory = reports.filter((r) => category === "all" || r.category === category);
  const matches = (r: GovReport, f: StatusFilter) => f === "all" || (f === "open" ? r.status !== "resolved" : r.status === f);
  const shown = inCategory.filter((r) => matches(r, status));
  const filters: Array<{ id: StatusFilter; label: string }> = [
    { id: "open", label: t("All open") },
    { id: "new", label: t("New") },
    { id: "in_progress", label: t("In progress") },
    { id: "resolved", label: t("Resolved") },
    { id: "all", label: t("All") },
  ];

  function download() {
    downloadCsv(
      "saferoute-citizen-reports.csv",
      [
        t("Id"), t("Type"), t("Area"), t("Latitude"), t("Longitude"), t("Status"), t("People"), t("Reports"), t("First report"), t("Latest report"),
        t("What people wrote"), t("Last action"), t("Officer"), t("Officer email"), t("Action time"),
      ],
      shown.map((r) => [
        r.id, t.known(r.categoryLabel), r.area, r.lat, r.lng, t(STATUS_LABELS[r.status]), r.reporters, r.reportCount,
        formatTime(r.firstAt, t), formatTime(r.latestAt, t), r.notes.join(" | "),
        r.history[0]?.note ?? null, r.history[0]?.officerName ?? null, r.history[0]?.officerEmail ?? null,
        r.history[0] ? formatTime(r.history[0].at, t) : null,
      ]),
    );
  }

  return (
    <div>
      <div className="flex flex-wrap items-center gap-2">
        <div role="group" aria-label={t("Status")} className="flex flex-wrap gap-1 rounded-xl bg-cream-deep/70 p-1">
          {filters.map((f) => (
            <button
              key={f.id}
              type="button"
              aria-pressed={status === f.id}
              onClick={() => setStatus(f.id)}
              className={`h-8 rounded-lg px-2.5 text-[13px] font-medium ${status === f.id ? "bg-paper text-ink shadow-[0_1px_2px_rgb(0_0_0/0.1)]" : "text-ink-soft hover:text-ink"}`}
            >
              {f.label} <span className="text-ink-muted tabular-nums">{inCategory.filter((r) => matches(r, f.id)).length}</span>
            </button>
          ))}
        </div>
        <select aria-label={t("Type")} value={category} onChange={(e) => setCategory(e.target.value as ReportCategory | "all")} className={controlStyle}>
          <option value="all">{t("All types")}</option>
          {REPORT_CATEGORIES.map((c) => (
            <option key={c.id} value={c.id}>{t(c.label)}</option>
          ))}
        </select>
        <DownloadButton onClick={download} disabled={shown.length === 0} />
      </div>

      {shown.length === 0 ? (
        <p className="mt-4 rounded-[20px] border border-line bg-paper px-5 py-10 text-center text-[14px] text-ink-muted">
          {reports.length === 0
            ? t("No citizen reports yet. They appear here as soon as somebody reports a problem on the SafeRoute map.")
            : t("No reports match these filters.")}
        </p>
      ) : (
        <ul className="mt-4 divide-y divide-line overflow-hidden rounded-[20px] border border-line bg-paper">
          {shown.map((r) => (
            <li key={r.id}>
              <ReportRow report={r} onOpen={onOpen} />
            </li>
          ))}
        </ul>
      )}
      <p className="mt-3 text-[12.5px] text-ink-muted">
        {t("Reported by SafeRoute users and not verified. New reports nobody acts on drop off the list after 60 days.")}
      </p>
    </div>
  );
}
