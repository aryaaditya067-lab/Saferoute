package com.saferoute.route;

import com.fasterxml.jackson.databind.JsonNode;
import com.saferoute.geo.Geo;
import com.saferoute.geo.LatLng;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Citizens' complaints to BBMP around each 15-arc-second cell of the city (complaints per km² per
 * year about broken street lights, stray dogs and footpaths), built by
 * {@code com.saferoute.tools.CivicReportsBuilder}.
 */
public final class CivicGrid {

    /** How much each kind of complaint matters for a travel mode. */
    public record Weights(double darkStreets, double strayDogs, double footpaths) {
        public static Weights forMode(TravelMode mode) {
            return switch (mode) {
                case WALKING -> new Weights(0.55, 0.25, 0.20);
                case CYCLING -> new Weights(0.70, 0.15, 0.15);
                default -> new Weights(1, 0, 0);
            };
        }
    }

    private final int cellsPerDegree;
    private final Map<Long, double[]> cells = new HashMap<>();
    /** Each kind's values over all cells, sorted, for percentiles. */
    private final double[][] sorted = new double[3][];
    private final double[] median = new double[3];
    private final String from;
    private final String to;
    private final String source;

    private CivicGrid(int cellsPerDegree, List<double[]> rows, String from, String to, String source) {
        this.cellsPerDegree = cellsPerDegree;
        this.from = from;
        this.to = to;
        this.source = source;
        for (int k = 0; k < 3; k++) sorted[k] = new double[rows.size()];
        for (int i = 0; i < rows.size(); i++) {
            double[] r = rows.get(i);
            cells.put(key((long) r[0], (long) r[1]), new double[] {r[2], r[3], r[4]});
            for (int k = 0; k < 3; k++) sorted[k][i] = r[2 + k];
        }
        for (int k = 0; k < 3; k++) {
            Arrays.sort(sorted[k]);
            median[k] = sorted[k].length == 0 ? 0 : sorted[k][sorted[k].length / 2];
        }
    }

    /** Reads the builder's JSON. */
    public static CivicGrid parse(JsonNode root) {
        List<double[]> rows = new java.util.ArrayList<>();
        for (JsonNode c : root.path("cells")) {
            if (c.size() < 5) continue;
            rows.add(new double[] {c.get(0).asDouble(), c.get(1).asDouble(), c.get(2).asDouble(), c.get(3).asDouble(), c.get(4).asDouble()});
        }
        return new CivicGrid(root.path("cellsPerDegree").asInt(240), rows, root.path("from").asText(null),
                root.path("to").asText(null), root.path("source").asText(""));
    }

    private static long key(long row, long col) {
        return row * 10_000_000L + col;
    }

    public int size() {
        return cells.size();
    }

    /** Complaints per km² per year. */
    public record Density(double darkStreets, double strayDogs, double footpaths) {}

    /** The middle value over all cells of the city. */
    public Density cityMedian() {
        return new Density(median[0], median[1], median[2]);
    }

    /** Average over the cells whose centre is within the radius, or null where there are none. */
    public Density around(LatLng center, double radiusMeters) {
        double dLat = radiusMeters / 111_320d, dLng = dLat / Math.cos(Math.toRadians(center.lat()));
        double[] sum = new double[3];
        int n = 0;
        for (long row = (long) Math.floor((center.lat() - dLat) * cellsPerDegree); row <= Math.floor((center.lat() + dLat) * cellsPerDegree); row++) {
            for (long col = (long) Math.floor((center.lng() - dLng) * cellsPerDegree); col <= Math.floor((center.lng() + dLng) * cellsPerDegree); col++) {
                double[] v = cells.get(key(row, col));
                if (v == null) continue;
                LatLng cell = new LatLng((row + 0.5) / cellsPerDegree, (col + 0.5) / cellsPerDegree);
                if (Geo.distanceMeters(center, cell) > radiusMeters) continue;
                for (int k = 0; k < 3; k++) sum[k] += v[k];
                n++;
            }
        }
        return n == 0 ? null : new Density(round(sum[0] / n, 1), round(sum[1] / n, 1), round(sum[2] / n, 1));
    }

    public String from() {
        return from;
    }

    public String to() {
        return to;
    }

    public String source() {
        return source;
    }

    public String period() {
        return from + ".." + to;
    }

    /** Values around a point (dark streets, stray dogs, footpaths per km²), or null outside the city. */
    double[] at(LatLng p) {
        return cells.get(key((long) Math.floor(p.lat() * cellsPerDegree), (long) Math.floor(p.lng() * cellsPerDegree)));
    }

    /** Share of the city's cells with fewer complaints of this kind (ties count half). */
    double percentile(int kind, double value) {
        double[] s = sorted[kind];
        if (s.length == 0) return 0;
        int lo = lowerBound(s, value), hi = upperBound(s, value);
        return (lo + 0.5 * (hi - lo)) / s.length;
    }

    /** Complaints along the route's samples, compared with the rest of the city. */
    public RouteSafety.Civic measure(List<LatLng> samples, Weights w) {
        if (samples.isEmpty()) return RouteSafety.Civic.unavailable();
        double total = w.darkStreets() + w.strayDogs() + w.footpaths();
        int covered = 0;
        double score = 0, dark = 0, dogs = 0, foot = 0;
        for (LatLng p : samples) {
            double[] v = at(p);
            if (v == null) continue;
            covered++;
            dark += v[0];
            dogs += v[1];
            foot += v[2];
            score += (w.darkStreets() * percentile(0, v[0]) + w.strayDogs() * percentile(1, v[1])
                    + w.footpaths() * percentile(2, v[2])) / total;
        }
        double share = covered / (double) samples.size();
        if (covered == 0) return RouteSafety.Civic.unavailable();
        return new RouteSafety.Civic(share >= 0.5, round(share, 3), round(score / covered, 3),
                round(dark / covered, 1), round(dogs / covered, 1), round(foot / covered, 1),
                median[0], median[1], median[2], from, to);
    }

    private static int lowerBound(double[] a, double v) {
        int lo = 0, hi = a.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (a[mid] < v) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    private static int upperBound(double[] a, double v) {
        int lo = 0, hi = a.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (a[mid] <= v) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    private static double round(double v, int places) {
        double f = Math.pow(10, places);
        return Math.round(v * f) / f;
    }
}
