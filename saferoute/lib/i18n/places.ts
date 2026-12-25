import type { Location } from "@/types";
import type { Translate } from "./translate";

/**
 * A place's name and address for the screen. Only what SafeRoute wrote itself is translated ("Current
 * location", "Near …", "Home"); names from the map data stay as they are.
 */
export function placeName(location: Location, t: Translate): string {
  return location.source === "search" ? location.name : t.known(location.name);
}

export function placeAddress(location: Location, t: Translate): string | undefined {
  return location.address && location.source !== "search" ? t.known(location.address) : location.address;
}
