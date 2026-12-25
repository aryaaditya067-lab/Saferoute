/**
 * Shared domain types.
 *
 * These are the contract between the UI and the service layer. The future
 * Java Spring Boot backend is expected to return data in these same shapes,
 * so the UI never needs to know which provider produced it.
 */

export interface Coordinates {
  lat: number;
  lng: number;
}

/** How a location was obtained. Drives icons and labels in the UI. */
export type LocationSource = "search" | "geolocation" | "map" | "saved";

export interface Location extends Coordinates {
  /** Stable id (provider id for search results, generated otherwise). */
  id: string;
  /** Primary, short label, e.g. "Cubbon Park" or "Current location". */
  name: string;
  /** Secondary address line, when known. */
  address?: string;
  source: LocationSource;
  /** Horizontal accuracy in metres (geolocation only). */
  accuracyMeters?: number;
}

export type TravelMode = "driving" | "cycling" | "walking";

export type RouteLabel = "fastest" | "balanced" | "safest";

/** Measured facts about one route, computed by the SafeRoute backend. */
export interface RouteSafety {
  crime: {
    available: boolean;
    incidentCount: number;
    violentCount: number;
    propertyCount: number;
    exposure: number;
    incidentIds: number[];
    /** Metres from the route to the closest reported incident; null when none is near. */
    nearestMeters: number | null;
  };
  /**
   * Community signals: spots app users reported (confirmed by several people) within 150 m of the
   * route, and citizens' complaints to BBMP around it (`civic`).
   */
  community: {
    available: boolean;
    spotCount: number;
    categories: string[];
    exposure: number;
    nearestMeters: number | null;
    civic?: CivicComplaints;
  };
  lighting: { available: boolean; litFraction: number; unlitFraction: number; unknownFraction: number };
  /** Share of the route on main roads (trunk/primary/secondary/tertiary) vs smaller streets. */
  roads: { available: boolean; mainRoadFraction: number; minorRoadFraction: number };
  /** Shops, eateries, banks/ATMs… within 100 m of the route. */
  activity: { available: boolean; placeCount: number; placesPerKm: number };
  police: { available: boolean; coverageFraction: number; nearbyCount: number };
  hospital: { available: boolean; coverageFraction: number; nearbyCount: number };
  /**
   * NASA Black Marble satellite night-time brightness. darkFraction: share of the route in the
   * city's darkest third; coveredFraction: share with satellite data. Optional for older backends.
   */
  nightLight?: {
    available: boolean;
    darkFraction: number;
    coveredFraction: number;
    meanRadiance: number;
    /** 0 = as bright as the brightest parts of the city, 1 = no light. */
    meanDarkness?: number;
    /** Longest continuous stretch through the city's darkest third, metres. */
    longestDarkMeters?: number;
    /** Dark stretches (150 m+) as [lat, lng] polylines, for the map. */
    darkStretches?: Array<Array<[number, number]>>;
  };
  /**
   * Shops and amenities within 100 m whose OpenStreetMap hours say they are open at the
   * city's local time `checkedAt` ("HH:mm"). Places without readable hours aren't counted.
   */
  openNow?: { available: boolean; withHours: number; openNow: number; checkedAt: string | null };
  /** Relative ranking value across this response's routes (lower is safer). Not a score to display. */
  riskIndex: number | null;
}

/**
 * Complaints Bengaluru residents filed with BBMP (Sahaaya / Namma Bengaluru) around a route, per
 * km² per year, next to the city's median. `from`/`to`: the 12 months covered (YYYY-MM-DD).
 */
export interface CivicComplaints {
  available: boolean;
  coveredFraction: number;
  /** Average city percentile along the route, 0..1, weighted for the travel mode. */
  score: number;
  darkStreetsPerKm2: number;
  strayDogsPerKm2: number;
  footpathsPerKm2: number;
  cityDarkStreetsPerKm2: number;
  cityStrayDogsPerKm2: number;
  cityFootpathsPerKm2: number;
  from: string | null;
  to: string | null;
}

export type SafetyFactor = "crime" | "community" | "nightLight" | "darkness" | "mainRoads" | "activity" | "police" | "hospital";

/** How the backend ranked the routes in a response. */
export interface SafetyMethod {
  crimeDataAvailable: boolean;
  crimeDataNote: string;
  osmDataAvailable: boolean;
  factorsUsed: SafetyFactor[];
  weights: Partial<Record<SafetyFactor, number>>;
  incidentWindowDays: number;
  serviceRadiusMeters: number;
  lastCrimeUpdateAt: string | null;
}

export interface Route {
  id: string;
  /** Order returned by the provider; 0 is the provider's recommended route. */
  index: number;
  /** Polyline in [lat, lng] order. */
  geometry: Coordinates[];
  distanceMeters: number;
  durationSeconds: number;
  /** Major roads used, e.g. "Outer Ring Road, Hosur Road". May be empty. */
  summary: string;
  /** Present when the backend ranked the routes. */
  labels?: RouteLabel[];
  safety?: RouteSafety;
  /** Walking only: police stations and hospitals near this route, nearest first. */
  helpPoints?: HelpPoint[] | null;
}

/** A police station or hospital near a walking route (OpenStreetMap). */
export interface HelpPoint {
  kind: "police" | "hospital";
  name: string;
  lat: number;
  lng: number;
  /** Metres from the route. */
  distanceMeters: number;
}

export interface RouteRequest {
  pickup: Location;
  destination: Location;
  mode: TravelMode;
  /** Ask the provider for alternative routes when available. */
  alternatives: boolean;
}

export interface RouteResponse {
  routes: Route[];
  mode: TravelMode;
  pickup: Coordinates;
  destination: Coordinates;
  /** Human-readable provider name for attribution. */
  provider: string;
  /** ISO timestamp of when the routes were computed. */
  computedAt: string;
  /** Present when the backend ranked the routes. */
  safety?: SafetyMethod;
  /** Walking only: metro stations near the start and the end. */
  transit?: TransitInfo | null;
}

/** A metro station (OpenStreetMap). Hours fields are null when no readable hours exist. */
export interface TransitStation {
  name: string;
  lat: number;
  lng: number;
  /** Distance from the start or end point; null in the full station list. */
  distanceMeters: number | null;
  /** Today's hours, e.g. "05:00–23:00". */
  hoursToday: string | null;
  openNow: boolean | null;
  /** Where the hours came from, e.g. "OpenStreetMap". */
  hoursSource: string | null;
  network: string | null;
}

export interface TransitInfo {
  nearStart: TransitStation | null;
  nearEnd: TransitStation | null;
  stations: TransitStation[];
  /** City local time used for "open now", "HH:mm". */
  localTime: string;
  dataAvailable: boolean;
  note: string;
}

/** A crime reported in the news, located at locality level (from the backend). */
export interface Incident {
  id: number;
  crimeType: string;
  crimeLabel: string;
  category: "violent" | "property";
  headline: string;
  locality: string;
  lat: number;
  lng: number;
  /** Radius of the reported area in metres (localities are not exact addresses). */
  radiusMeters: number;
  /** YYYY-MM-DD */
  occurredOn: string;
  evidenceQuote: string;
  sources: Array<{ url: string; title: string | null; site: string | null; publishedOn: string | null }>;
}

export interface IncidentsResponse {
  incidents: Incident[];
  /** False until the backend has collected crime reports at least once. */
  dataAvailable: boolean;
  windowDays: number;
  lastUpdatedAt: string | null;
  city: string;
  sourceNote: string;
}

export type ReportCategory = "harassment" | "suspicious" | "dark_spot" | "deserted" | "poor_road";

/** Nearby reports of the same kind, grouped. Used for routing only when `confirmed`. */
export interface CommunitySpot {
  id: number;
  category: ReportCategory;
  categoryLabel: string;
  lat: number;
  lng: number;
  reportCount: number;
  /** Different people who reported it. */
  reporters: number;
  confirmed: boolean;
  latestAt: string;
  notes: string[];
  /** "in_progress" while officials work on it (missing from older backends). */
  status?: "new" | "in_progress";
}

export interface CommunitySpotsResponse {
  spots: CommunitySpot[];
  confirmThreshold: number;
  expiryDays: number;
  note: string;
}

// ---- Government Portal ---------------------------------------------------------

export interface GovSession {
  token: string;
  expiresAt: string;
  officer: { name: string; email: string };
}

export type GovPeriod = "4w" | "13w" | "12m" | "36m";
export type GovReportStatus = "new" | "in_progress" | "resolved";

export interface GovTrendBucket {
  /** First and last day, YYYY-MM-DD. */
  from: string;
  to: string;
  violent: number;
  property: number;
}

export interface GovArea {
  name: string;
  lat: number;
  lng: number;
  violent: number;
  property: number;
  topType: string;
}

export interface GovDashboard {
  city: string;
  period: GovPeriod;
  from: string;
  to: string;
  weekly: boolean;
  total: number;
  violent: number;
  property: number;
  areaCount: number;
  byType: Array<{ type: string; label: string; category: "violent" | "property"; count: number }>;
  trend: GovTrendBucket[];
  areas: GovArea[];
  /** Newest first; at most 1,500. */
  incidents: Incident[];
  lastUpdatedAt: string | null;
  historyLoading: boolean;
  sourceNote: string;
}

/** Citizens' reports of one thing at one place, with what officials did about it. */
export interface GovReport {
  id: number;
  category: ReportCategory;
  categoryLabel: string;
  lat: number;
  lng: number;
  area: string | null;
  reportCount: number;
  reporters: number;
  confirmed: boolean;
  firstAt: string;
  latestAt: string;
  notes: string[];
  status: GovReportStatus;
  /** Newest first. */
  history: Array<{ status: GovReportStatus; note: string | null; officerName: string; officerEmail: string; at: string }>;
}

export interface GovComplaints {
  from: string;
  to: string;
  source: string;
  kinds: Array<{
    id: string;
    label: string;
    /** Complaints per km² per year, like the areas' values. */
    cityMedian: number;
    areas: Array<{ name: string; lat: number; lng: number; perKm2: number }>;
  }>;
}

export interface MapBounds {
  south: number;
  west: number;
  north: number;
  east: number;
}

export type SavedPlaceKey = "home" | "work" | "college";

export interface SavedPlace {
  key: SavedPlaceKey;
  location: Location;
  savedAt: string;
}

export type SavedPlaces = Partial<Record<SavedPlaceKey, SavedPlace>>;

export interface GeoPosition extends Coordinates {
  accuracyMeters: number;
  timestamp: number;
}

/** Which state a map pick / map action should update. */
export type PickTarget =
  | { kind: "pickup" }
  | { kind: "destination" }
  | { kind: "saved"; key: SavedPlaceKey }
  | { kind: "report" };

export interface MapInsets {
  top: number;
  right: number;
  bottom: number;
  left: number;
}
