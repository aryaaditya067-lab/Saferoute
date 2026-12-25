import type { GovComplaints } from "@/types";
import { BarList, ChartCard } from "./charts";
import { formatDay } from "./format";

/** Neighbourhoods with the most complaints to BBMP, one list per kind. */
export function ComplaintsTab({ complaints }: { complaints: GovComplaints | null }) {
  if (!complaints) {
    return (
      <p className="rounded-[20px] border border-line bg-paper px-5 py-10 text-center text-[14px] text-ink-muted">
        BBMP complaint data isn&apos;t available on this server.
      </p>
    );
  }
  return (
    <div>
      <p className="text-[14px] text-ink-soft">
        Complaints to BBMP per km² per year, averaged within 700 m of each neighbourhood&apos;s centre. From{" "}
        {formatDay(complaints.from)} to {formatDay(complaints.to)}.
      </p>
      <div className="mt-4 grid gap-3 lg:grid-cols-3">
        {complaints.kinds.map((k) => (
          <ChartCard
            key={k.id}
            title={k.label}
            hint={`Typical for the city: ${k.cityMedian.toLocaleString("en-IN")} per km²`}
            table={{ head: ["Area", "Per km² a year"], rows: k.areas.map((a) => [a.name, a.perKm2]) }}
          >
            <BarList
              unit="complaints per square kilometre a year"
              rows={k.areas.map((a) => ({ id: a.name, label: a.name, parts: [{ kind: "property", value: Math.round(a.perKm2) }] }))}
            />
          </ChartCard>
        ))}
      </div>
      <p className="mt-3 text-[12.5px] text-ink-muted">Source: {complaints.source}</p>
    </div>
  );
}
