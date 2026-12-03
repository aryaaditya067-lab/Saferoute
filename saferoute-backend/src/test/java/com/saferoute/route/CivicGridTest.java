package com.saferoute.route;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.saferoute.geo.LatLng;
import com.saferoute.support.TestProps;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Citizens' complaints to BBMP as a route factor. */
class CivicGridTest {

    /** Row 3108: many street-light complaints. Row 3109: few, but more stray-dog and footpath complaints. */
    static CivicGrid grid() throws Exception {
        String json = "{\"from\":\"2025-08-22\",\"to\":\"2026-08-21\",\"cellsPerDegree\":240,\"source\":\"test\",\"cells\":["
                + "[3108,18600,500,10,10],[3108,18601,500,10,10],[3109,18600,20,40,40],[3109,18601,20,40,40]]}";
        return CivicGrid.parse(new ObjectMapper().readTree(json));
    }

    static LatLng cell(int row, int col) {
        return new LatLng((row + 0.5) / 240, (col + 0.5) / 240);
    }

    @Test
    void routesThroughMoreComplaintsScoreWorse() throws Exception {
        CivicGrid g = grid();
        CivicGrid.Weights driving = CivicGrid.Weights.forMode(TravelMode.DRIVING);
        RouteSafety.Civic busy = g.measure(List.of(cell(3108, 18600)), driving);
        RouteSafety.Civic quiet = g.measure(List.of(cell(3109, 18600)), driving);
        assertTrue(busy.available() && quiet.available());
        assertEquals(500, busy.darkStreetsPerKm2());
        assertTrue(busy.score() > quiet.score(), busy.score() + " vs " + quiet.score());

        // On foot, stray dogs and footpaths count too, and the quieter-lit cell has more of those.
        RouteSafety.Civic quietWalk = g.measure(List.of(cell(3109, 18600)), CivicGrid.Weights.forMode(TravelMode.WALKING));
        assertTrue(quietWalk.score() > quiet.score());

        // Outside the city there is no data.
        assertTrue(!g.measure(List.of(new LatLng(28.61, 77.21)), driving).available());
    }

    @Test
    void complaintsMakeTheCommunityFactorCount() throws Exception {
        double busyLat = (3108 + 0.5) / 240, quietLat = (3109 + 0.5) / 240, west = (18600 + 0.1) / 240, east = (18601 + 0.9) / 240;
        RouteCandidate busy = new RouteCandidate(List.of(new LatLng(busyLat, west), new LatLng(busyLat, east)), 800, 100, "busy");
        RouteCandidate quiet = new RouteCandidate(List.of(new LatLng(quietLat, west), new LatLng(quietLat, east)), 800, 110, "quiet");

        SafetyScorer.Outcome outcome = new SafetyScorer(TestProps.safety()).score(List.of(busy, quiet), null, null, null, null,
                grid(), CivicGrid.Weights.forMode(TravelMode.DRIVING), LocalDate.of(2026, 10, 1));

        assertEquals(List.of(SafetyScorer.Factor.COMMUNITY), outcome.factorsUsed());
        assertTrue(outcome.routes().get(1).labels().contains(SafetyScorer.Label.SAFEST));
        assertTrue(outcome.routes().get(0).labels().contains(SafetyScorer.Label.FASTEST));
    }
}
