package com.saferoute.ingest;

import com.fasterxml.jackson.databind.JsonNode;
import com.saferoute.common.ApiException;
import com.saferoute.common.HttpFetcher;
import com.saferoute.common.Json;
import com.saferoute.config.SafeRouteProperties;
import com.saferoute.geo.BBox;
import com.saferoute.geo.LatLng;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Names and positions of the city's neighbourhoods from OpenStreetMap
 * (place=suburb/neighbourhood/quarter/locality), used to find which locality a
 * news headline or article is about without an AI model.
 */
@Component
public class LocalityGazetteer {

    public record Place(String name, String key, LatLng center, int radiusMeters) {}

    private static final Set<String> STOP_NAMES = Set.of(
            "market", "colony", "layout", "nagar", "extension", "stage", "phase", "block", "city", "town", "station",
            "main road", "cross", "circle", "east", "west", "north", "south", "central", "new", "old");

    private static final Logger log = LoggerFactory.getLogger(LocalityGazetteer.class);

    private final HttpFetcher http;
    private final SafeRouteProperties properties;
    /** Saved Overpass answer; neighbourhood names rarely change and Overpass is often overloaded. */
    private final Path cacheFile;
    private volatile List<Place> places;

    public LocalityGazetteer(HttpFetcher http, SafeRouteProperties properties) {
        this(http, properties, null);
    }

    @Autowired
    public LocalityGazetteer(HttpFetcher http, SafeRouteProperties properties,
                             @Value("${saferoute.backfill.localities-file:./data/localities.json}") String cacheFile) {
        this.http = http;
        this.properties = properties;
        this.cacheFile = cacheFile == null || cacheFile.isBlank() ? null : Path.of(cacheFile);
    }

    /** Loads the gazetteer once (saved file, else Overpass), then serves it from memory. */
    public synchronized List<Place> places() {
        if (places != null) return places;
        if (cacheFile != null && Files.isRegularFile(cacheFile)) {
            try {
                List<Place> cached = parse(Files.readString(cacheFile), properties.city().aliases(), properties.safety());
                if (!cached.isEmpty()) {
                    places = cached;
                    return places;
                }
            } catch (IOException | ApiException e) {
                log.warn("Ignoring unreadable locality file {}: {}", cacheFile, e.getMessage());
            }
        }
        if (cacheFile != null) {
            // A fresh deployment has no saved file: use the copy shipped with the app before asking Overpass.
            try {
                String seed = com.saferoute.common.Seeds.read("localities.json.gz");
                List<Place> shipped = seed == null ? List.of() : parse(seed, properties.city().aliases(), properties.safety());
                if (!shipped.isEmpty()) {
                    log.info("Locality names loaded from the copy shipped with the app: {} places", shipped.size());
                    places = shipped;
                    return places;
                }
            } catch (RuntimeException e) {
                log.warn("Ignoring the locality names shipped with the app: {}", e.getMessage());
            }
        }
        SafeRouteProperties.BBoxConfig b = properties.city().bbox();
        String box = String.format(Locale.ROOT, "%.4f,%.4f,%.4f,%.4f", b.south(), b.west(), b.north(), b.east());
        String query = "[out:json][timeout:90];nwr[\"place\"~\"^(suburb|neighbourhood|quarter|locality|village)$\"](" + box + ");out center tags;";
        String body = "data=" + URLEncoder.encode(query, StandardCharsets.UTF_8);
        // The Overpass setting may list several mirrors (comma-separated); try each until one answers,
        // since the public servers are often busy. (OverpassClient does the same for routing.)
        List<String> urls = java.util.Arrays.stream(properties.providers().overpassUrl().split(","))
                .map(String::trim).filter(u -> !u.isEmpty()).toList();
        ApiException last = null;
        for (String url : urls) {
            try {
                HttpFetcher.Response r = http.postForm(url, Map.of("Accept", "application/json"), body,
                        Duration.ofSeconds(120), 32 * 1024 * 1024);
                if (r.ok()) {
                    places = parse(r.body(), properties.city().aliases(), properties.safety());
                    saveCache(r.body());
                    return places;
                }
                last = new ApiException(ApiException.Code.UPSTREAM_UNAVAILABLE, "Couldn't load locality names (HTTP " + r.status() + ").");
            } catch (ApiException e) {
                last = e;
            }
        }
        throw last != null ? last : new ApiException(ApiException.Code.UPSTREAM_UNAVAILABLE, "Couldn't load locality names.");
    }

    private void saveCache(String body) {
        if (cacheFile == null || places.isEmpty()) return;
        try {
            Path parent = cacheFile.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            Files.writeString(cacheFile, body);
        } catch (IOException e) {
            log.warn("Couldn't save locality file {}: {}", cacheFile, e.getMessage());
        }
    }

    static List<Place> parse(String body, List<String> cityAliases, SafeRouteProperties.Safety safety) {
        JsonNode root = Json.parse(body, "OpenStreetMap");
        Set<String> cityKeys = new HashSet<>();
        for (String a : cityAliases) cityKeys.add(normalize(a));
        List<Place> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JsonNode e : root.path("elements")) {
            JsonNode point = "node".equals(e.path("type").asText()) ? e : e.path("center");
            if (!point.has("lat")) continue;
            LatLng center;
            try {
                center = new LatLng(point.path("lat").asDouble(), point.path("lon").asDouble());
            } catch (IllegalArgumentException ex) {
                continue;
            }
            JsonNode tags = e.path("tags");
            String type = tags.path("place").asText("");
            int radius = switch (type) {
                case "suburb" -> 1200;
                case "village" -> 900;
                default -> 600;
            };
            radius = Math.max(safety.minIncidentRadiusMeters(), Math.min(safety.maxIncidentRadiusMeters(), radius));
            for (String field : List.of("name:en", "name", "alt_name", "old_name")) {
                for (String name : tags.path(field).asText("").split(";")) {
                    String clean = name.trim();
                    String key = normalize(clean);
                    if (key.length() < 4 || STOP_NAMES.contains(key) || cityKeys.contains(key) || !key.matches(".*[a-z].*")) continue;
                    if (!seen.add(key)) continue;
                    out.add(new Place(clean, key, center, radius));
                }
            }
        }
        // Longest names first, so "JP Nagar 6th Phase" wins over "JP Nagar".
        out.sort(Comparator.comparingInt((Place p) -> p.key().length()).reversed());
        return List.copyOf(out);
    }

    /** Finds the most specific locality named in the text. */
    public static Optional<Place> find(String text, List<Place> places) {
        String padded = " " + normalize(text) + " ";
        for (Place p : places) {
            if (padded.contains(" " + p.key() + " ")) return Optional.of(p);
        }
        return Optional.empty();
    }

    /**
     * Lower-case, letters/digits only, and initials joined: "J. P. Nagar" and "JP Nagar" both become "jp nagar".
     */
    public static String normalize(String text) {
        if (text == null) return "";
        String s = text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
        // join runs of single letters: "j p nagar" -> "jp nagar"
        String prev;
        do {
            prev = s;
            s = s.replaceAll("(^|\\s)(\\p{L})\\s(?=\\p{L}(\\s|$))", "$1$2");
        } while (!s.equals(prev));
        return s.replaceAll("\\s+", " ");
    }

    /** For tests. */
    void setPlaces(List<Place> places) {
        this.places = places;
    }

    public static BBox around(Place p) {
        return BBox.around(List.of(p.center())).expand(p.radiusMeters());
    }
}
