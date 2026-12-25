"use client";

import dynamic from "next/dynamic";
import { useT } from "@/lib/i18n";
import type { GovDashboard, GovReport } from "@/types";
import { BarList, Card, ChartCard, Tile, TrendChart } from "./charts";
import { bucketLabel, count, formatDay } from "./format";
import { ReportRow } from "./ReportsTab";

const GovMap = dynamic(() => import("./GovMap"), { ssr: false });
const FIRST_REPORTS = 4;

/** What citizens need from officials right now. */
export function ReportsSummary({ reports, onOpen, onShowAll }: { reports: GovReport[]; onOpen: (id: number) => void; onShowAll: () => void }) {
  const t = useT();
  const waiting = reports.filter((r) => r.status === "new");
  const working = reports.filter((r) => r.status === "in_progress");
  const resolved = reports.filter((r) => r.status === "resolved");
  return (
    <section aria-labelledby="gov-now">
      <h2 id="gov-now" className="text-[19px] font-semibold tracking-tight">{t("Citizen reports now")}</h2>
      <div className="mt-3 grid gap-3 lg:grid-cols-[1fr_2fr]">
        <div className="grid grid-cols-3 gap-3 lg:grid-cols-1">
          <Tile label={t("New")} value={waiting.length} />
          <Tile label={t("In progress")} value={working.length} />
          <Tile label={t("Resolved")} value={resolved.length} />
        </div>
        <Card
          title={t("Waiting for action")}
          hint={t("Reported by the most people first")}
          action={
            <button type="button" onClick={onShowAll} className="h-8 shrink-0 rounded-lg px-2 text-[13px] font-medium text-locate hover:bg-cream">
              {t("All reports")}
            </button>
          }
        >
          {waiting.length === 0 ? (
            <p className="py-8 text-center text-[14px] text-ink-muted">
              {reports.length === 0 ? t("No citizen reports yet.") : t("Nothing new. Every report has been picked up.")}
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
  const t = useT();
  return (
    <div className="flex flex-col gap-3">
      <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
        <Tile label={t("Crimes reported")} value={d.total} />
        <Tile label={t("Violent")} value={d.violent} dot="violent" />
        <Tile label={t("Property")} value={d.property} dot="property" />
        <Tile label={t("Areas affected")} value={d.areaCount} />
      </div>

      {d.total > 0 && (
        <>
          <ChartCard
            title={d.weekly ? t("Crimes per week") : t("Crimes per month")}
            hint={t("{from} to {to}", { from: formatDay(d.from, t), to: formatDay(d.to, t) })}
            legend
            table={{
              head: [d.weekly ? t("Week") : t("Month"), t("Violent"), t("Property"), t("Total")],
              rows: d.trend.toReversed().map((b) => [bucketLabel(b, d.weekly, t), b.violent, b.property, b.violent + b.property]),
            }}
          >
            <TrendChart buckets={d.trend} weekly={d.weekly} />
          </ChartCard>

          <div className="grid gap-3 lg:grid-cols-2">
            <ChartCard
              title={t("Areas with the most crimes")}
              hint={t("Select an area to read its reports")}
              legend
              table={{
                head: [t("Area"), t("Violent"), t("Property"), t("Total")],
                rows: d.areas.map((a) => [a.name, a.violent, a.property, a.violent + a.property]),
              }}
            >
              <BarList
                unit={t("crimes")}
                selectLabel={t("Show the reports")}
                onSelect={(row) => onOpenArea(row.id)}
                rows={d.areas.map((a) => ({
                  id: a.name,
                  label: a.name,
                  parts: [{ kind: "violent", value: a.violent }, { kind: "property", value: a.property }],
                  detail: t("{violent} violent, {property} property · most often {type}", {
                    violent: a.violent,
                    property: a.property,
                    type: t.known(a.topType).toLowerCase(),
                  }),
                }))}
              />
            </ChartCard>
            <ChartCard
              title={t("Types of crime")}
              hint={t("Select a type to read its reports")}
              legend
              table={{ head: [t("Type"), t("Crimes")], rows: d.byType.map((k) => [t.known(k.label), k.count]) }}
            >
              <BarList
                unit={t("crimes")}
                selectLabel={t("Show the reports")}
                onSelect={(row) => onOpenType(row.id)}
                rows={d.byType.map((k) => ({
                  id: k.type,
                  label: t.known(k.label),
                  parts: [{ kind: k.category, value: k.count }],
                  detail: t("{percent}% of {total} crimes", { percent: Math.round((k.count / d.total) * 100), total: count(d.total) }),
                }))}
              />
            </ChartCard>
          </div>
        </>
      )}

      <Card
        title={t("Map")}
        hint={t("Dark circles count the crimes in the news around a neighbourhood; purple rings are open citizen reports. Select one to open it.")}
      >
        <div className="mt-3 h-[26rem] overflow-hidden rounded-2xl border border-line">
          <GovMap incidents={d.incidents} reports={reports} onOpenReport={onOpenReport} onOpenArea={onOpenArea} />
        </div>
      </Card>
      <p className="text-[12.5px] text-ink-muted">{t.known(d.sourceNote)}</p>
    </div>
  );
}
