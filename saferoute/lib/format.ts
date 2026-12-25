import type { Translate } from "@/lib/i18n";

export function formatDistance(meters: number, t: Translate): string {
  if (!Number.isFinite(meters) || meters < 0) return "—";
  if (meters < 1000) return t("{n} m", { n: Math.max(1, Math.round(meters / 10) * 10) });
  if (meters < 100_000) return t("{n} km", { n: (meters / 1000).toFixed(1) });
  return t("{n} km", { n: Math.round(meters / 1000).toLocaleString(t.locale) });
}

export function formatDuration(seconds: number, t: Translate): string {
  if (!Number.isFinite(seconds) || seconds < 0) return "—";
  const totalMinutes = Math.round(seconds / 60);
  if (totalMinutes < 1) return t("< 1 min");
  if (totalMinutes < 60) return t("{n} min", { n: totalMinutes });
  const days = Math.floor(totalMinutes / 1440);
  const hours = Math.floor((totalMinutes % 1440) / 60);
  const minutes = totalMinutes % 60;
  const parts: string[] = [];
  if (days) parts.push(t("{n} d", { n: days }));
  if (hours) parts.push(hours === 1 ? t("1 h") : t("{n} h", { n: hours }));
  if (minutes && !days) parts.push(t("{n} min", { n: minutes }));
  return parts.join(" ");
}

export function formatArrival(seconds: number, from: Date, t: Translate): string {
  const arrival = new Date(from.getTime() + seconds * 1000);
  return arrival.toLocaleTimeString(t.locale, { hour: "numeric", minute: "2-digit" });
}
