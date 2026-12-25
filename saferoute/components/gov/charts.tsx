"use client";

import { ChartColumn, Table2 } from "lucide-react";
import { useState, type KeyboardEvent, type ReactNode } from "react";
import { useT } from "@/lib/i18n";
import type { GovTrendBucket } from "@/types";
import { bucketLabel, bucketTick, count, KIND_COLORS, KIND_LABELS } from "./format";

type Kind = keyof typeof KIND_COLORS;

export function Card({ title, hint, action, children, className = "" }: {
  title: string;
  hint?: ReactNode;
  action?: ReactNode;
  children: ReactNode;
  className?: string;
}) {
  return (
    <section className={`min-w-0 rounded-[20px] border border-line bg-paper p-4 sm:p-5 ${className}`}>
      <div className="flex items-start justify-between gap-3">
        <div>
          <h3 className="text-[15px] font-semibold tracking-tight text-ink">{title}</h3>
          {hint && <p className="mt-0.5 text-[12.5px] leading-snug text-ink-muted">{hint}</p>}
        </div>
        {action}
      </div>
      {children}
    </section>
  );
}

/** A chart with the same numbers one tap away as a table. */
export function ChartCard({ title, hint, legend = false, table, children, className }: {
  title: string;
  hint?: ReactNode;
  /** Show what the violent/property colours mean. */
  legend?: boolean;
  table: { head: string[]; rows: Array<Array<string | number>> };
  children: ReactNode;
  className?: string;
}) {
  const t = useT();
  const [asTable, setAsTable] = useState(false);
  const Icon = asTable ? ChartColumn : Table2;
  return (
    <Card
      title={title}
      hint={hint}
      className={className}
      action={
        <button
          type="button"
          onClick={() => setAsTable((v) => !v)}
          className="inline-flex h-8 shrink-0 items-center gap-1.5 rounded-lg px-2 text-[12.5px] font-medium text-ink-soft hover:bg-cream hover:text-ink"
        >
          <Icon className="size-4" aria-hidden="true" />
          {asTable ? t("Chart") : t("Table")}
        </button>
      }
    >
      {asTable ? (
        <div className="scrollbar-thin mt-3 max-h-80 overflow-auto">
          <table className="w-full text-left text-[13px]">
            <thead>
              <tr className="text-ink-muted">
                {table.head.map((h, i) => (
                  <th key={h} scope="col" className={`sticky top-0 bg-paper py-1.5 font-medium ${i ? "pl-3 text-right" : ""}`}>{h}</th>
                ))}
              </tr>
            </thead>
            <tbody>
              {table.rows.map((row) => (
                <tr key={String(row[0])} className="border-t border-line">
                  {row.map((v, i) => (
                    <td key={i} className={`py-1.5 ${i ? "pl-3 text-right tabular-nums" : ""}`}>{typeof v === "number" ? count(v) : v}</td>
                  ))}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : (
        <>
          {legend && (
            <ul className="mt-3 flex flex-wrap gap-x-4 gap-y-1 text-[12.5px] text-ink-soft">
              {(["violent", "property"] as const).map((k) => (
                <li key={k} className="flex items-center gap-1.5">
                  <span className="size-2.5 rounded-[3px]" style={{ background: KIND_COLORS[k] }} aria-hidden="true" />
                  {t(KIND_LABELS[k])}
                </li>
              ))}
            </ul>
          )}
          {children}
        </>
      )}
    </Card>
  );
}

function TooltipRow({ kind, value }: { kind: Kind; value: number }) {
  const t = useT();
  return (
    <div className="flex items-center gap-2">
      <span className="h-0.5 w-3 rounded-full" style={{ background: KIND_COLORS[kind] }} aria-hidden="true" />
      <span className="font-semibold tabular-nums">{count(value)}</span>
      <span className="text-ink-muted">{t(KIND_LABELS[kind])}</span>
    </div>
  );
}

const tooltipBox = "pointer-events-none absolute z-10 rounded-xl border border-line bg-paper px-3 py-2 text-[12.5px] whitespace-nowrap text-ink shadow-control";

/** Whole-number axis with at most four steps. */
function axis(max: number): number[] {
  const raw = Math.max(1, max) / 4;
  const power = 10 ** Math.floor(Math.log10(raw));
  const step = Math.max(1, [1, 2, 5, 10].map((m) => m * power).find((s) => s >= raw) ?? raw);
  const steps = Math.max(1, Math.ceil(max / step));
  return Array.from({ length: steps + 1 }, (_, i) => i * step);
}

/** Stacked columns: violent and property crimes per week or month. */
export function TrendChart({ buckets, weekly }: { buckets: GovTrendBucket[]; weekly: boolean }) {
  const t = useT();
  const [active, setActive] = useState<number | null>(null);
  const last = buckets.length - 1;
  const ticks = axis(Math.max(...buckets.map((b) => b.violent + b.property)));
  const top = Math.max(...ticks);
  const every = Math.ceil(buckets.length / 6);
  const shown = active === null ? null : buckets[Math.min(active, last)];
  const at = active === null ? 0 : (Math.min(active, last) + 0.5) / buckets.length;

  function onKeyDown(e: KeyboardEvent) {
    const move = e.key === "ArrowLeft" ? -1 : e.key === "ArrowRight" ? 1 : 0;
    if (!move) return;
    e.preventDefault();
    setActive((i) => Math.max(0, Math.min(last, (i ?? last) + move)));
  }

  return (
    <div className="mt-4 flex gap-2">
      <div className="relative h-52 w-7 shrink-0 text-right text-[11px] text-ink-muted tabular-nums" aria-hidden="true">
        {ticks.map((n) => (
          <span key={n} className="absolute right-0 translate-y-1/2" style={{ bottom: `${(n / top) * 100}%` }}>{count(n)}</span>
        ))}
      </div>
      <div
        className="relative min-w-0 flex-1 rounded-sm pb-6"
        tabIndex={0}
        role="img"
        aria-label={`${weekly ? t("Crimes in the news per week.") : t("Crimes in the news per month.")} ${
          shown
            ? t("{period}: {violent} violent, {property} property.", { period: bucketLabel(shown, weekly, t), violent: shown.violent, property: shown.property })
            : t("Use the left and right arrow keys, or the table.")
        }`}
        onKeyDown={onKeyDown}
        onFocus={() => setActive((i) => i ?? last)}
        onBlur={() => setActive(null)}
        onPointerLeave={() => setActive(null)}
      >
        <div className="relative h-52">
          {ticks.map((n) => (
            <div key={n} className={`absolute inset-x-0 h-px ${n ? "bg-line" : "bg-line-strong"}`} style={{ bottom: `${(n / top) * 100}%` }} />
          ))}
          <div className="absolute inset-0 flex">
            {buckets.map((b, i) => (
              <div
                key={b.from}
                onPointerEnter={() => setActive(i)}
                className={`flex h-full flex-1 flex-col items-center justify-end gap-0.5 transition-opacity ${active !== null && active !== i ? "opacity-45" : ""}`}
              >
                {(["property", "violent"] as const).map((k) =>
                  b[k] ? (
                    <div
                      key={k}
                      className={`w-[68%] max-w-6 ${k === "property" || !b.property ? "rounded-t-[4px]" : ""}`}
                      style={{ height: `${(b[k] / top) * 100}%`, background: KIND_COLORS[k] }}
                    />
                  ) : null,
                )}
              </div>
            ))}
          </div>
          {shown && (
            <div
              className={tooltipBox}
              style={{ left: `${at * 100}%`, bottom: "100%", transform: `translateX(${at < 0.3 ? "-12px" : at > 0.7 ? "calc(-100% + 12px)" : "-50%"}) translateY(28px)` }}
            >
              <div className="mb-1 text-ink-soft">
                {bucketLabel(shown, weekly, t)}
                {!weekly && active === last && ` ${t("(so far)")}`}
              </div>
              <TooltipRow kind="violent" value={shown.violent} />
              <TooltipRow kind="property" value={shown.property} />
            </div>
          )}
        </div>
        <div className="absolute inset-x-0 bottom-0 flex h-5 text-[11px] text-ink-muted" aria-hidden="true">
          {buckets.map((b, i) => (
            <div key={b.from} className="relative flex-1">
              {i % every === last % every && (
                <span className="absolute left-1/2 -translate-x-1/2 whitespace-nowrap">{bucketTick(b, weekly, t)}</span>
              )}
            </div>
          ))}
        </div>
      </div>
    </div>
  );
}

export interface BarRow {
  id: string;
  label: string;
  /** Drawn left to right. */
  parts: Array<{ kind: Kind; value: number }>;
  /** Shown on hover and keyboard focus. */
  detail?: ReactNode;
}

/** Ranked horizontal bars with the total at the tip. */
export function BarList({ rows, unit, onSelect, selectLabel }: {
  rows: BarRow[];
  /** Said after the number by screen readers, e.g. "reports". */
  unit: string;
  onSelect?: (row: BarRow) => void;
  selectLabel?: string;
}) {
  const total = (r: BarRow) => r.parts.reduce((sum, p) => sum + p.value, 0);
  const max = Math.max(...rows.map(total), 1);
  return (
    <ul className="mt-3 flex flex-col">
      {rows.map((row) => {
        const value = total(row);
        const parts = row.parts.filter((p) => p.value > 0);
        const content = (
          <>
            <span className="w-[36%] shrink-0 truncate text-left text-[13px] text-ink sm:w-36" title={row.label}>{row.label}</span>
            <span className="flex min-w-0 flex-1 items-center gap-2">
              <span className="flex h-3.5 gap-0.5" style={{ width: `calc((100% - 3rem) * ${value / max})` }} aria-hidden="true">
                {parts.map((p, i) => (
                  <span
                    key={p.kind}
                    className={`h-full min-w-0.5 ${i === parts.length - 1 ? "rounded-r-[4px]" : ""}`}
                    style={{ background: KIND_COLORS[p.kind], flexGrow: p.value, flexBasis: 0 }}
                  />
                ))}
              </span>
              <span className="text-[13px] font-medium text-ink tabular-nums">
                {count(value)}
                <span className="sr-only"> {unit}</span>
              </span>
            </span>
            {row.detail && (
              <span className={`${tooltipBox} right-0 bottom-full hidden text-left group-hover:block group-focus-visible:block`}>{row.detail}</span>
            )}
          </>
        );
        const style = "group relative flex w-full items-center gap-3 rounded-lg px-1.5 py-1.5 hover:bg-cream";
        return (
          <li key={row.id}>
            {onSelect ? (
              <button type="button" onClick={() => onSelect(row)} aria-label={`${row.label}, ${value} ${unit}. ${selectLabel ?? ""}`} className={style}>
                {content}
              </button>
            ) : (
              <div tabIndex={row.detail ? 0 : undefined} className={style}>{content}</div>
            )}
          </li>
        );
      })}
    </ul>
  );
}

export function Tile({ label, value, note, dot }: { label: string; value: number | null; note?: string; dot?: Kind }) {
  return (
    <div className="rounded-[20px] border border-line bg-paper px-4 py-3.5 sm:px-5">
      <div className="flex items-center gap-1.5 text-[13px] text-ink-muted">
        {dot && <span className="size-2.5 rounded-[3px]" style={{ background: KIND_COLORS[dot] }} aria-hidden="true" />}
        {label}
      </div>
      <div className="mt-1 text-[28px] leading-none font-semibold tracking-tight text-ink">{value === null ? "–" : count(value)}</div>
      {note && <div className="mt-1.5 text-[12px] text-ink-muted">{note}</div>}
    </div>
  );
}
