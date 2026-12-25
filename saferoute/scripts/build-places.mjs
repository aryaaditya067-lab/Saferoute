/**
 * Builds public/places/bengaluru.json, the place list that search uses first (see services/places.ts).
 *
 *   npm run places
 *
 * Downloads every named area, landmark, station, shop, office and road of Bengaluru from
 * OpenStreetMap (through the Overpass API) once and keeps only what search needs. Run it again
 * now and then to pick up new places. Data © OpenStreetMap contributors, ODbL.
 */

import { mkdir, writeFile } from "node:fs/promises";
import { dirname } from "node:path";
import { fileURLToPath } from "node:url";

const OUT = fileURLToPath(new URL("../public/places/bengaluru.json", import.meta.url));
const OVERPASS = ["https://overpass-api.de/api/interpreter", "https://overpass.private.coffee/api/interpreter"];
// Same box as saferoute.city.bbox in the backend's application.yml.
const BOX = { south: 12.73, west: 77.37, north: 13.23, east: 77.88 };
const HEAD = `[out:json][timeout:80][bbox:${BOX.south},${BOX.west},${BOX.north},${BOX.east}];`;

const PLACES_QUERY = `${HEAD}(
nwr["name"]["place"~"^(suburb|neighbourhood|quarter|locality|village|town)$"];
nwr["name"]["amenity"~"^(hospital|clinic|college|university|school|bus_station|police|place_of_worship|cinema|theatre|library|marketplace|courthouse|townhall|community_centre|fire_station|post_office|events_venue|conference_centre|arts_centre|exhibition_centre|fuel|bank|restaurant|cafe|fast_food|pub|bar|food_court|pharmacy|public_building|research_institute|planetarium)$"];
nwr["name"]["tourism"];
nwr["name"]["leisure"~"^(park|stadium|sports_centre|garden|golf_course|nature_reserve|fitness_centre|swimming_pool|playground|track|water_park)$"];
nwr["name"]["railway"~"^(station|halt)$"];
nwr["name"]["aeroway"~"^(aerodrome|terminal)$"];
nwr["name"]["historic"];
nwr["name"]["natural"="water"];
nwr["name"]["shop"~"^(mall|supermarket|department_store|electronics|books|clothes|jewelry|furniture|bakery)$"];
nwr["name"]["office"];
nwr["name"]["landuse"~"^(residential|commercial|industrial|retail|education|religious|military)$"];
nwr["name"]["building"~"^(apartments|commercial|office|retail|hospital|university|college|public|government|civic|hotel|stadium)$"];
node["name"]["highway"="bus_stop"];
node["name"]["junction"];
);out tags center qt;`;

const ROADS_QUERY = `${HEAD}way["name"]["highway"~"^(motorway|trunk|primary|secondary|tertiary|residential|unclassified|living_street|pedestrian)$"];out tags center qt;`;

/** Rank 0-9: how likely somebody means this kind of place. Ties are broken by it, then by distance. */
const RANK = { area: 9, airport: 9, station: 9, landmark: 7, estate: 5, civic: 5, road: 5, shop: 4, busStop: 2 };

function kindOf(t) {
  if (t.place) return "area";
  if (t.aeroway) return "airport";
  if (t.railway) return "station";
  if (/^(hotel|guest_house|hostel|apartment|motel|chalet)$/.test(t.tourism ?? "")) return "shop";
  if (t.shop === "mall" || t.tourism || t.historic || t.leisure || t.natural || t.amenity === "bus_station") return "landmark";
  if (/^(hospital|college|university|stadium|marketplace|theatre|cinema|library|planetarium|police|courthouse|townhall|research_institute)$/.test(t.amenity ?? "")) return "landmark";
  if (/^(school|place_of_worship|clinic|community_centre|fire_station|post_office|events_venue|conference_centre|arts_centre|exhibition_centre|public_building)$/.test(t.amenity ?? "")) return "civic";
  if (t.highway === "bus_stop") return "busStop";
  if (t.highway) return "road";
  if (t.junction) return "landmark";
  if (t.amenity || t.shop) return "shop";
  return "estate";
}

/** Metres between two points; good enough within one city. */
function metres(a, b) {
  const x = (a.lng - b.lng) * 111_320 * Math.cos(((a.lat + b.lat) * Math.PI) / 360);
  const y = (a.lat - b.lat) * 110_540;
  return Math.hypot(x, y);
}

async function overpass(query) {
  let last;
  for (const url of OVERPASS) {
    try {
      const response = await fetch(url, {
        method: "POST",
        headers: { "User-Agent": "SafeRoute place list build", Accept: "application/json" },
        body: new URLSearchParams({ data: query }),
        signal: AbortSignal.timeout(90_000),
      });
      if (!response.ok) throw new Error(`HTTP ${response.status}`);
      const data = await response.json();
      if (data.remark) throw new Error(data.remark);
      return data;
    } catch (error) {
      last = error;
      console.warn(`${url}: ${error.message}`);
    }
  }
  throw last;
}

const clean = (text) => (text ?? "").replace(/\s+/g, " ").trim();
const isLatin = (text) => /[a-z0-9]/i.test(text);

function toPlace(element) {
  const t = element.tags;
  const lat = element.lat ?? element.center?.lat;
  const lng = element.lon ?? element.center?.lon;
  if (lat === undefined || lng === undefined) return null;
  const own = clean(t.name);
  let name = isLatin(own) ? own : clean(t["name:en"]) || own;
  if (name.length < 2 || name.length > 90) return null;
  const kind = kindOf(t);
  // The same name is often an area, a station and a bus stop; say which one this is.
  if (kind === "station" && !/station|halt/i.test(name)) name += t.station === "subway" || t.subway === "yes" ? " Metro Station" : " Railway Station";
  if (kind === "busStop" && !/bus|stop/i.test(name)) name += " Bus Stop";
  const others = ["name", "name:en", "alt_name", "old_name", "short_name", "official_name", "name:kn", "name:hi"]
    .flatMap((key) => clean(t[key]).split(";").map(clean))
    .filter((other) => other && !name.toLowerCase().includes(other.toLowerCase()));
  const famous = t.wikidata || t.wikipedia ? 1 : 0;
  return { name, others: [...new Set(others)], place: t.place, kind, lat, lng, famous };
}

/** One entry per name and neighbourhood: a road is dozens of pieces, a campus a node and an outline. */
function mergeSameName(places) {
  const byName = new Map();
  for (const place of places) {
    const key = place.name.toLowerCase();
    if (!byName.has(key)) byName.set(key, []);
    byName.get(key).push(place);
  }
  const result = [];
  for (const group of byName.values()) {
    group.sort((a, b) => RANK[b.kind] - RANK[a.kind] || b.famous - a.famous);
    const clusters = [];
    for (const place of group) {
      const reach = place.kind === "road" ? 1200 : 300;
      const home = clusters.find((c) => c.some((p) => metres(p, place) < reach));
      if (home) home.push(place);
      else clusters.push([place]);
    }
    for (const cluster of clusters) {
      let best = cluster[0];
      if (best.kind === "road") {
        // The piece nearest the middle, so the point lies on the road.
        const middle = { lat: cluster.reduce((s, p) => s + p.lat, 0) / cluster.length, lng: cluster.reduce((s, p) => s + p.lng, 0) / cluster.length };
        best = cluster.reduce((a, b) => (metres(a, middle) <= metres(b, middle) ? a : b));
      }
      result.push({ ...best, others: [...new Set(cluster.flatMap((p) => p.others))], famous: Math.max(...cluster.map((p) => p.famous)) });
    }
  }
  return result;
}

const started = Date.now();
const [placeData, roadData] = [await overpass(PLACES_QUERY), await overpass(ROADS_QUERY)];
const raw = [...placeData.elements, ...roadData.elements];
const places = mergeSameName(raw.map(toPlace).filter(Boolean));

// Which area each place is in: the nearest area centre. Suburbs are large and their names are the
// ones people know, so they win over a small layout next door. An area is placed by its suburb only,
// and a suburb or town stands on its own.
const areas = raw.filter((e) => /^(suburb|quarter|neighbourhood|town|village)$/.test(e.tags.place ?? "")).map((e) => ({ ...toPlace(e), suburb: e.tags.place === "suburb" })).filter((a) => a.name);
const areaNames = [];
const areaIndex = new Map();
function areaOf(place) {
  if (place.place === "suburb" || place.place === "town") return -1;
  let best = null;
  let bestScore = 2000;
  for (const area of areas) {
    if (area.name === place.name || (place.kind === "area" && !area.suburb)) continue;
    const score = metres(area, place) * (area.suburb ? 0.4 : 1);
    if (score < bestScore) [best, bestScore] = [area, score];
  }
  if (!best) return -1;
  if (!areaIndex.has(best.name)) areaIndex.set(best.name, areaNames.push(best.name) - 1);
  return areaIndex.get(best.name);
}

const rows = places
  .map((p) => [p.name, p.others.join("|"), RANK[p.kind] * 2 + p.famous, Math.round(p.lat * 1e5), Math.round(p.lng * 1e5), areaOf(p)])
  .sort((a, b) => a[0].localeCompare(b[0], "en") || a[3] - b[3]);

// Column by column, one text per column: a third smaller to download than a list of rows.
const output = {
  source: "© OpenStreetMap contributors, ODbL (https://www.openstreetmap.org/copyright)",
  date: placeData.osm3s.timestamp_osm_base,
  city: "Bengaluru",
  box: BOX,
  areas: areaNames,
  names: rows.map((r) => r[0]).join("\n"),
  others: rows.map((r) => r[1]).join("\n"),
  ranks: rows.map((r) => r[2]),
  lats: rows.map((r) => r[3] - Math.round(BOX.south * 1e5)),
  lngs: rows.map((r) => r[4] - Math.round(BOX.west * 1e5)),
  areaOf: rows.map((r) => r[5]),
};
await mkdir(dirname(OUT), { recursive: true });
await writeFile(OUT, JSON.stringify(output));
console.log(`${rows.length} places and roads in ${areaNames.length} areas (from ${raw.length} OSM objects), ${Math.round((Date.now() - started) / 1000)} s`);
