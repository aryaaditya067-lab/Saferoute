package com.saferoute.gov;

import com.saferoute.config.SafeRouteProperties;
import com.saferoute.geo.Geo;
import com.saferoute.geo.LatLng;
import com.saferoute.incident.CrimeType;
import com.saferoute.incident.Incident;
import com.saferoute.incident.IncidentController;
import com.saferoute.incident.IncidentDtos;
import com.saferoute.incident.IncidentStore;
import com.saferoute.ingest.LocalityGazetteer;
import com.saferoute.route.CivicGrid;
import com.saferoute.route.CivicReportsService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToDoubleFunction;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** The numbers on the Government Portal, all counted from stored crime reports and BBMP complaints. */
@Service
public class GovDashboardService {

    /** Whole weeks or calendar months, so every bar of the trend covers the same length of time. */
    public enum Period {
        WEEKS_4("4w", 4, true), WEEKS_13("13w", 13, true), MONTHS_12("12m", 12, false), MONTHS_36("36m", 36, false);

        final String id;
        final int buckets;
        final boolean weekly;

        Period(String id, int buckets, boolean weekly) {
            this.id = id;
            this.buckets = buckets;
            this.weekly = weekly;
        }

        static Period fromId(String id) {
            return Arrays.stream(values()).filter(p -> p.id.equals(id)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("period must be one of 4w, 13w, 12m, 36m."));
        }

        LocalDate start(LocalDate today) {
            return weekly ? today.minusDays(buckets * 7L - 1) : today.withDayOfMonth(1).minusMonths(buckets - 1L);
        }

        int bucketOf(LocalDate start, LocalDate day) {
            return (int) (weekly ? ChronoUnit.DAYS.between(start, day) / 7
                    : ChronoUnit.MONTHS.between(start, day.withDayOfMonth(1)));
        }

        LocalDate bucketStart(LocalDate start, int i) {
            return weekly ? start.plusDays(i * 7L) : start.plusMonths(i);
        }
    }

    public record TypeCount(String type, String label, String category, int count) {}

    /** {@code to} is the last day counted; the current month ends today. */
    public record Bucket(String from, String to, int violent, int property) {}

    public record Area(String name, double lat, double lng, int violent, int property, String topType) {}

    public record Dashboard(String city, String period, String from, String to, boolean weekly, int total, int violent,
                            int property, int areaCount, List<TypeCount> byType, List<Bucket> trend, List<Area> areas,
                            List<IncidentDtos.IncidentDto> incidents, String lastUpdatedAt, boolean historyLoading,
                            String sourceNote) {}

    public record ComplaintArea(String name, double lat, double lng, double perKm2) {}

    /** {@code cityMedian} and the areas' values are complaints per km² per year. */
    public record ComplaintKind(String id, String label, double cityMedian, List<ComplaintArea> areas) {}

    public record Complaints(String from, String to, String source, List<ComplaintKind> kinds) {}

    private static final Logger log = LoggerFactory.getLogger(GovDashboardService.class);
    private static final Pattern UNCLEAR_NAME = Pattern.compile("(\\d+(st|nd|rd|th)?|[a-z]) (block|stage|phase|cross|main|sector)");
    private static final int TOP_AREAS = 10;
    private static final int MAX_INCIDENTS = 1500;
    /** Complaints are averaged within this distance of a neighbourhood's centre... */
    private static final double COMPLAINT_RADIUS_M = 700;
    /** ...and two listed neighbourhoods are at least this far apart. */
    private static final double COMPLAINT_SPACING_M = 1500;

    private final IncidentStore incidents;
    private final CivicReportsService civic;
    private final LocalityGazetteer gazetteer;
    private final SafeRouteProperties properties;
    private final Clock clock;
    private volatile Complaints complaints;

    public GovDashboardService(IncidentStore incidents, CivicReportsService civic, LocalityGazetteer gazetteer,
                               SafeRouteProperties properties, Clock clock) {
        this.incidents = incidents;
        this.civic = civic;
        this.gazetteer = gazetteer;
        this.properties = properties;
        this.clock = clock;
    }

    public Dashboard dashboard(String periodId, boolean historyLoading) {
        Period period = Period.fromId(periodId);
        LocalDate today = LocalDate.now(clock);
        LocalDate from = period.start(today);
        List<Incident> found = incidents.findSince(from).stream()
                .filter(i -> !i.occurredOn().isAfter(today))
                .sorted(Comparator.comparing(Incident::occurredOn).thenComparing(Incident::id).reversed()).toList();

        int[][] buckets = new int[period.buckets][2];
        Map<CrimeType, Integer> types = new HashMap<>();
        for (Incident i : found) {
            buckets[period.bucketOf(from, i.occurredOn())][violent(i) ? 0 : 1]++;
            types.merge(i.type(), 1, Integer::sum);
        }
        List<Bucket> trend = new ArrayList<>();
        for (int i = 0; i < period.buckets; i++) {
            LocalDate last = period.bucketStart(from, i + 1).minusDays(1);
            trend.add(new Bucket(period.bucketStart(from, i).toString(), (last.isAfter(today) ? today : last).toString(),
                    buckets[i][0], buckets[i][1]));
        }
        List<TypeCount> byType = types.entrySet().stream()
                .map(e -> new TypeCount(e.getKey().id(), e.getKey().label, e.getKey().category.name().toLowerCase(), e.getValue()))
                .sorted(Comparator.comparingInt(TypeCount::count).reversed().thenComparing(TypeCount::label)).toList();
        List<Area> areas = found.stream().collect(Collectors.groupingBy(Incident::locality)).values().stream()
                .map(GovDashboardService::area)
                .sorted(Comparator.comparingInt((Area a) -> a.violent() + a.property()).reversed()
                        .thenComparing(Area::violent, Comparator.reverseOrder()).thenComparing(Area::name)).toList();
        int violent = (int) found.stream().filter(GovDashboardService::violent).count();
        String updated = incidents.lastSuccessfulRun().map(r -> r.finishedAt() == null ? null : r.finishedAt().toString()).orElse(null);
        return new Dashboard(properties.city().name(), period.id, from.toString(), today.toString(), period.weekly,
                found.size(), violent, found.size() - violent, areas.size(), byType, trend, areas.stream().limit(TOP_AREAS).toList(),
                found.stream().limit(MAX_INCIDENTS).map(IncidentDtos.IncidentDto::from).toList(), updated, historyLoading,
                IncidentController.SOURCE_NOTE);
    }

    private static boolean violent(Incident i) {
        return i.type().category == CrimeType.Category.VIOLENT;
    }

    private static Area area(List<Incident> here) {
        int violent = (int) here.stream().filter(GovDashboardService::violent).count();
        Map<CrimeType, Long> types = here.stream().collect(Collectors.groupingBy(Incident::type, Collectors.counting()));
        CrimeType top = types.entrySet().stream()
                .min(Map.Entry.<CrimeType, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .orElseThrow().getKey();
        Incident any = here.getFirst();
        return new Area(any.locality(), any.center().lat(), any.center().lng(), violent, here.size() - violent, top.label);
    }

    /** The neighbourhood whose centre is closest (within 3 km), or null. */
    public String areaName(double lat, double lng) {
        LatLng point = new LatLng(lat, lng);
        return places().stream().min(Comparator.comparingDouble(p -> Geo.distanceMeters(p.center(), point)))
                .filter(p -> Geo.distanceMeters(p.center(), point) <= 3000).map(LocalityGazetteer.Place::name).orElse(null);
    }

    /** Names that say where something is, so not "3rd Block". Empty when they can't be loaded. */
    private List<LocalityGazetteer.Place> places() {
        try {
            return gazetteer.places().stream().filter(p -> !UNCLEAR_NAME.matcher(p.key()).matches()).toList();
        } catch (RuntimeException e) {
            log.warn("Neighbourhood names are unavailable: {}", e.getMessage());
            return List.of();
        }
    }

    /** Neighbourhoods with the most BBMP complaints of each kind, or null when that data isn't available. */
    public Complaints complaints() {
        if (complaints == null) {
            CivicGrid grid = civic.grid();
            if (grid == null || grid.size() == 0) return null;
            List<LocalityGazetteer.Place> places = places();
            if (places.isEmpty()) return null;
            record Measured(LocalityGazetteer.Place place, CivicGrid.Density density) {}
            List<Measured> measured = places.stream().map(p -> new Measured(p, grid.around(p.center(), COMPLAINT_RADIUS_M)))
                    .filter(m -> m.density() != null).toList();
            CivicGrid.Density median = grid.cityMedian();
            List<ComplaintKind> kinds = new ArrayList<>();
            record Kind(String id, String label, ToDoubleFunction<CivicGrid.Density> value) {}
            for (Kind kind : List.of(new Kind("dark_streets", "Street lights not working", CivicGrid.Density::darkStreets),
                    new Kind("stray_dogs", "Stray dogs", CivicGrid.Density::strayDogs),
                    new Kind("footpaths", "Footpaths", CivicGrid.Density::footpaths))) {
                List<ComplaintArea> top = new ArrayList<>();
                List<Measured> ranked = measured.stream()
                        .sorted(Comparator.comparingDouble((Measured m) -> kind.value().applyAsDouble(m.density())).reversed()).toList();
                for (Measured m : ranked) {
                    double value = kind.value().applyAsDouble(m.density());
                    if (top.size() == TOP_AREAS || value <= 0) break;
                    LatLng c = m.place().center();
                    if (top.stream().anyMatch(a -> Geo.distanceMeters(new LatLng(a.lat(), a.lng()), c) < COMPLAINT_SPACING_M)) continue;
                    top.add(new ComplaintArea(m.place().name(), c.lat(), c.lng(), value));
                }
                kinds.add(new ComplaintKind(kind.id(), kind.label(), kind.value().applyAsDouble(median), top));
            }
            complaints = new Complaints(grid.from(), grid.to(), grid.source(), kinds);
        }
        return complaints;
    }
}
