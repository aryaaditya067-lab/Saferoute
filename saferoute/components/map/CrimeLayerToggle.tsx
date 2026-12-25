"use client";

import { useT } from "@/lib/i18n";
import type { IncidentLayerState } from "@/lib/useIncidents";
import { LayerToggle } from "./LayerToggle";

interface CrimeLayerToggleProps {
  layer: IncidentLayerState;
  visible: boolean;
  onToggle: () => void;
  onRetry: () => void;
}

/** Map chip that shows/hides reported crimes and says how many are in view. */
export function CrimeLayerToggle({ layer, visible, onToggle, onRetry }: CrimeLayerToggleProps) {
  const t = useT();
  return (
    <LayerToggle
      label={t("Reported crimes")}
      shortLabel={t("Crimes")}
      dotClass="bg-[#DC2626]"
      status={layer.status}
      count={layer.incidents.length}
      emptyText={layer.status === "ready" && !layer.dataAvailable && layer.incidents.length === 0 ? t("None collected yet") : null}
      title={
        [layer.sourceNote && t.known(layer.sourceNote), layer.windowDays ? t("Last {n} days.", { n: layer.windowDays }) : null]
          .filter(Boolean)
          .join(" ") || t("Reported crimes")
      }
      error={layer.error}
      visible={visible}
      onToggle={onToggle}
      onRetry={onRetry}
    />
  );
}
