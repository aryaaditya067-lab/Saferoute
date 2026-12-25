import { CircleAlert, CircleCheck, Clock } from "lucide-react";
import { useT } from "@/lib/i18n";
import type { GovReportStatus } from "@/types";
import { STATUS_LABELS } from "./format";

const STYLES = {
  new: { icon: CircleAlert, className: "bg-brand-soft text-[#9a4508]" },
  in_progress: { icon: Clock, className: "bg-locate/10 text-[#0058b0]" },
  resolved: { icon: CircleCheck, className: "bg-safe-soft text-[#1d6f31]" },
} as const;

export function StatusBadge({ status }: { status: GovReportStatus }) {
  const t = useT();
  const { icon: Icon, className } = STYLES[status];
  return (
    <span className={`inline-flex shrink-0 items-center gap-1 rounded-full px-2 py-0.5 text-[12px] font-medium whitespace-nowrap ${className}`}>
      <Icon className="size-3.5" aria-hidden="true" />
      {t(STATUS_LABELS[status])}
    </span>
  );
}
