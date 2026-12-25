"use client";

import dynamic from "next/dynamic";
import type { GovDashboard, GovReport } from "@/types";
import { BarList, Card, ChartCard, Tile, TrendChart } from "./charts";
import { bucketLabel, count, formatDay } from "./format";
import { ReportRow } from "./ReportsTab";

const GovMap = dynamic(() => import("./GovMap"), { ssr: false });
const FIRST_REPORTS = 4;

/** What citizens need from officials right now. */
export function ReportsSummary({ reports, onOpen, onShowAll }: { reports: GovReport[]; onOpen: (id: number) => void; onShowAll: () => void }) {
  const waiting = reports.filter((r) => r.status === "new");
  const working = reports.filter((r) => r.status === "in_progress");
  const resolved = reports.filter((r) => r.status === "resolved");
  return (
    <section aria-labelledby="gov-now">
      <h2 id="gov-now" className="text-[19px] font-semibold tracking-tight">Citizen reports now</h2>
      <div className="mt-3 grid gap-3 lg:grid-cols-[1fr_2fr]">
        <div className="grid grid-cols-3 gap-3 lg:grid-cols-1">
          <Tile label="New" value={waiting.length} />
          <Tile label="In progress" value={working.length} />
          <Tile label="Resolved" value={resolved.length} />
        </div>
        <Card
          title="Waiting for action"
          hint="Reported by the most people first"
          action={
            <button type="button" onClick={onShowAll} className="h-8 shrink-0 rounded-lg px-2 text-[13px] font-medium text-locate hover:bg-cream">
              All reports
            </button>
          }
        >
          {waiting.length === 0 ? (
            <p className="py-8 text-center text-[14px] text-ink-muted">
              {reports.length === 0 ? "No citizen reports yet." : "Nothing new. Every report has been picked up."}
            </p>
          ) : (
            <ul className="-mx-4 mt-2 divide-y divide-line border-t border-line sm:-mx-5">
              {waiting.slice(0, FIRST_REPORTS).map((r) => (
                <li key={r.id}>
                  <ReportRow report={r} onOpen={onOpen} />
                </li>
              ))}
            </ul>
          )}
        </Card>
      </div>
    </section>
  );
}

/** Crimes in the news for the chosen period. */
export function CrimeOverview({ dashboard: d, reports, onOpenReport, onOpenArea, onOpenType }: {
  dashboard: GovDashboard;
  reports: GovReport[];
  onOpenReport: (id: number) => void;
  onOpenArea: (locality: string) => void;
  onOpenType: (type: string) => void;
}) {
  return (
    <div className="flex flex-col gap-3">
      <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
        <Tile label="Crimes reported" value={d.total} />
        <Tile label="Violent" value={d.violent} dot="violent" />
        <Tile label="Property" value={d.property} dot="property" />
        <Tile label="Areas affected" value={d.areaCount} />
      </div>

      {d.total > 0 && (
        <>
          <ChartCard
            title={d.weekly ? "Crimes per week" : "Crimes per month"}
            hint={`${formatDay(d.from)} to ${formatDay(d.to)}`}
            legend
            table={{
              head: [d.weekly ? "Week" : "Month", "Violent", "Property", "Total"],
              rows: d.trend.toReversed().map((b) => [bucketLabel(b, d.weekly), b.violent, b.property, b.violent + b.property]),
            }}
          >
            <TrendChart buckets={d.trend} weekly={d.weekly} />
          </ChartCard>

          <div className="grid gap-3 lg:grid-cols-2">
            <ChartCard
              title="Areas with the most crimes"
              hint="Select an area to read its reports"
              legend
              table={{
                head: ["Area", "Violent", "Property", "Total"],
                rows: d.areas.map((a) => [a.name, a.violent, a.property, a.violent + a.property]),
              }}
            >
              <BarList
                unit="crimes"
                selectLabel="Show the reports"
                onSelect={(row) => onOpenArea(row.id)}
                rows={d.areas.map((a) => ({
                  id: a.name,
                  label: a.name,
                  parts: [{ kind: "violent", value: a.violent }, { kind: "property", value: a.property }],
                  detail: `${a.violent} violent, ${a.property} property · most often ${a.topType.toLowerCase()}`,
                }))}
              />
            </ChartCard>
            <ChartCard
              title="Types of crime"
              hint="Select a type to read its reports"
              legend
              table={{ head: ["Type", "Crimes"], rows: d.byType.map((t) => [t.label, t.count]) }}
            >
              <BarList
                unit="crimes"
                selectLabel="Show the reports"
                onSelect={(row) => onOpenType(row.id)}
                rows={d.byType.map((t) => ({
                  id: t.type,
                  label: t.label,
                  parts: [{ kind: t.category, value: t.count }],
                  detail: `${Math.round((t.count / d.total) * 100)}% of ${count(d.total)} crimes`,
                }))}
              />
            </ChartCard>
          </div>
        </>
      )}

      <Card
        title="Map"
        hint="Dark circles count the crimes in the news around a neighbourhood; purple rings are open citizen reports. Select one to open it."
      >
        <div className="mt-3 h-[26rem] overflow-hidden rounded-2xl border border-line">
          <GovMap incidents={d.incidents} reports={reports} onOpenReport={onOpenReport} onOpenArea={onOpenArea} />
        </div>
      </Card>
      <p className="text-[12.5px] text-ink-muted">{d.sourceNote}</p>
    </div>
  );
}
