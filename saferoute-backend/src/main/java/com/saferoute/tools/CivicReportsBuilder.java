package com.saferoute.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Builds the citizen-complaints grid the Community factor uses ({@code seed/civic-reports.json.gz})
 * from the last 12 months of complaints Bengaluru residents filed with BBMP (Sahaaya portal, Namma
 * Bengaluru app) about broken street lights, stray dogs and footpaths.
 *
 * <p>Complaints only name a ward, and since 2025 the ward names no longer match any published
 * boundary map. So each ward name is placed at a centre (a 2022 or 2012 ward, or an OpenStreetMap
 * locality, allowing spelling variants), and the counts are spread with a ~1 km Gaussian kernel over
 * the 15-arc-second cells (the night-light grid) inside the 2022 city limits. A cell's value is
 * complaints per km² per year around it.
 *
 * <p>Run with {@code ./gradlew civicReports}. Downloads go to {@code tools/civic-data} (ignored
 * by git) and are reused on later runs.
 */
public final class CivicReportsBuilder {

    static final String GRIEVANCES_URL = "https://raw.githubusercontent.com/Vonter/bbmp-citizen-grievances/main/data/citizen-grievances.csv.gz";
    static final String WARDS_URL = "https://raw.githubusercontent.com/datameet/Municipal_Spatial_Data/master/Bangalore/BBMP.geojson";
    static final String OLD_WARDS_URL = "https://raw.githubusercontent.com/datameet/Municipal_Spatial_Data/master/Bangalore/BBMP_oldWards.geojson";
    static final String SOURCE = "BBMP Sahaaya citizen grievances, compiled by github.com/Vonter/bbmp-citizen-grievances (ODbL 1.0); "
            + "ward maps: datameet Municipal_Spatial_Data (CC BY-SA 2.5 IN); localities: OpenStreetMap (ODbL)";
    static final int CELLS_PER_DEGREE = 240;
    /** Spread of each ward's complaints: about the radius of a ward. */
    static final double SIGMA_KM = 0.9;

    enum Group { DARK, DOGS, FOOTPATH }

    record Ward(String name, List<double[][]> rings, double centreLat, double centreLng,
                double south, double west, double north, double east) {
        boolean contains(double lat, double lng) {
            if (lat < south || lat > north || lng < west || lng > east) return false;
            for (double[][] ring : rings) if (inRing(ring, lat, lng)) return true;
            return false;
        }
    }

    /** Where ward names point: ward centres (2022, 2012) and locality centres, by normalised name. */
    record Places(Map<String, double[]> wards2022, Map<String, double[]> wards2012, Map<String, double[]> localities) {
        double[] locate(String name) {
            String n = norm(name);
            if (n.isEmpty()) return null;
            for (Map<String, double[]> m : List.of(wards2022, wards2012, localities)) {
                if (m.containsKey(n)) return m.get(n);
            }
            // Transliteration variants: "Bellandur"/"Bellanduru", "Chikpete"/"Chickpete", "Vijay Nagar"/"Vijayanagar".
            for (Map<String, double[]> m : List.of(wards2022, wards2012, localities)) {
                String close = closest(n, m.keySet());
                if (close != null) return m.get(close);
            }
            return null;
        }
    }

    private CivicReportsBuilder() {}

    public static void main(String[] args) throws Exception {
        Path cache = Path.of(args.length > 0 ? args[0] : "tools/civic-data");
        Path out = Path.of(args.length > 1 ? args[1] : "src/main/resources/seed/civic-reports.json.gz");
        Path localitiesFile = Path.of(args.length > 2 ? args[2] : "data/localities.json");
        Files.createDirectories(cache);
        Path grievances = download(GRIEVANCES_URL, cache.resolve("citizen-grievances.csv.gz"));
        Path wardsFile = download(WARDS_URL, cache.resolve("BBMP.geojson"));
        Path oldWardsFile = download(OLD_WARDS_URL, cache.resolve("BBMP_oldWards.geojson"));

        ObjectMapper json = new ObjectMapper();
        List<Ward> wards = readWards(json.readTree(wardsFile.toFile()));
        Map<String, double[]> wards2022 = new HashMap<>();
        for (Ward w : wards) wards2022.putIfAbsent(norm(w.name()), new double[] {w.centreLat(), w.centreLng()});
        Map<String, double[]> wards2012 = new HashMap<>();
        for (JsonNode f : json.readTree(oldWardsFile.toFile()).path("features")) {
            JsonNode p = f.path("properties");
            if (p.hasNonNull("WARD_NAME") && p.hasNonNull("LAT")) {
                wards2012.putIfAbsent(norm(p.get("WARD_NAME").asText()), new double[] {p.get("LAT").asDouble(), p.get("LON").asDouble()});
            }
        }
        Map<String, double[]> localities = new HashMap<>();
        if (Files.exists(localitiesFile)) {
            for (JsonNode e : json.readTree(localitiesFile.toFile()).path("elements")) {
                JsonNode at = "node".equals(e.path("type").asText()) ? e : e.path("center");
                if (!at.has("lat")) continue;
                for (String field : List.of("name", "name:en", "alt_name")) {
                    for (String n : e.path("tags").path(field).asText("").split(";")) {
                        if (!n.isBlank()) localities.putIfAbsent(norm(n), new double[] {at.get("lat").asDouble(), at.get("lon").asDouble()});
                    }
                }
            }
        }
        Places places = new Places(wards2022, wards2012, localities);

        // Pass 1: the newest plausible date (the file has a few typos like 1900 and 2048).
        LocalDate today = LocalDate.now();
        LocalDate newest = LocalDate.of(2000, 1, 1);
        try (Reader r = csv(grievances)) {
            List<String> header = readRecord(r);
            int iDate = header.indexOf("Grievance Date");
            List<String> rec;
            while ((rec = readRecord(r)) != null) {
                LocalDate d = date(rec, iDate);
                if (d != null && !d.isAfter(today) && d.isAfter(newest)) newest = d;
            }
        }
        LocalDate from = newest.minusYears(1);

        // Pass 2: complaints per place and group in the last 12 months.
        Map<String, double[]> resolved = new HashMap<>();
        Map<String, double[]> perPlace = new LinkedHashMap<>(); // "lat,lng" -> {lat, lng, dark, dogs, footpath}
        int considered = 0, matched = 0;
        Map<String, Integer> unmatched = new HashMap<>();
        double[] none = new double[0];
        try (Reader r = csv(grievances)) {
            List<String> header = readRecord(r);
            int iSub = header.indexOf("Sub Category"), iDate = header.indexOf("Grievance Date"), iWard = header.indexOf("Ward Name");
            List<String> rec;
            while ((rec = readRecord(r)) != null) {
                if (rec.size() <= Math.max(iWard, Math.max(iSub, iDate))) continue;
                Group g = group(rec.get(iSub));
                LocalDate d = date(rec, iDate);
                if (g == null || d == null || !d.isAfter(from) || d.isAfter(newest)) continue;
                considered++;
                String ward = rec.get(iWard);
                double[] at = resolved.computeIfAbsent(ward, n -> {
                    double[] p = places.locate(n);
                    return p == null ? none : p;
                });
                if (at.length == 0) {
                    unmatched.merge(ward, 1, Integer::sum);
                    continue;
                }
                matched++;
                perPlace.computeIfAbsent(at[0] + "," + at[1], k -> new double[] {at[0], at[1], 0, 0, 0})[2 + g.ordinal()]++;
            }
        }

        // Spread each place's complaints over the cells inside the city limits.
        double south = 90, west = 180, north = -90, east = -180;
        for (Ward w : wards) {
            south = Math.min(south, w.south());
            west = Math.min(west, w.west());
            north = Math.max(north, w.north());
            east = Math.max(east, w.east());
        }
        double kernelNorm = 1 / (2 * Math.PI * SIGMA_KM * SIGMA_KM);
        ObjectNode root = json.createObjectNode();
        root.put("source", SOURCE);
        root.put("from", from.plusDays(1).toString());
        root.put("to", newest.toString());
        root.put("complaints", matched);
        root.put("matchedShare", considered == 0 ? 0 : Math.round(1000.0 * matched / considered) / 1000.0);
        root.put("cellsPerDegree", CELLS_PER_DEGREE);
        root.put("sigmaKm", SIGMA_KM);
        root.put("columns", "row,col,darkStreetsPerKm2,strayDogsPerKm2,footpathsPerKm2");
        ArrayNode cells = root.putArray("cells");
        int cellCount = 0;
        for (int row = (int) Math.floor(south * CELLS_PER_DEGREE); row <= (int) Math.floor(north * CELLS_PER_DEGREE); row++) {
            for (int col = (int) Math.floor(west * CELLS_PER_DEGREE); col <= (int) Math.floor(east * CELLS_PER_DEGREE); col++) {
                double lat = (row + 0.5) / CELLS_PER_DEGREE, lng = (col + 0.5) / CELLS_PER_DEGREE;
                boolean inside = false;
                for (Ward w : wards) {
                    if (w.contains(lat, lng)) {
                        inside = true;
                        break;
                    }
                }
                if (!inside) continue;
                double[] v = new double[3];
                double kx = 111.320 * Math.cos(Math.toRadians(lat)), ky = 110.574;
                for (double[] p : perPlace.values()) {
                    double dx = (p[1] - lng) * kx, dy = (p[0] - lat) * ky;
                    double d2 = dx * dx + dy * dy;
                    if (d2 > 16 * SIGMA_KM * SIGMA_KM) continue;
                    double w = kernelNorm * Math.exp(-d2 / (2 * SIGMA_KM * SIGMA_KM));
                    for (int k = 0; k < 3; k++) v[k] += p[2 + k] * w;
                }
                cells.addArray().add(row).add(col).add(round1(v[0])).add(round1(v[1])).add(round1(v[2]));
                cellCount++;
            }
        }
        Files.createDirectories(out.toAbsolutePath().getParent());
        try (OutputStream o = new GZIPOutputStream(Files.newOutputStream(out))) {
            json.writeValue(o, root);
        }
        System.out.printf(Locale.ROOT, "Complaints %s..%s: %d considered, %d placed at %d places (%.0f%%); %d grid cells -> %s%n",
                from.plusDays(1), newest, considered, matched, perPlace.size(), considered == 0 ? 0.0 : 100.0 * matched / considered,
                cellCount, out);
        unmatched.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(8)
                .forEach(e -> System.out.println("  no place found for ward name: " + e.getKey() + " (" + e.getValue() + ")"));
    }

    private static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }

    static Group group(String subCategory) {
        String s = subCategory.toLowerCase(Locale.ROOT);
        if (s.contains("street light") && !s.contains("day time") && !s.contains("switched on")) return Group.DARK;
        if (s.contains("dog") && (s.contains("stray") || s.contains("bite") || s.contains("rabid"))) return Group.DOGS;
        if (s.contains("footpath")) return Group.FOOTPATH;
        return null;
    }

    /** The one name within two edits of {@code n} (names of 6+ letters only), or null if none or several. */
    static String closest(String n, Collection<String> names) {
        if (n.length() < 6) return null;
        String best = null;
        int bestD = 3, ties = 0;
        for (String c : names) {
            if (Math.abs(c.length() - n.length()) > 2 || c.length() < 6) continue;
            int d = editDistance(n, c, bestD);
            if (d < bestD) {
                bestD = d;
                best = c;
                ties = 0;
            } else if (d == bestD && best != null) {
                ties++;
            }
        }
        return bestD <= 2 && ties == 0 ? best : null;
    }

    /** Levenshtein distance; gives up and returns {@code limit + 1} once it must be above {@code limit}. */
    static int editDistance(String a, String b, int limit) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            int rowMin = cur[0];
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
                rowMin = Math.min(rowMin, cur[j]);
            }
            if (rowMin > limit) return limit + 1;
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }

    static String norm(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("\\bward\\b", "").replaceAll("[^a-z0-9]", "");
    }

    static List<Ward> readWards(JsonNode geo) {
        List<Ward> out = new ArrayList<>();
        for (JsonNode f : geo.path("features")) {
            String name = f.path("properties").path("KGISWardName").asText("");
            JsonNode g = f.path("geometry");
            List<double[][]> rings = new ArrayList<>();
            if ("Polygon".equals(g.path("type").asText())) {
                rings.add(ring(g.path("coordinates").get(0)));
            } else if ("MultiPolygon".equals(g.path("type").asText())) {
                for (JsonNode poly : g.path("coordinates")) rings.add(ring(poly.get(0)));
            }
            if (name.isBlank() || rings.isEmpty()) continue;
            double s = 90, w = 180, n = -90, e = -180;
            double[][] largest = rings.get(0);
            for (double[][] r : rings) {
                for (double[] p : r) {
                    s = Math.min(s, p[1]);
                    n = Math.max(n, p[1]);
                    w = Math.min(w, p[0]);
                    e = Math.max(e, p[0]);
                }
                if (r.length > largest.length) largest = r;
            }
            double cLat = 0, cLng = 0;
            for (double[] p : largest) {
                cLat += p[1];
                cLng += p[0];
            }
            out.add(new Ward(name, rings, cLat / largest.length, cLng / largest.length, s, w, n, e));
        }
        return out;
    }

    private static double[][] ring(JsonNode coords) {
        double[][] r = new double[coords.size()][];
        for (int i = 0; i < coords.size(); i++) r[i] = new double[] {coords.get(i).get(0).asDouble(), coords.get(i).get(1).asDouble()};
        return r;
    }

    static boolean inRing(double[][] ring, double lat, double lng) {
        boolean inside = false;
        for (int i = 0, j = ring.length - 1; i < ring.length; j = i++) {
            double yi = ring[i][1], yj = ring[j][1], xi = ring[i][0], xj = ring[j][0];
            if ((yi > lat) != (yj > lat) && lng < (xj - xi) * (lat - yi) / (yj - yi) + xi) inside = !inside;
        }
        return inside;
    }

    private static LocalDate date(List<String> rec, int iDate) {
        if (rec.size() <= iDate) return null;
        String s = rec.get(iDate);
        if (s.length() < 10) return null;
        try {
            LocalDate d = LocalDate.parse(s.substring(0, 10));
            return d.getYear() >= 2015 ? d : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Reader csv(Path gz) throws IOException {
        return new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(gz)), StandardCharsets.UTF_8), 1 << 16);
    }

    /** One RFC 4180 record (quoted fields may hold commas, quotes and line breaks); null at the end. */
    static List<String> readRecord(Reader r) throws IOException {
        List<String> out = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false, any = false;
        int c;
        while ((c = r.read()) != -1) {
            any = true;
            char ch = (char) c;
            if (quoted) {
                if (ch == '"') {
                    r.mark(1);
                    int next = r.read();
                    if (next == '"') field.append('"');
                    else {
                        quoted = false;
                        if (next != -1) r.reset();
                    }
                } else field.append(ch);
            } else if (ch == '"') quoted = true;
            else if (ch == ',') {
                out.add(field.toString());
                field.setLength(0);
            } else if (ch == '\n') {
                out.add(field.toString());
                return out;
            } else if (ch != '\r') field.append(ch);
        }
        if (!any) return null;
        out.add(field.toString());
        return out;
    }

    private static Path download(String url, Path target) throws IOException, InterruptedException {
        if (Files.exists(target) && Files.size(target) > 0) return target;
        System.out.println("Downloading " + url);
        HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(30)).build();
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(10))
                .header("User-Agent", "SafeRoute data builder").GET().build();
        HttpResponse<InputStream> res = client.send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (res.statusCode() != 200) throw new IOException("HTTP " + res.statusCode() + " for " + url);
        Path tmp = target.resolveSibling(target.getFileName() + ".part");
        try (InputStream in = res.body()) {
            Files.copy(in, tmp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return target;
    }
}
