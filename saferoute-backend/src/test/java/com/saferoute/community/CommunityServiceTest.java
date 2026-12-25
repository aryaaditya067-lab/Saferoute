package com.saferoute.community;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.saferoute.common.ApiException;
import com.saferoute.geo.BBox;
import com.saferoute.support.InMemoryCommunityStore;
import com.saferoute.support.TestProps;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class CommunityServiceTest {

    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-09T10:00:00Z"), ZoneOffset.UTC);
    static final BBox CITY = new BBox(12.73, 77.37, 13.23, 77.88);

    static CommunityService service(InMemoryCommunityStore store) {
        return new CommunityService(store, TestProps.properties("key"), CLOCK);
    }

    static CommunityService.Submission report(String category, double lat, String device) {
        return new CommunityService.Submission(category, lat, 77.5946, "  note\u0007 here ", device);
    }

    @Test
    void spotIsConfirmedOnlyAfterThreeDifferentPeople() {
        InMemoryCommunityStore store = new InMemoryCommunityStore();
        CommunityService service = service(store);
        CommunityService.Spot first = service.submit(report("harassment", 12.9716, "device-0001"), "1.1.1.1");
        assertEquals(1, first.reporters());
        assertFalse(first.confirmed());
        assertEquals("note here", first.notes().get(0));
        service.submit(report("harassment", 12.9718, "device-0002"), "1.1.1.2");
        CommunityService.Spot third = service.submit(report("harassment", 12.9714, "device-0003"), "1.1.1.3");
        assertEquals(3, third.reporters());
        assertTrue(third.confirmed());
        // A different category in the same place is a separate spot.
        service.submit(report("poor_road", 12.9716, "device-0004"), "1.1.1.4");
        assertEquals(2, service.spotsIn(CITY).spots().size());
        assertEquals(1, service.confirmedSpots().size());
    }

    @Test
    void abuseLimitsAndValidation() {
        InMemoryCommunityStore store = new InMemoryCommunityStore();
        CommunityService service = service(store);
        service.submit(report("dark_spot", 12.9716, "device-0001"), "2.2.2.2");
        ApiException again = assertThrows(ApiException.class, () -> service.submit(report("dark_spot", 12.9717, "device-0001"), "2.2.2.2"));
        assertEquals("You already reported this spot today.", again.getMessage());
        for (int i = 1; i < 5; i++) service.submit(report("dark_spot", 12.90 + i * 0.01, "device-0001"), "2.2.2.2");
        ApiException limit = assertThrows(ApiException.class, () -> service.submit(report("dark_spot", 13.1, "device-0001"), "2.2.2.2"));
        assertEquals(ApiException.Code.RATE_LIMITED, limit.code());

        assertThrows(IllegalArgumentException.class, () -> service.submit(report("aliens", 12.97, "device-0009"), "3.3.3.3"));
        assertThrows(IllegalArgumentException.class, () -> service.submit(report("dark_spot", 28.61, "device-0009"), "3.3.3.3"));
        assertThrows(IllegalArgumentException.class, () -> service.submit(report("dark_spot", 12.97, "x"), "3.3.3.3"));
        assertThrows(IllegalArgumentException.class, () -> service.submit(
                new CommunityService.Submission("dark_spot", 12.97, 77.59, "x".repeat(201), "device-0009"), "3.3.3.3"));
    }

    static CommunityService at(InMemoryCommunityStore store, Instant now) {
        return new CommunityService(store, TestProps.properties("key"), Clock.fixed(now, ZoneOffset.UTC));
    }

    @Test
    void resolvedSpotsLeaveTheMapAndRoutingUntilReportedAgain() {
        InMemoryCommunityStore store = new InMemoryCommunityStore();
        Instant start = CLOCK.instant();
        CommunityService service = at(store, start);
        for (int i = 1; i <= 3; i++) service.submit(report("dark_spot", 12.9716, "device-000" + i), "1.1.1." + i);
        service.submit(report("poor_road", 12.9716, "device-0001"), "1.1.1.1");
        long id = service.managedSpots().getFirst().id();
        assertEquals("new", service.managedSpots().getFirst().status());

        CommunityService.ManagedSpot started = at(store, start.plusSeconds(60)).act(id, "in_progress", "Sent to BESCOM", "Asha", "asha@ksp.gov.in");
        assertEquals("in_progress", started.status());
        assertEquals("in_progress", service.confirmedSpots().getFirst().status(), "still on the map and used for routing");

        CommunityService.ManagedSpot done = at(store, start.plusSeconds(120)).act(id, "resolved", " Lamps\u0007 replaced ", "Ravi", "ravi@bbmp.gov.in");
        assertEquals("resolved", done.status());
        assertEquals(List.of("Lamps replaced", "Sent to BESCOM"), done.history().stream().map(CommunityService.ActionTaken::note).toList());
        assertEquals("ravi@bbmp.gov.in", done.history().getFirst().officerEmail());
        assertEquals(List.of(), service.confirmedSpots());
        assertEquals(List.of("poor_road"), service.spotsIn(CITY).spots().stream().map(CommunityService.Spot::category).toList());
        assertEquals(List.of("new", "resolved"), service.managedSpots().stream().map(CommunityService.ManagedSpot::status).toList());

        // Somebody reports the same place again: a new spot, and the resolved one stays on record.
        CommunityService.Spot again = at(store, start.plus(Duration.ofDays(3))).submit(report("dark_spot", 12.9716, "device-0004"), "1.1.1.4");
        assertEquals("new", again.status());
        assertEquals(1, again.reporters());
        assertEquals(3, service.managedSpots().size());

        // Reopening puts the earlier reports back.
        at(store, start.plus(Duration.ofDays(3))).act(id, "in_progress", "Not fixed", "Ravi", "ravi@bbmp.gov.in");
        CommunityService.Spot open = service.confirmedSpots().getFirst();
        assertEquals(4, open.reporters());
        assertEquals(2, service.managedSpots().size());
    }

    @Test
    void openCasesStayInTheOfficialListAfterTheirReportsExpire() {
        InMemoryCommunityStore store = new InMemoryCommunityStore();
        CommunityService service = at(store, CLOCK.instant());
        long id = service.submit(report("dark_spot", 12.9716, "device-0001"), "1.1.1.1").id();
        service.submit(report("deserted", 12.99, "device-0001"), "1.1.1.1");
        service.act(id, "in_progress", null, "Asha", "asha@ksp.gov.in");

        CommunityService later = at(store, CLOCK.instant().plus(Duration.ofDays(70)));
        assertEquals(0, later.spotsIn(CITY).spots().size());
        List<CommunityService.ManagedSpot> listed = later.managedSpots();
        assertEquals(1, listed.size(), "nobody acted on the other one, so it just expires");
        assertEquals("in_progress", listed.getFirst().status());
        // A fresh report joins the open case, and resolving it covers old and new reports together.
        later.submit(report("dark_spot", 12.9717, "device-0002"), "1.1.1.2");
        assertEquals("in_progress", later.spotsIn(CITY).spots().getFirst().status());
        later.act(id, "resolved", "Fixed", "Asha", "asha@ksp.gov.in");
        assertEquals(0, later.spotsIn(CITY).spots().size());
        assertEquals(2, later.managedSpots().getFirst().reportCount());
    }

    @Test
    void actionsAreChecked() {
        InMemoryCommunityStore store = new InMemoryCommunityStore();
        CommunityService service = service(store);
        long id = service.submit(report("dark_spot", 12.9716, "device-0001"), "1.1.1.1").id();
        assertThrows(IllegalArgumentException.class, () -> service.act(id, "new", "x", "A", "a@x.gov.in"));
        assertThrows(IllegalArgumentException.class, () -> service.act(id, null, "x", "A", "a@x.gov.in"));
        assertThrows(IllegalArgumentException.class, () -> service.act(id, "resolved", "  ", "A", "a@x.gov.in"));
        assertThrows(IllegalArgumentException.class, () -> service.act(id, "in_progress", "x".repeat(501), "A", "a@x.gov.in"));
        assertEquals(ApiException.Code.NOT_FOUND,
                assertThrows(ApiException.class, () -> service.act(999, "in_progress", null, "A", "a@x.gov.in")).code());
        service.act(id, "in_progress", null, "A", "a@x.gov.in");
        assertThrows(IllegalArgumentException.class, () -> service.act(id, "in_progress", null, "A", "a@x.gov.in"));
        assertEquals(2, service.act(id, "in_progress", "Pole ordered", "A", "a@x.gov.in").history().size());
    }

    @Test
    void distanceWeightFallsOffWithDistance() {
        assertEquals(1.0, com.saferoute.route.SafetyScorerAccess.distanceWeight(50, 300), 1e-9);
        assertEquals(0.25, com.saferoute.route.SafetyScorerAccess.distanceWeight(300, 300), 1e-9);
        assertEquals(0.0, com.saferoute.route.SafetyScorerAccess.distanceWeight(301, 300), 1e-9);
        double mid = com.saferoute.route.SafetyScorerAccess.distanceWeight(200, 300);
        assertTrue(mid > 0.25 && mid < 1);
    }
}
