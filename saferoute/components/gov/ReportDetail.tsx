"use client";

import { ExternalLink, X } from "lucide-react";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { Spinner } from "@/components/ui/Spinner";
import { formatCoordinates } from "@/lib/geo";
import { useT } from "@/lib/i18n";
import { categoryEmoji } from "@/services/community";
import { describeGovError, setGovReportStatus } from "@/services/gov";
import type { GovReport } from "@/types";
import { formatTime, STATUS_LABELS } from "./format";
import { StatusBadge } from "./StatusBadge";

type Action = "in_progress" | "resolved";
const MAX_NOTE = 500;

/** One citizen report: what people said, what was done, and the form to record the next step. */
export function ReportDetail({ report, token, onClose, onSaved }: {
  report: GovReport;
  token: string;
  onClose: () => void;
  onSaved: (updated: GovReport) => void;
}) {
  const t = useT();
  const dialogRef = useRef<HTMLDialogElement>(null);
  const [action, setAction] = useState<Action>(report.status === "in_progress" ? "resolved" : "in_progress");
  const [note, setNote] = useState("");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const dialog = dialogRef.current;
    if (dialog && !dialog.open) dialog.showModal();
  }, []);

  async function save(e: FormEvent) {
    e.preventDefault();
    if (action === "resolved" && !note.trim()) {
      setError("Write what was done before you mark this as resolved.");
      return;
    }
    setSaving(true);
    setError(null);
    try {
      onSaved(await setGovReportStatus(report.id, { status: action, note }, { token }));
    } catch (cause) {
      setError(describeGovError(cause));
      setSaving(false);
    }
  }

  const options: Array<{ id: Action; label: string; hint: string }> = [
    {
      id: "in_progress",
      label: report.status === "resolved" ? t("Reopen") : report.status === "in_progress" ? t("Add an update") : t("Start work"),
      hint: t("Stays on the public map, marked as being worked on."),
    },
    { id: "resolved", label: t("Resolved"), hint: t("Leaves the public map and no longer affects routes. A new citizen report brings it back.") },
  ];

  return (
    <dialog
      ref={dialogRef}
      onClose={onClose}
      onClick={(e) => {
        if (e.target === e.currentTarget) e.currentTarget.close();
      }}
      aria-labelledby="gov-report-title"
      className="m-auto max-h-[92dvh] w-[min(34rem,calc(100vw-1.5rem))] rounded-[24px] border border-line bg-paper p-0 text-ink shadow-float backdrop:bg-ink/35"
    >
      <div className="p-5 sm:p-6">
        <div className="flex items-start gap-3">
          <span className="text-2xl leading-none" aria-hidden="true">{categoryEmoji(report.category)}</span>
          <div className="min-w-0 flex-1">
            <h2 id="gov-report-title" className="text-[18px] font-semibold tracking-tight">{t.known(report.categoryLabel)}</h2>
            <p className="text-[13px] text-ink-muted">{report.area ? t("Near {place}", { place: report.area }) : formatCoordinates(report)}</p>
          </div>
          <StatusBadge status={report.status} />
          <button
            type="button"
            onClick={() => dialogRef.current?.close()}
            aria-label={t("Close")}
            className="-mt-1 -mr-1 inline-flex size-8 shrink-0 items-center justify-center rounded-lg text-ink-soft hover:bg-cream-deep hover:text-ink"
          >
            <X className="size-4" aria-hidden="true" />
          </button>
        </div>

        <dl className="mt-4 grid grid-cols-[auto_1fr] gap-x-4 gap-y-1.5 text-[13px]">
          <dt className="text-ink-muted">{t("Reported by")}</dt>
          <dd>
            {t(report.reporters === 1 ? "{n} person" : "{n} different people", { n: report.reporters })}
            {report.reportCount > report.reporters && ` (${t("{n} reports", { n: report.reportCount })})`}
            {report.confirmed && report.status !== "resolved" && ` · ${t("affects routes")}`}
          </dd>
          <dt className="text-ink-muted">{t("First report")}</dt>
          <dd>{formatTime(report.firstAt, t)}</dd>
          <dt className="text-ink-muted">{t("Latest report")}</dt>
          <dd>{formatTime(report.latestAt, t)}</dd>
          <dt className="text-ink-muted">{t("Location")}</dt>
          <dd>
            <a
              href={`https://www.openstreetmap.org/?mlat=${report.lat}&mlon=${report.lng}#map=18/${report.lat}/${report.lng}`}
              target="_blank"
              rel="noreferrer"
              className="inline-flex items-center gap-1 font-medium text-locate hover:underline"
            >
              {formatCoordinates(report)}
              <ExternalLink className="size-3.5" aria-hidden="true" />
            </a>
          </dd>
        </dl>

        {report.notes.length > 0 && (
          <div className="mt-4">
            <h3 className="text-[13px] font-semibold">{t("What people wrote")}</h3>
            <ul className="mt-1.5 flex flex-col gap-1.5">
              {report.notes.map((n) => (
                <li key={n} className="rounded-xl bg-cream px-3 py-2 text-[13px] break-words text-ink-soft">“{n}”</li>
              ))}
            </ul>
          </div>
        )}

        {report.history.length > 0 && (
          <div className="mt-4">
            <h3 className="text-[13px] font-semibold">{t("What was done")}</h3>
            <ol className="mt-2 flex flex-col gap-3 border-l border-line-strong pl-3.5">
              {report.history.map((h, i) => (
                <li key={`${h.at}-${i}`} className="text-[13px]">
                  <div className="font-medium">{t(STATUS_LABELS[h.status])}</div>
                  {h.note && <p className="break-words whitespace-pre-line text-ink-soft">{h.note}</p>}
                  <div className="text-[12px] text-ink-muted">
                    <span title={h.officerEmail}>{h.officerName}</span> · {formatTime(h.at, t)}
                  </div>
                </li>
              ))}
            </ol>
          </div>
        )}

        <form onSubmit={save} className="mt-5 border-t border-line pt-4">
          <fieldset>
            <legend className="text-[13px] font-semibold">{t("Update this report")}</legend>
            <div className="mt-2 grid gap-2 sm:grid-cols-2">
              {options.filter((o) => !(report.status === "resolved" && o.id === "resolved")).map((o) => (
                <label
                  key={o.id}
                  className="cursor-pointer rounded-xl border border-line px-3 py-2.5 hover:bg-cream has-checked:border-brand has-checked:bg-brand-soft/60 has-focus-visible:outline-2 has-focus-visible:outline-offset-2 has-focus-visible:outline-brand"
                >
                  <input
                    type="radio"
                    name="gov-action"
                    checked={action === o.id}
                    onChange={() => {
                      setAction(o.id);
                      setError(null);
                    }}
                    className="sr-only"
                  />
                  <span className="block text-[14px] font-medium">{o.label}</span>
                  <span className="block text-[12px] leading-snug text-ink-muted">{o.hint}</span>
                </label>
              ))}
            </div>
          </fieldset>
          <label htmlFor="gov-note" className="mt-3 block text-[13px] font-medium text-ink-soft">
            {action === "resolved" ? t("Note (what was done)") : report.status === "in_progress" ? t("Note") : t("Note (optional)")}
          </label>
          <textarea
            id="gov-note"
            value={note}
            maxLength={MAX_NOTE}
            rows={3}
            onChange={(e) => setNote(e.target.value)}
            placeholder={action === "resolved" ? t("e.g. Two street lights replaced on 24 December") : t("e.g. Sent to the ward electrical team")}
            className="mt-1 w-full resize-none rounded-xl border border-line-strong bg-paper px-3 py-2 text-[14px] outline-none placeholder:text-ink-muted focus:border-brand"
          />
          <p className="text-[12px] text-ink-muted">{t("Saved with your name, email and the time.")}</p>
          {error && <p role="alert" className="mt-2 rounded-xl bg-danger-soft px-3 py-2 text-[13px] text-danger">{t.known(error)}</p>}
          <button
            type="submit"
            disabled={saving}
            className="mt-3 inline-flex h-11 w-full items-center justify-center gap-2 rounded-xl bg-brand text-[14px] font-semibold text-white transition-colors hover:bg-brand-strong disabled:opacity-70"
          >
            {saving && <Spinner />}
            {saving ? t("Saving…") : t("Save")}
          </button>
        </form>
      </div>
    </dialog>
  );
}
