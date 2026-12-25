import type { GovPeriod, GovReportStatus, GovTrendBucket } from "@/types";

export const PERIODS: Array<{ id: GovPeriod; label: string }> = [
  { id: "4w", label: "4 weeks" },
  { id: "13w", label: "3 months" },
  { id: "12m", label: "1 year" },
  { id: "36m", label: "3 years" },
];

export const STATUS_LABELS: Record<GovReportStatus, string> = {
  new: "New",
  in_progress: "In progress",
  resolved: "Resolved",
};

export const KIND_LABELS = { violent: "Violent crime", property: "Property crime" } as const;
/** Colour-blind safe pair (checked); every chart also has a table. */
export const KIND_COLORS = { violent: "var(--color-brand)", property: "var(--color-locate)" } as const;

export const count = (n: number) => n.toLocaleString("en-IN");

function format(date: Date, options: Intl.DateTimeFormatOptions): string {
  return date.toLocaleDateString("en-IN", options);
}

/** "2026-12-25" -> "25 Dec 2026". */
export function formatDay(iso: string, year = true): string {
  return format(new Date(`${iso}T00:00:00Z`), { day: "numeric", month: "short", ...(year ? { year: "numeric" } : {}), timeZone: "UTC" });
}

/** An instant in the reader's time zone: "25 Dec 2026, 4:30 pm". */
export function formatTime(iso: string): string {
  return new Date(iso).toLocaleString("en-IN", { day: "numeric", month: "short", year: "numeric", hour: "numeric", minute: "2-digit" });
}

export function bucketLabel(b: GovTrendBucket, weekly: boolean): string {
  if (weekly) return `${formatDay(b.from, false)} – ${formatDay(b.to)}`;
  return format(new Date(`${b.from}T00:00:00Z`), { month: "long", year: "numeric", timeZone: "UTC" });
}

export function bucketTick(b: GovTrendBucket, weekly: boolean): string {
  if (weekly) return formatDay(b.from, false);
  return format(new Date(`${b.from}T00:00:00Z`), { month: "short", year: "2-digit", timeZone: "UTC" });
}
