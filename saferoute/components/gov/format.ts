import type { MessageKey, Translate } from "@/lib/i18n";
import type { GovPeriod, GovReportStatus, GovTrendBucket } from "@/types";

export const PERIODS = [
  { id: "4w", label: "4 weeks" },
  { id: "13w", label: "3 months" },
  { id: "12m", label: "1 year" },
  { id: "36m", label: "3 years" },
] as const satisfies Array<{ id: GovPeriod; label: MessageKey }>;

export const STATUS_LABELS = {
  new: "New",
  in_progress: "In progress",
  resolved: "Resolved",
} as const satisfies Record<GovReportStatus, MessageKey>;

export const KIND_LABELS = { violent: "Violent crime", property: "Property crime" } as const;
/** Colour-blind safe pair (checked); every chart also has a table. */
export const KIND_COLORS = { violent: "var(--color-brand)", property: "var(--color-locate)" } as const;

export const count = (n: number) => n.toLocaleString("en-IN");

function utcDay(iso: string, t: Translate, options: Intl.DateTimeFormatOptions): string {
  return new Date(`${iso}T00:00:00Z`).toLocaleDateString(t.locale, { ...options, timeZone: "UTC" });
}

/** "2026-12-25" -> "25 Dec 2026". */
export function formatDay(iso: string, t: Translate, year = true): string {
  return utcDay(iso, t, { day: "numeric", month: "short", ...(year ? { year: "numeric" } : {}) });
}

/** An instant in the reader's time zone: "25 Dec 2026, 4:30 pm". */
export function formatTime(iso: string, t: Translate): string {
  return new Date(iso).toLocaleString(t.locale, { day: "numeric", month: "short", year: "numeric", hour: "numeric", minute: "2-digit" });
}

export function bucketLabel(b: GovTrendBucket, weekly: boolean, t: Translate): string {
  if (weekly) return `${formatDay(b.from, t, false)} – ${formatDay(b.to, t)}`;
  return utcDay(b.from, t, { month: "long", year: "numeric" });
}

export function bucketTick(b: GovTrendBucket, weekly: boolean, t: Translate): string {
  if (weekly) return formatDay(b.from, t, false);
  return utcDay(b.from, t, { month: "short", year: "2-digit" });
}
