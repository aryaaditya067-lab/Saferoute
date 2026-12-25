package com.saferoute.gov;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.saferoute.geo.LatLng;
import com.saferoute.incident.CrimeType;
import com.saferoute.incident.Incident;
import com.saferoute.incident.IncidentDtos;
import com.saferoute.incident.IncidentStore;
import com.saferoute.ingest.LocalityGazetteer;
import com.saferoute.route.CivicReportsService;
import com.saferoute.support.FakeHttp;
import com.saferoute.support.InMemoryIncidentStore;
import com.saferoute.support.TestProps;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class GovDashboardServiceTest {

    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-25T10:00:00Z"), ZoneOffset.UTC);
    static final LocalDate TODAY = LocalDate.of(2026, 12, 25);

    static GovDashboardService service(IncidentStore store, CivicReportsService civic) {
        var props = TestProps.properties("key");
        return new GovDashboardService(store, civic,
                new LocalityGazetteer(new FakeHttp(url -> { throw new AssertionError("no network: " + url); }), props, "./build/no-such-localities.json"), props, CLOCK);
    }

    static void add(IncidentStore store, CrimeType type, String locality, LocalDate on) {
        store.insert(new IncidentStore.NewIncident(type, type.label + " in " + locality, locality, locality.toLowerCase(), locality,
                new LatLng(12.97, 77.6), 600, on, "quote"), new Incident.Source("https://x.test/" + type + locality + on, "t", "s", on), CLOCK.instant());
    }

    @Test
    void countsWeeksTypesAndAreas() {
        InMemoryIncidentStore store = new InMemoryIncidentStore();
        add(store, CrimeType.ROBBERY, "Hebbal", TODAY);
        add(store, CrimeType.THEFT, "Hebbal", TODAY.minusDays(6));
        add(store, CrimeType.THEFT, "Hebbal", TODAY.minusDays(7));
        add(store, CrimeType.MURDER, "Domlur", TODAY.minusDays(27));
        add(store, CrimeType.MURDER, "Domlur", TODAY.minusDays(28)); // a day too old
        GovDashboardService.Dashboard d = service(store, CivicReportsService.disabled()).dashboard("4w", true);
        assertEquals("2026-11-28", d.from());
        assertEquals(List.of(4, 2, 2, 2), List.of(d.total(), d.violent(), d.property(), d.areaCount()));
        assertEquals(List.of(
                new GovDashboardService.Bucket("2026-11-28", "2026-12-04", 1, 0),
                new GovDashboardService.Bucket("2026-12-05", "2026-12-11", 0, 0),
                new GovDashboardService.Bucket("2026-12-12", "2026-12-18", 0, 1),
                new GovDashboardService.Bucket("2026-12-19", "2026-12-25", 1, 1)), d.trend());
        assertEquals(new GovDashboardService.TypeCount("theft", "Theft", "property", 2), d.byType().getFirst());
        assertEquals(new GovDashboardService.Area("Hebbal", 12.97, 77.6, 1, 2, "Theft"), d.areas().getFirst());
        assertEquals(List.of("2026-12-25", "2026-12-19", "2026-12-18", "2026-11-28"),
                d.incidents().stream().map(IncidentDtos.IncidentDto::occurredOn).toList());
        assertTrue(d.historyLoading());
        assertNull(d.lastUpdatedAt());
    }

    @Test
    void monthsAreCalendarMonths() {
        InMemoryIncidentStore store = new InMemoryIncidentStore();
        add(store, CrimeType.THEFT, "Hebbal", LocalDate.of(2026, 1, 1));
        add(store, CrimeType.THEFT, "Hebbal", LocalDate.of(2026, 11, 30));
        add(store, CrimeType.ASSAULT, "Hebbal", LocalDate.of(2026, 12, 1));
        add(store, CrimeType.ASSAULT, "Hebbal", LocalDate.of(2025, 12, 31));
        GovDashboardService.Dashboard d = service(store, CivicReportsService.disabled()).dashboard("12m", false);
        assertEquals(12, d.trend().size());
        assertEquals(new GovDashboardService.Bucket("2026-01-01", "2026-01-31", 0, 1), d.trend().getFirst());
        assertEquals(new GovDashboardService.Bucket("2026-11-01", "2026-11-30", 0, 1), d.trend().get(10));
        assertEquals(new GovDashboardService.Bucket("2026-12-01", "2026-12-25", 1, 0), d.trend().getLast());
        assertEquals(3, d.total());
        assertThrows(IllegalArgumentException.class, () -> service(store, CivicReportsService.disabled()).dashboard("7d", false));
    }

    @Test
    void complaintsRankSeparateNeighbourhoods() {
        GovDashboardService.Complaints c = service(new InMemoryIncidentStore(), new CivicReportsService("./build/no-such-file.gz")).complaints();
        assertEquals(List.of("dark_streets", "stray_dogs", "footpaths"), c.kinds().stream().map(GovDashboardService.ComplaintKind::id).toList());
        for (GovDashboardService.ComplaintKind kind : c.kinds()) {
            assertEquals(10, kind.areas().size());
            for (int i = 1; i < 10; i++) assertTrue(kind.areas().get(i - 1).perKm2() >= kind.areas().get(i).perKm2());
            assertTrue(kind.areas().getLast().perKm2() > kind.cityMedian());
            assertTrue(kind.areas().stream().noneMatch(a -> a.name().equals("3rd Block")), "says nothing without its layout");
            assertEquals(10, kind.areas().stream().map(GovDashboardService.ComplaintArea::name).distinct().count());
        }
        GovDashboardService noComplaints = service(new InMemoryIncidentStore(), CivicReportsService.disabled());
        assertNull(noComplaints.complaints());
        assertEquals("Hebbal", noComplaints.areaName(13.0382, 77.5919));
        assertNull(noComplaints.areaName(12.0, 76.0));
    }
}
