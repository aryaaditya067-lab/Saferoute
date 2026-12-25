import { isValidCoordinates } from "@/lib/geo";
import type { Coordinates, TravelMode } from "@/types";

/** A trip carried in a shared link: /app?from=lat,lng&to=lat,lng&mode=walking */
export interface TripLink {
  pickup: Coordinates;
  destination: Coordinates;
  mode: TravelMode;
}

const MODES: readonly TravelMode[] = ["driving", "cycling", "walking"];

export function buildTripUrl(origin: string, { pickup, destination, mode }: TripLink): string {
  const params = new URLSearchParams({
    from: `${pickup.lat},${pickup.lng}`,
    to: `${destination.lat},${destination.lng}`,
    mode,
  });
  return `${origin}/app?${params.toString()}`;
}

function parsePoint(value: string | null): Coordinates | null {
  const match = value?.match(/^(-?\d+(?:\.\d+)?),(-?\d+(?:\.\d+)?)$/);
  if (!match) return null;
  const point = { lat: Number(match[1]), lng: Number(match[2]) };
  return isValidCoordinates(point) ? point : null;
}

/** Reads a shared trip from a query string; null when it holds no complete, valid trip. */
export function readTripLink(search: string): TripLink | null {
  const params = new URLSearchParams(search);
  const pickup = parsePoint(params.get("from"));
  const destination = parsePoint(params.get("to"));
  if (!pickup || !destination) return null;
  const mode = MODES.find((m) => m === params.get("mode")) ?? "driving";
  return { pickup, destination, mode };
}
