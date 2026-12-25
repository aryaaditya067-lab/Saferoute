package com.saferoute.community;

import com.saferoute.common.ApiException;
import com.saferoute.config.SafeRouteProperties;
import com.saferoute.geo.BBox;
import com.saferoute.geo.Geo;
import com.saferoute.geo.LatLng;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Community safety reports: submission with abuse limits, and grouping of nearby
 * reports into spots. A spot is "confirmed" (and used for routing) only when enough
 * different people reported the same thing in the same place.
 */
@Service
public class CommunityService {

    public record Submission(String category, Double lat, Double lng, String note, String deviceId) {}

    public record Spot(
            long id,
            String category,
            String categoryLabel,
            double lat,
            double lng,
            int reportCount,
            int reporters,
            boolean confirmed,
            String latestAt,
            List<String> notes,
            /** "new", or "in_progress" while officials work on it. Resolved spots are no longer listed. */
            String status) {}

    /**
     * A spot as officials see it, including resolved ones. {@code id}: its lowest report id;
     * {@code area}: the neighbourhood, or null when not looked up.
     */
    public record ManagedSpot(
            long id,
            String category,
            String categoryLabel,
            double lat,
            double lng,
            int reportCount,
            int reporters,
            boolean confirmed,
            String firstAt,
            String latestAt,
            List<String> notes,
            String status,
            List<ActionTaken> history,
            String area) {

        public ManagedSpot inArea(String name) {
            return new ManagedSpot(id, category, categoryLabel, lat, lng, reportCount, reporters, confirmed, firstAt,
                    latestAt, notes, status, history, name);
        }
    }

    /** Newest first in {@link ManagedSpot#history()}. */
    public record ActionTaken(String status, String note, String officerName, String officerEmail, String at) {}

    public record SpotsResponse(List<Spot> spots, int confirmThreshold, int expiryDays, String note) {}

    public static final String NOTE =
            "Reported by SafeRoute users. Not verified. A spot is used for routing only after "
                    + "several different people report it.";

    private static final Pattern DEVICE_ID = Pattern.compile("^[A-Za-z0-9-]{8,64}$");
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cntrl}&&[^\\n]]");
    private static final int MAX_ACTION_NOTE = 500;

    private final CommunityStore store;
    private final SafeRouteProperties.Community config;
    private final BBox cityBox;
    private final Clock clock;

    public CommunityService(CommunityStore store, SafeRouteProperties properties, Clock clock) {
        this.store = store;
        this.config = properties.community();
        SafeRouteProperties.BBoxConfig b = properties.city().bbox();
        this.cityBox = new BBox(b.south(), b.west(), b.north(), b.east());
        this.clock = clock;
    }

    public Spot submit(Submission s, String remoteAddress) {
        ReportCategory category = ReportCategory.fromId(s.category())
                .orElseThrow(() -> new IllegalArgumentException("Choose what you want to report."));
        if (s.lat() == null || s.lng() == null) throw new IllegalArgumentException("Choose a place on the map.");
        LatLng point;
        try {
            point = new LatLng(s.lat(), s.lng());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("That location isn't valid.");
        }
        if (!cityBox.contains(point)) {
            throw new IllegalArgumentException("Community reports are collected for the covered city only.");
        }
        if (s.deviceId() == null || !DEVICE_ID.matcher(s.deviceId()).matches()) {
            throw new IllegalArgumentException("Missing device id. Reload the page and try again.");
        }
        String note = clean(s.note());
        if (note != null && note.length() > 200) throw new IllegalArgumentException("Keep the note under 200 characters.");

        Instant now = clock.instant();
        Instant dayAgo = now.minus(Duration.ofDays(1));
        String reporter = hash("device:" + s.deviceId());
        String ip = hash("ip:" + (remoteAddress == null ? "" : remoteAddress));
        if (store.countByReporterSince(reporter, dayAgo) >= config.maxPerDevicePerDay()
                || store.countByIpSince(ip, dayAgo) >= config.maxPerIpPerDay()) {
            throw new ApiException(ApiException.Code.RATE_LIMITED, "You've reached today's report limit. Thank you for helping.");
        }
        for (CommunityReport mine : store.findByReporterSince(reporter, dayAgo)) {
            if (mine.category() == category && Geo.distanceMeters(mine.location(), point) <= config.clusterRadiusMeters()) {
                throw new ApiException(ApiException.Code.RATE_LIMITED, "You already reported this spot today.");
            }
        }
        long id = store.insert(new CommunityReport(0, category, point, note, reporter, ip, now));
        return spots(store.findInBox(BBox.around(List.of(point)).expand(config.clusterRadiusMeters() * 2.0), since()))
                .stream()
                .filter(spot -> spot.category().equals(category.id())
                        && Geo.distanceMeters(new LatLng(spot.lat(), spot.lng()), point) <= config.clusterRadiusMeters())
                .findFirst()
                .orElse(new Spot(id, category.id(), category.label, point.lat(), point.lng(), 1, 1,
                        config.confirmThreshold() <= 1, now.toString(), note == null ? List.of() : List.of(note),
                        SpotCase.Status.NEW.id()));
    }

    public SpotsResponse spotsIn(BBox box) {
        return new SpotsResponse(spots(store.findInBox(box, since())), config.confirmThreshold(), config.expiryDays(), NOTE);
    }

    /** Confirmed spots city-wide, for routing. */
    public List<Spot> confirmedSpots() {
        return spots(store.findSince(since())).stream().filter(Spot::confirmed).toList();
    }

    private Instant since() {
        return clock.instant().minus(Duration.ofDays(config.expiryDays()));
    }

    // ---------------------------------------------------------------- officials

    /**
     * Every spot officials should see: the ones on the public map, plus everything they have acted on
     * (also when its reports are too old for the map). Open spots first, most reported first.
     */
    public List<ManagedSpot> managedSpots() {
        return managed().stream().map(this::view)
                .sorted(Comparator.comparing((ManagedSpot s) -> s.status().equals(SpotCase.Status.RESOLVED.id()))
                        .thenComparing(ManagedSpot::reporters, Comparator.reverseOrder())
                        .thenComparing(ManagedSpot::latestAt, Comparator.reverseOrder()))
                .toList();
    }

    /**
     * Records what an official did about the spot that contains report {@code reportId}. Once
     * resolved, its reports leave the public map and no longer affect routes; a new report brings
     * the spot back.
     */
    public synchronized ManagedSpot act(long reportId, String statusId, String note, String officerName, String officerEmail) {
        SpotCase.Status status = SpotCase.Status.fromId(statusId).filter(s -> s != SpotCase.Status.NEW)
                .orElseThrow(() -> new IllegalArgumentException("Choose \"in progress\" or \"resolved\"."));
        String text = clean(note);
        if (text != null && text.length() > MAX_ACTION_NOTE) {
            throw new IllegalArgumentException("Keep the note under " + MAX_ACTION_NOTE + " characters.");
        }
        if (status == SpotCase.Status.RESOLVED && text == null) {
            throw new IllegalArgumentException("Write what was done before you mark this as resolved.");
        }
        Managed spot = managed().stream().filter(m -> m.reportIds().contains(reportId)).findFirst()
                .orElseThrow(() -> new ApiException(ApiException.Code.NOT_FOUND, "This report is no longer in the list. Refresh and try again."));
        if (text == null && status == spot.status()) {
            throw new IllegalArgumentException("It already has this status. Write a note to add an update.");
        }
        Instant now = clock.instant();
        List<SpotCase.Action> history = new ArrayList<>(spot.spotCase() == null ? List.of() : spot.spotCase().history());
        history.add(new SpotCase.Action(status, text, officerName, officerEmail, now));
        SpotCase updated = new SpotCase(spot.spotCase() == null ? 0 : spot.spotCase().id(), spot.category(), spot.center(),
                status, spot.reportIds(), now, List.copyOf(history));
        store.saveCase(updated);
        return view(new Managed(spot.category(), spot.center(), spot.members(), spot.reportIds(), updated));
    }

    private record Managed(ReportCategory category, LatLng center, List<CommunityReport> members, Set<Long> reportIds,
                           SpotCase spotCase) {
        SpotCase.Status status() {
            return spotCase == null ? SpotCase.Status.NEW : spotCase.status();
        }
    }

    private List<Managed> managed() {
        List<SpotCase> cases = store.cases();
        List<Managed> out = new ArrayList<>();
        Set<Long> onMap = new HashSet<>();
        for (Group g : group(store.findSince(since()), cases)) {
            Set<Long> ids = new HashSet<>(g.ids());
            if (g.openCase() != null) {
                onMap.add(g.openCase().id());
                ids.addAll(g.openCase().reportIds()); // also the ones too old for the map
            }
            out.add(new Managed(g.category(), g.center(), g.members(), ids, g.openCase()));
        }
        // Resolved cases, and open ones whose reports are all too old for the map.
        List<SpotCase> others = cases.stream().filter(c -> !onMap.contains(c.id())).toList();
        Set<Long> wanted = new HashSet<>();
        others.forEach(c -> wanted.addAll(c.reportIds()));
        Map<Long, CommunityReport> reports = new HashMap<>();
        store.findByIds(wanted).forEach(r -> reports.put(r.id(), r));
        for (SpotCase c : others) {
            List<CommunityReport> members = c.reportIds().stream().map(reports::get).filter(Objects::nonNull)
                    .sorted(Comparator.comparing(CommunityReport::createdAt).reversed()).toList();
            if (!members.isEmpty()) out.add(new Managed(c.category(), c.location(), members, c.reportIds(), c));
        }
        return out;
    }

    private ManagedSpot view(Managed m) {
        Spot s = spot(new Group(m.category(), m.members(), m.spotCase()), m.status());
        List<ActionTaken> history = m.spotCase() == null ? List.of() : m.spotCase().history().reversed().stream()
                .map(a -> new ActionTaken(a.status().id(), a.note(), a.officerName(), a.officerEmail(), a.at().toString())).toList();
        return new ManagedSpot(m.reportIds().stream().mapToLong(Long::longValue).min().orElse(s.id()), s.category(),
                s.categoryLabel(), round(m.center().lat()), round(m.center().lng()), s.reportCount(), s.reporters(),
                s.confirmed(), m.members().getLast().createdAt().toString(), s.latestAt(), s.notes(), s.status(), history, null);
    }

    // ---------------------------------------------------------------- grouping

    /** Reports of one category near each other, newest first, and the open case about them (or null). */
    private record Group(ReportCategory category, List<CommunityReport> members, SpotCase openCase) {
        LatLng center() {
            if (members.isEmpty()) return openCase.location();
            double lat = members.stream().mapToDouble(r -> r.location().lat()).average().orElse(0);
            double lng = members.stream().mapToDouble(r -> r.location().lng()).average().orElse(0);
            return new LatLng(lat, lng);
        }

        Set<Long> ids() {
            Set<Long> ids = new HashSet<>();
            members.forEach(r -> ids.add(r.id()));
            return ids;
        }
    }

    /** The public spots among these reports: those officials resolved are left out. */
    private List<Spot> spots(List<CommunityReport> reports) {
        return group(reports, store.cases()).stream()
                .map(g -> spot(g, g.openCase() == null ? SpotCase.Status.NEW : SpotCase.Status.IN_PROGRESS))
                .toList();
    }

    /**
     * Groups reports of the same category within the cluster radius, without the ones officials
     * resolved. Every open case keeps its own reports together, and new reports near it join it.
     */
    private List<Group> group(List<CommunityReport> reports, List<SpotCase> cases) {
        Set<Long> resolved = new HashSet<>();
        List<Group> groups = new ArrayList<>();
        Map<Long, Group> ofCase = new HashMap<>();
        for (SpotCase c : cases) {
            if (c.status() == SpotCase.Status.RESOLVED) {
                resolved.addAll(c.reportIds());
            } else {
                Group g = new Group(c.category(), new ArrayList<>(), c);
                groups.add(g);
                c.reportIds().forEach(id -> ofCase.put(id, g));
            }
        }
        List<CommunityReport> rest = new ArrayList<>();
        for (CommunityReport r : reports) {
            if (ofCase.containsKey(r.id())) ofCase.get(r.id()).members().add(r);
            else if (!resolved.contains(r.id())) rest.add(r);
        }
        rest.sort(Comparator.comparing(CommunityReport::createdAt).reversed());
        for (CommunityReport r : rest) {
            Group target = null;
            for (Group g : groups) {
                if (g.category() == r.category() && Geo.distanceMeters(g.center(), r.location()) <= config.clusterRadiusMeters()) {
                    target = g;
                    break;
                }
            }
            if (target == null) groups.add(new Group(r.category(), new ArrayList<>(List.of(r)), null));
            else target.members().add(r);
        }
        groups.removeIf(g -> g.members().isEmpty());
        groups.forEach(g -> g.members().sort(Comparator.comparing(CommunityReport::createdAt).reversed()));
        return groups;
    }

    private Spot spot(Group g, SpotCase.Status status) {
        Set<String> reporters = new HashSet<>();
        g.members().forEach(r -> reporters.add(r.reporterKey()));
        LatLng c = g.center();
        List<String> notes = g.members().stream().map(CommunityReport::note).filter(n -> n != null && !n.isBlank()).distinct().limit(3).toList();
        long id = g.members().stream().mapToLong(CommunityReport::id).min().orElse(0);
        return new Spot(id, g.category().id(), g.category().label, round(c.lat()), round(c.lng()),
                g.members().size(), reporters.size(), reporters.size() >= config.confirmThreshold(),
                g.members().get(0).createdAt().toString(), notes, status.id());
    }

    private static String clean(String text) {
        if (text == null) return null;
        String cleaned = CONTROL.matcher(text).replaceAll("").trim();
        return cleaned.isEmpty() ? null : cleaned;
    }

    private String hash(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] out = digest.digest((store.secret("report-salt") + "|" + value).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(out);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static double round(double v) {
        return Math.round(v * 1e6) / 1e6;
    }
}
