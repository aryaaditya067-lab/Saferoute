import { useT } from "@/lib/i18n";
import type { GovComplaints } from "@/types";
import { BarList, ChartCard } from "./charts";
import { formatDay } from "./format";

/** Neighbourhoods with the most complaints to BBMP, one list per kind. */
export function ComplaintsTab({ complaints }: { complaints: GovComplaints | null }) {
  const t = useT();
  if (!complaints) {
    return (
      <p className="rounded-[20px] border border-line bg-paper px-5 py-10 text-center text-[14px] text-ink-muted">
        {t("BBMP complaint data isn't available on this server.")}
      </p>
    );
  }
  return (
    <div>
      <p className="text-[14px] text-ink-soft">
        {t("Complaints to BBMP per km² per year, averaged within 700 m of each neighbourhood's centre. From {from} to {to}.", {
          from: formatDay(complaints.from, t),
          to: formatDay(complaints.to, t),
        })}
      </p>
      <div className="mt-4 grid gap-3 lg:grid-cols-3">
        {complaints.kinds.map((k) => (
          <ChartCard
            key={k.id}
            title={t.known(k.label)}
            hint={t("Typical for the city: {n} per km²", { n: k.cityMedian.toLocaleString(t.locale) })}
            table={{ head: [t("Area"), t("Per km² a year")], rows: k.areas.map((a) => [a.name, a.perKm2]) }}
          >
            <BarList
              unit={t("complaints per square kilometre a year")}
              rows={k.areas.map((a) => ({ id: a.name, label: a.name, parts: [{ kind: "property", value: Math.round(a.perKm2) }] }))}
            />
          </ChartCard>
        ))}
      </div>
      <p className="mt-3 text-[12.5px] text-ink-muted">{t("Source: {source}", { source: complaints.source })}</p>
    </div>
  );
}
