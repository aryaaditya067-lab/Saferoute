"use client";

import L from "leaflet";
import { useEffect, useRef } from "react";
import { communityIcon } from "@/components/map/markers";
import { config } from "@/lib/config";
import { categoryEmoji } from "@/services/community";
import type { GovReport, Incident } from "@/types";

interface GovMapProps {
  incidents: Incident[];
  /** Open citizen reports. */
  reports: GovReport[];
  onOpenReport: (id: number) => void;
  onOpenArea: (locality: string) => void;
}

const BENGALURU: L.LatLngTuple = [12.9716, 77.5946];

/** Crimes in the news per neighbourhood (numbered circles) and open citizen reports. */
export default function GovMap(props: GovMapProps) {
  const containerRef = useRef<HTMLDivElement>(null);
  const mapRef = useRef<L.Map | null>(null);
  const layerRef = useRef<L.LayerGroup | null>(null);
  const latest = useRef(props);
  useEffect(() => {
    latest.current = props;
  });

  useEffect(() => {
    if (!containerRef.current) return;
    // The page scrolls with the wheel; the map zooms with its buttons, a double click or a pinch.
    const map = L.map(containerRef.current, { center: BENGALURU, zoom: 11, minZoom: 9, maxZoom: 18, scrollWheelZoom: false });
    map.attributionControl.setPrefix('<a href="https://leafletjs.com" target="_blank" rel="noreferrer">Leaflet</a>');
    L.tileLayer(config.tileUrl, { attribution: config.tileAttribution, maxZoom: 19 }).addTo(map);
    layerRef.current = L.layerGroup().addTo(map);
    mapRef.current = map;
    return () => {
      map.remove();
      mapRef.current = null;
      layerRef.current = null;
    };
  }, []);

  const { incidents, reports } = props;
  useEffect(() => {
    const layer = layerRef.current;
    if (!layer) return;
    layer.clearLayers();
    // News names an area, not an address, so an area's reports share one point.
    const areas = new Map<string, Incident[]>();
    for (const i of incidents) {
      const here = areas.get(i.locality);
      if (here) here.push(i);
      else areas.set(i.locality, [i]);
    }
    for (const [name, here] of [...areas].sort((a, b) => b[1].length - a[1].length)) {
      const place = here[0];
      if (!place) continue;
      const size = Math.round(Math.min(56, 18 + 7 * Math.sqrt(here.length)));
      const label = `${name}: ${here.length} ${here.length === 1 ? "crime" : "crimes"} in the news`;
      L.marker([place.lat, place.lng], {
        icon: L.divIcon({ className: "sr-marker", html: `<div class="sr-gov-area">${here.length}</div>`, iconSize: [size, size] }),
        title: label,
        alt: label,
      })
        .on("click", () => latest.current.onOpenArea(name))
        .addTo(layer);
    }
    for (const r of reports) {
      const label = `Citizen report: ${r.categoryLabel}${r.area ? ` near ${r.area}` : ""}`;
      L.marker([r.lat, r.lng], {
        icon: communityIcon(categoryEmoji(r.category), r.confirmed),
        title: label,
        alt: label,
        zIndexOffset: 1000,
      })
        .on("click", () => latest.current.onOpenReport(r.id))
        .addTo(layer);
    }
  }, [incidents, reports]);

  return <div ref={containerRef} className="saferoute-map isolate h-full w-full" role="region" aria-label="Map of crimes and citizen reports" />;
}
