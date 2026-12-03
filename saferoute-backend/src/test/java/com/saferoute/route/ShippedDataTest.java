package com.saferoute.route;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.saferoute.geo.BBox;
import com.saferoute.geo.LatLng;
import com.saferoute.ingest.LocalityGazetteer;
import com.saferoute.support.FakeHttp;
import com.saferoute.support.TestProps;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A fresh deployment has no ./data folder: it starts from the copies shipped inside the app. */
class ShippedDataTest {

    /** Any network use fails the test. */
    private static final FakeHttp NO_NETWORK = new FakeHttp((String url, String body) -> {
        throw new AssertionError("No network expected, but called " + url);
    });

    @Test
    void routeFactorsUseTheShippedCitySnapshot(@TempDir Path emptyDir) {
        var props = TestProps.properties("");
        BBox koramangala = BBox.around(List.of(new LatLng(12.9352, 77.6245))).expand(1500);

        OverpassClient shipped = new OverpassClient(NO_NETWORK, props, emptyDir.toString(), true);
        assertFalse(shipped.policeIn(koramangala).isEmpty(), "police stations from the shipped snapshot");
        assertFalse(shipped.hospitalsIn(koramangala).isEmpty(), "hospitals from the shipped snapshot");
        List<LatLng> route = List.of(new LatLng(12.9352, 77.6245), new LatLng(12.9507, 77.6406));
        assertTrue(shipped.fromSnapshot(List.of(route), BBox.around(route).expand(1000)).isPresent());

        OverpassClient without = new OverpassClient(NO_NETWORK, props, emptyDir.toString(), false);
        assertTrue(without.policeIn(koramangala).isEmpty());
    }

    @Test
    void nightLightsUseTheShippedCopy() {
        var props = TestProps.properties("");  // points at a file that doesn't exist
        NightLightGrid grid = new NightLightService(props, true).grid();
        assertNotNull(grid);
        assertTrue(grid.size() > 1000, "cells: " + grid.size());
        assertNull(new NightLightService(props, false).grid());
    }

    @Test
    void localityNamesUseTheShippedCopy(@TempDir Path emptyDir) {
        var gazetteer = new LocalityGazetteer(NO_NETWORK, TestProps.properties(""), emptyDir.resolve("localities.json").toString());
        var names = gazetteer.places().stream().map(LocalityGazetteer.Place::name).toList();
        assertTrue(names.size() > 200, "places: " + names.size());
        assertTrue(names.contains("Koramangala"), "Koramangala is a Bengaluru locality");
    }
}
