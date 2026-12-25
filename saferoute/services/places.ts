/**
 * Bengaluru's areas, landmarks, stations, shops and roads, shipped with the website
 * (public/places/bengaluru.json, built by scripts/build-places.mjs from OpenStreetMap).
 *
 * Place search looks here first. It needs no server, so it also works while the backend is asleep
 * or the public search service refuses requests.
 */

import { haversineMeters } from "@/lib/geo";
import { fetchJson } from "@/lib/http";
import type { Coordinates, Location } from "@/types";

const FILE = "/places/bengaluru.json";

interface PlaceFile {
  city: string;
  box: { south: number; west: number; north: number; east: number };
  areas: string[];
  /** One line per place in each of these; "|" separates several other names. */
  names: string;
  others: string;
  /** 2 × kind (area 9 … bus stop 2), plus 1 for places with a Wikipedia entry. */
  ranks: number[];
  /** 1e-5 degrees from the south-west corner of the box. */
  lats: number[];
  lngs: number[];
  /** Index into areas, or -1. */
  areaOf: number[];
}

interface Place {
  name: string;
  area?: string;
  rank: number;
  lat: number;
  lng: number;
  /** Every name in search form, each with a space in front: " indiranagar metro station". */
  keys: string[];
  /** The same without spaces, so "indira nagar" finds "Indiranagar". */
  compactKeys: string[];
  areaKey: string;
}

interface PlaceList {
  city: string;
  box: PlaceFile["box"];
  places: Place[];
}

/** Lower case, no accents or punctuation, "M.G. Road" and "M G Road" as "mg road". */
export function searchKey(text: string): string {
  const lower = text.toLowerCase();
  const plain = /^[\x20-\x7e]*$/.test(lower)
    ? lower.replace(/[^a-z0-9]+/g, " ")
    : lower
        .normalize("NFKD")
        .replace(/[\u0300-\u036f\u200b-\u200d]/g, "")
        .replace(/[^\p{L}\p{M}\p{N}]+/gu, " ");
  return plain
    .trim()
    .replace(/\b([a-z]) (?=[a-z]\b)/g, "$1")
    .replace(/\brd\b/g, "road");
}

/** In portions, so a slow phone stays responsive meanwhile. */
async function unpack(file: PlaceFile): Promise<PlaceList> {
  const names = file.names.split("\n");
  const others = file.others.split("\n");
  const areaKeys = file.areas.map((area) => ` ${searchKey(area)}`);
  const places: Place[] = [];
  for (const [i, name] of names.entries()) {
    if (i % 3000 === 2999) await new Promise((resolve) => setTimeout(resolve));
    const area = file.areaOf[i] ?? -1;
    const other = others[i];
    const keys = [name, ...(other ? other.split("|") : [])].map((text) => ` ${searchKey(text)}`);
    places.push({
      name,
      area: file.areas[area],
      rank: file.ranks[i] ?? 0,
      lat: Math.round((file.box.south + (file.lats[i] ?? 0) / 1e5) * 1e5) / 1e5,
      lng: Math.round((file.box.west + (file.lngs[i] ?? 0) / 1e5) * 1e5) / 1e5,
      keys,
      compactKeys: keys.map((key) => key.replaceAll(" ", "")),
      areaKey: areaKeys[area] ?? "",
    });
  }
  return { city: file.city, box: file.box, places };
}

let loading: Promise<PlaceList> | null = null;

function load(): Promise<PlaceList> {
  loading ??= fetchJson<PlaceFile>(FILE, { timeoutMs: 30_000 })
    .then(unpack)
    .catch((error: unknown) => {
      loading = null; // Try again next time.
      throw error;
    });
  return loading;
}

/** Starts the download, so the list is there by the time somebody has typed three letters. */
export function preloadPlaces(): void {
  load().catch(() => {
    // The search itself reports problems.
  });
}

function toLocation(place: Place, city: string): Location {
  return {
    id: `place:${place.lat},${place.lng}:${place.name}`,
    name: place.name,
    address: [place.area, city].filter(Boolean).join(", "),
    lat: place.lat,
    lng: place.lng,
    source: "search",
  };
}

/** True when the words are the same but for one letter added, dropped, changed or swapped. */
function almostSame(a: string, b: string): boolean {
  if (Math.abs(a.length - b.length) > 1) return false;
  let i = 0;
  while (i < a.length && a[i] === b[i]) i++;
  const restA = a.slice(i);
  const restB = b.slice(i);
  return (
    restA.slice(1) === restB ||
    restA === restB.slice(1) ||
    restA.slice(1) === restB.slice(1) ||
    (restA[0] === restB[1] && restA[1] === restB[0] && restA.slice(2) === restB.slice(2))
  );
}

/** How well a place fits the query, 0 = not at all. */
function matchScore(place: Place, words: string[], joined: string, typed: string, fuzzy: boolean): number {
  let best = 0;
  place.keys.forEach((key, index) => {
    const compact = place.compactKeys[index] ?? "";
    let score = 0;
    if (compact === joined || compact === typed) score = 100;
    else if (fuzzy && joined.length > 4 && almostSame(joined, compact)) score = 90;
    else if (compact.startsWith(joined)) score = 72;
    else {
      let inName = 0;
      const keyWords = fuzzy ? key.trim().split(" ") : [];
      const all = words.every((word) => {
        if (key.includes(` ${word}`) || (fuzzy && word.length > 4 && keyWords.some((k) => almostSame(word, k)))) {
          inName++;
          return true;
        }
        return place.areaKey.includes(` ${word}`);
      });
      if (all && inName > 0) score = 40 + (20 * inName) / words.length;
    }
    // A match on another name ("South Parade") ranks a little below one on the main name.
    if (score > 0) best = Math.max(best, index === 0 ? score : score - 3);
  });
  return best;
}

function searchList(list: PlaceList, query: string, near: Coordinates | undefined, limit: number): Location[] {
  // "bengaluru" only says which city; keep it if nothing else was typed.
  const typed = searchKey(query).split(" ").filter(Boolean);
  const specific = typed.filter((word) => !/^(bengaluru|bangalore|karnataka|india)$/.test(word));
  const words = specific.length > 0 ? specific : typed;
  const joined = words.join("");
  if (joined.length < 2) return [];

  for (const fuzzy of [false, true]) {
    const hits: Array<{ place: Place; score: number }> = [];
    for (const place of list.places) {
      const match = matchScore(place, words, joined, typed.join(""), fuzzy);
      if (match === 0) continue;
      const km = near ? haversineMeters(near, place) / 1000 : 0;
      hits.push({ place, score: match + place.rank * 2 - Math.min(km, 10) * 0.6 });
    }
    if (hits.length === 0) continue;
    hits.sort((a, b) => b.score - a.score || a.place.name.length - b.place.name.length);
    const seen = new Set<string>();
    const results: Location[] = [];
    for (const { place } of hits) {
      const location = toLocation(place, list.city);
      const label = `${location.name}|${location.address}`.toLowerCase();
      if (seen.has(label)) continue;
      seen.add(label);
      results.push(location);
      if (results.length === limit) break;
    }
    return results;
  }
  return [];
}

export async function searchCityPlaces(query: string, near: Coordinates | undefined, limit: number): Promise<Location[]> {
  return searchList(await load(), query, near, limit);
}

/** The nearest named place within 300 m, or null when there is none or the point is outside the city. */
export async function nearestCityPlace(point: Coordinates): Promise<Location | null> {
  const list = await load();
  const { south, west, north, east } = list.box;
  if (point.lat < south || point.lat > north || point.lng < west || point.lng > east) return null;
  let best: Place | null = null;
  let bestMeters = 300;
  for (const place of list.places) {
    if (Math.abs(place.lat - point.lat) > 0.003 || Math.abs(place.lng - point.lng) > 0.003) continue;
    const meters = haversineMeters(point, place);
    if (meters < bestMeters) [best, bestMeters] = [place, meters];
  }
  return best && toLocation(best, list.city);
}
