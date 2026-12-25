import { Building2, Clock3, Lightbulb, Megaphone, MessageCircleWarning, MessageSquareWarning, MoonStar, Route as RouteIcon, Siren, Store } from "lucide-react";
import type { ReactNode } from "react";
import { formatDistance } from "@/lib/format";
import { useT, type Translate } from "@/lib/i18n";
import type { CivicComplaints, RouteSafety } from "@/types";

const percent = (fraction: number) => Math.round(fraction * 100);

type Tone = "good" | "warn" | "neutral" | "muted";

const TONE: Record<Tone, string> = {
  good: "text-safe",
  warn: "text-danger",
  neutral: "text-ink",
  muted: "text-ink-muted",
};

function Row({ icon, label, value, tone = "neutral", detail }: { icon: ReactNode; label: string; value: string; tone?: Tone; detail: string }) {
  return (
    <div className="flex items-center gap-2.5 py-2" title={detail}>
      <dt className="flex min-w-0 flex-1 items-center gap-2 text-ink-soft">
        <span className="shrink-0 text-ink-muted" aria-hidden="true">
          {icon}
        </span>
        <span className="truncate">{label}</span>
      </dt>
      <dd className={`text-right font-semibold whitespace-nowrap tabular-nums ${TONE[tone]}`}>
        {value}
        <span className="sr-only">. {detail}</span>
      </dd>
    </div>
  );
}

const monthYear = (iso: string | null, t: Translate) => {
  if (!iso) return "";
  const d = new Date(`${iso}T00:00:00Z`);
  return Number.isNaN(d.getTime()) ? iso : d.toLocaleDateString(t.locale, { month: "short", year: "numeric", timeZone: "UTC" });
};

/** Citizens' complaints to BBMP around the route, compared with the city's median. */
function CivicRow({ civic, icon }: { civic: CivicComplaints; icon: ReactNode }) {
  const t = useT();
  const ratio = civic.cityDarkStreetsPerKm2 > 0 ? civic.darkStreetsPerKm2 / civic.cityDarkStreetsPerKm2 : 1;
  const value = ratio >= 0.95 && ratio <= 1.05 ? t("City average") : t("{ratio}× city avg", { ratio: ratio.toFixed(1) });
  const tone: Tone = ratio >= 1.5 ? "warn" : ratio <= 0.75 ? "good" : "neutral";
  const per = (v: number) => Math.round(v).toLocaleString(t.locale);
  const period = civic.from && civic.to ? ` (${monthYear(civic.from, t)} – ${monthYear(civic.to, t)})` : "";
  const detail = t(
    "Residents filed {lights} street-light complaints per km² a year with BBMP around this route; the city median is {cityLights}. Stray dogs: {dogs} (median {cityDogs}); footpaths: {paths} (median {cityPaths}).",
    {
      lights: per(civic.darkStreetsPerKm2),
      cityLights: per(civic.cityDarkStreetsPerKm2),
      dogs: per(civic.strayDogsPerKm2),
      cityDogs: per(civic.cityStrayDogsPerKm2),
      paths: per(civic.footpathsPerKm2),
      cityPaths: per(civic.cityFootpathsPerKm2),
    },
  );
  return <Row icon={icon} label={t("Street-light complaints")} value={value} tone={tone} detail={detail + period} />;
}

/**
 * Measured facts about a route as a compact label / value list. Each row keeps the full
 * sentence as its tooltip and for screen readers. Factors without data say so.
 */
export function RouteSafetyFacts({ safety, serviceRadiusMeters }: { safety: RouteSafety; serviceRadiusMeters: number }) {
  const t = useT();
  const { crime, community, lighting, roads, activity, police, hospital, nightLight, openNow } = safety;
  const radius = serviceRadiusMeters >= 1000 ? t("{n} km", { n: serviceRadiusMeters / 1000 }) : t("{n} m", { n: serviceRadiusMeters });
  const ic = "size-3.5";
  const areas = crime.incidentCount;
  const spots = community?.spotCount ?? 0;

  const crimeRow = !crime.available
    ? { value: t("Not available"), tone: "muted" as Tone, detail: t("Crime reports are not available for this trip.") }
    : areas === 0
      ? { value: t("None on route"), tone: "good" as Tone, detail: t("No reported crime areas on this route.") }
      : {
          value: t(areas === 1 ? "{n} area" : "{n} areas", { n: areas }) + (crime.violentCount > 0 ? ` · ${t("{n} violent", { n: crime.violentCount })}` : ""),
          tone: "warn" as Tone,
          detail:
            t(areas === 1 ? "Passes {n} reported crime area." : "Passes {n} reported crime areas.", { n: areas }) +
            (crime.nearestMeters == null
              ? ""
              : ` ${crime.nearestMeters < 20 ? t("One is right on the route.") : t("The closest is {distance} away.", { distance: formatDistance(crime.nearestMeters, t) })}`),
        };

  return (
    <div className="mt-3">
      <p className="mb-1.5 text-[12px] font-semibold text-ink-muted">{t("Measured along this route")}</p>
      <dl className="divide-y divide-black/[0.05] rounded-xl bg-[#f5f5f7] px-3 text-[13px]">
        <Row icon={<MessageCircleWarning className={ic} />} label={t("Crime reports")} {...crimeRow} />

        {community?.available && (
          <Row
            icon={<MessageSquareWarning className={ic} />}
            label={t("Community reports")}
            value={spots === 0 ? t("None") : t(spots === 1 ? "{n} spot" : "{n} spots", { n: spots })}
            tone={spots === 0 ? "good" : "warn"}
            detail={
              spots === 0
                ? t("No community-flagged spots on this route.")
                : t("Community-flagged spots: {n} ({kinds}).", { n: spots, kinds: community.categories.map(t.known).join(", ") })
            }
          />
        )}

        {community?.civic?.available && <CivicRow civic={community.civic} icon={<Megaphone className={ic} />} />}

        {nightLight?.available && nightLight.coveredFraction >= 0.5 && (
          <Row
            icon={<MoonStar className={ic} />}
            label={t("Night brightness (NASA)")}
            value={nightLight.darkFraction === 0 ? t("Bright") : t("{percent}% dark", { percent: percent(nightLight.darkFraction) })}
            tone={nightLight.darkFraction === 0 ? "good" : nightLight.darkFraction > 0.3 ? "warn" : "neutral"}
            detail={
              nightLight.darkFraction === 0
                ? t("The whole route is in brighter parts of the city at night (NASA satellite).")
                : t("{percent}% of the route goes through the city's darkest areas at night (NASA satellite).", { percent: percent(nightLight.darkFraction) })
            }
          />
        )}

        {nightLight?.available && (nightLight.longestDarkMeters ?? 0) >= 150 && (
          <Row
            icon={<MoonStar className={ic} />}
            label={t("Longest dark stretch")}
            value={formatDistance(nightLight.longestDarkMeters ?? 0, t)}
            tone={(nightLight.longestDarkMeters ?? 0) > 500 ? "warn" : "neutral"}
            detail={t("The longest continuous part of the route through the city's darkest areas at night is {distance}. It's marked with dark dots on the map.", {
              distance: formatDistance(nightLight.longestDarkMeters ?? 0, t),
            })}
          />
        )}

        {lighting.available && (
          <Row
            icon={<Lightbulb className={ic} />}
            label={t("Street lights (OSM)")}
            value={lighting.unknownFraction >= 0.8 ? t("Not mapped") : t("{percent}% lit", { percent: percent(lighting.litFraction) })}
            tone={lighting.unknownFraction >= 0.8 ? "muted" : lighting.unlitFraction > 0.3 ? "warn" : "neutral"}
            detail={t("{lit}% lit, {unlit}% unlit, {unknown}% not mapped in OpenStreetMap.", {
              lit: percent(lighting.litFraction),
              unlit: percent(lighting.unlitFraction),
              unknown: percent(lighting.unknownFraction),
            })}
          />
        )}

        {roads?.available && roads.mainRoadFraction + roads.minorRoadFraction >= 0.5 && (
          <Row
            icon={<RouteIcon className={ic} />}
            label={t("On main roads")}
            value={`${percent(roads.mainRoadFraction)}%`}
            detail={t("{main}% on main roads, {small}% on smaller streets.", { main: percent(roads.mainRoadFraction), small: percent(roads.minorRoadFraction) })}
          />
        )}

        {activity?.available && (
          <Row
            icon={<Store className={ic} />}
            label={t("Shops & eateries")}
            value={activity.placeCount === 0 ? t("None mapped") : `${activity.placeCount} · ${t("{n} per km", { n: activity.placesPerKm.toFixed(1) })}`}
            tone={activity.placeCount === 0 ? "muted" : "neutral"}
            detail={t("{n} shops, eateries and ATMs within 100 m of the route.", { n: activity.placeCount })}
          />
        )}

        {openNow?.available && openNow.withHours > 0 && (
          <Row
            icon={<Clock3 className={ic} />}
            label={t("Open now") + (openNow.checkedAt ? ` (${openNow.checkedAt})` : "")}
            value={t("{n} of {total}", { n: openNow.openNow, total: openNow.withHours })}
            tone={openNow.openNow === 0 ? "warn" : "neutral"}
            detail={t("{open} of {total} nearby places with listed hours are open now.", { open: openNow.openNow, total: openNow.withHours })}
          />
        )}

        {police.available && (
          <Row
            icon={<Siren className={ic} />}
            label={t("Police within {distance}", { distance: radius })}
            value={`${percent(police.coverageFraction)}%` + (police.nearbyCount > 0 ? ` · ${t("{n} near", { n: police.nearbyCount })}` : "")}
            detail={t("{percent}% of the route is within {distance} of a police station; {n} nearby.", {
              percent: percent(police.coverageFraction),
              distance: radius,
              n: police.nearbyCount,
            })}
          />
        )}
        {hospital.available && (
          <Row
            icon={<Building2 className={ic} />}
            label={t("Hospital within {distance}", { distance: radius })}
            value={`${percent(hospital.coverageFraction)}%` + (hospital.nearbyCount > 0 ? ` · ${t("{n} near", { n: hospital.nearbyCount })}` : "")}
            detail={t("{percent}% of the route is within {distance} of a hospital; {n} nearby.", {
              percent: percent(hospital.coverageFraction),
              distance: radius,
              n: hospital.nearbyCount,
            })}
          />
        )}
      </dl>
    </div>
  );
}
