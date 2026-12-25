package com.saferoute.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoDatabase;
import com.saferoute.common.ApiException;
import com.saferoute.community.CommunityReport;
import com.saferoute.community.MongoCommunityStore;
import com.saferoute.community.ReportCategory;
import com.saferoute.community.SpotCase;
import com.saferoute.geo.BBox;
import com.saferoute.geo.LatLng;
import com.saferoute.incident.CrimeType;
import com.saferoute.incident.Incident;
import com.saferoute.incident.IncidentStore;
import com.saferoute.incident.MongoIncidentStore;
import de.bwaldvogel.mongo.MongoServer;
import de.bwaldvogel.mongo.backend.h2.H2Backend;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The MongoDB stores against the same built-in server the app uses locally (kept in memory here). */
class MongoStoresTest {

    private static MongoServer server;
    private static MongoClient client;

    private static final Instant T0 = Instant.parse("2026-11-01T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(T0, ZoneOffset.UTC);
    private static final LocalDate DAY = LocalDate.of(2026, 10, 20);

    @BeforeAll
    static void start() {
        server = new MongoServer(H2Backend.inMemory());
        server.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
        InetSocketAddress address = server.getLocalAddress();
        client = MongoClients.create("mongodb://" + address.getHostString() + ":" + address.getPort());
    }

    @AfterAll
    static void stop() {
        client.close();
        server.shutdownNow();
    }

    private static MongoDatabase freshDatabase() {
        return client.getDatabase("t" + UUID.randomUUID().toString().replace("-", "").substring(0, 12));
    }

    private static IncidentStore.NewIncident incident(CrimeType type, String locality, LatLng at, LocalDate on) {
        return new IncidentStore.NewIncident(type, type.name() + " in " + locality, locality, locality.toLowerCase(),
                locality + ", Bengaluru", at, 600, on, "Police said the " + type.name().toLowerCase() + " happened in " + locality + ".");
    }

    private static Incident.Source source(String url) {
        return new Incident.Source(url, "Title of " + url, "example.com", DAY);
    }

    @Test
    void incidentsAreStoredFoundMergedAndForgotten() {
        var store = new MongoIncidentStore(freshDatabase());
        LatLng koramangala = new LatLng(12.9352, 77.6245);
        long first = store.insert(incident(CrimeType.ROBBERY, "Koramangala", koramangala, DAY), source("https://a.test/1"), T0);
        long second = store.insert(incident(CrimeType.THEFT, "Whitefield", new LatLng(12.9698, 77.7500), DAY.minusDays(40)),
                source("https://a.test/2"), T0);
        assertEquals(1, first);
        assertEquals(2, second);

        assertTrue(store.sourceExists("https://a.test/1"));
        assertFalse(store.sourceExists("https://a.test/3"));

        // Same type and locality within a day either way counts as the same incident.
        assertEquals(first, store.findDuplicate(CrimeType.ROBBERY, "koramangala", DAY.plusDays(1)).orElseThrow());
        assertEquals(first, store.findDuplicate(CrimeType.ROBBERY, "koramangala", DAY.minusDays(1)).orElseThrow());
        assertTrue(store.findDuplicate(CrimeType.ROBBERY, "koramangala", DAY.plusDays(2)).isEmpty());
        assertTrue(store.findDuplicate(CrimeType.ASSAULT, "koramangala", DAY).isEmpty());

        store.addSource(first, source("https://b.test/1"), T0);
        store.addSource(first, source("https://b.test/1"), T0); // listed once
        Incident stored = store.findSince(DAY).getFirst();
        assertEquals(first, stored.id());
        assertEquals(CrimeType.ROBBERY, stored.type());
        assertEquals("ROBBERY in Koramangala", stored.headline());
        assertEquals("Koramangala", stored.locality());
        assertEquals("Koramangala, Bengaluru", stored.locationLabel());
        assertEquals(koramangala, stored.center());
        assertEquals(600, stored.radiusMeters());
        assertEquals(DAY, stored.occurredOn());
        assertEquals(List.of("https://a.test/1", "https://b.test/1"), stored.sources().stream().map(Incident.Source::url).toList());
        assertEquals(DAY, stored.sources().getFirst().publishedOn());

        // Newest first; the date and the box filter.
        assertEquals(List.of(first, second), store.findSince(DAY.minusDays(60)).stream().map(Incident::id).toList());
        assertEquals(List.of(first), store.findSince(DAY.minusDays(10)).stream().map(Incident::id).toList());
        BBox aroundKoramangala = new BBox(12.92, 77.61, 12.95, 77.64);
        assertEquals(List.of(first), store.findInBox(aroundKoramangala, DAY.minusDays(60)).stream().map(Incident::id).toList());

        store.markProcessed("https://a.test/1", "accepted", T0);
        store.markProcessed("https://a.test/1", "merged", T0.plusSeconds(5)); // updates, no duplicate
        store.markProcessed("https://elsewhere.test/9", "no_crime", T0);
        assertTrue(store.wasProcessed("https://a.test/1"));

        // Forgetting an incident also forgets its articles, so a later run reads them again.
        store.forget(first);
        assertEquals(List.of(second), store.findSince(DAY.minusDays(60)).stream().map(Incident::id).toList());
        assertFalse(store.wasProcessed("https://a.test/1"));
        assertFalse(store.sourceExists("https://b.test/1"));
        assertTrue(store.wasProcessed("https://elsewhere.test/9"));

        // Ids are never reused.
        assertEquals(3, store.insert(incident(CrimeType.BURGLARY, "Jayanagar", new LatLng(12.93, 77.58), DAY), source("https://c.test/1"), T0));
    }

    @Test
    void ingestRunsKeepTheLastSuccessfulOne() {
        var store = new MongoIncidentStore(freshDatabase());
        assertTrue(store.lastRun().isEmpty());
        long ok = store.startRun(T0);
        assertFalse(store.lastRun().orElseThrow().succeeded());
        assertEquals(null, store.lastRun().orElseThrow().finishedAt());
        store.finishRun(ok, T0.plusSeconds(60), true, new IncidentStore.RunStats(10, 4, 2, 4), null);
        long failed = store.startRun(T0.plusSeconds(120));
        store.finishRun(failed, T0.plusSeconds(130), false, new IncidentStore.RunStats(1, 0, 0, 1), "GDELT is busy");

        var last = store.lastRun().orElseThrow();
        assertFalse(last.succeeded());
        assertEquals("GDELT is busy", last.error());
        var good = store.lastSuccessfulRun().orElseThrow();
        assertEquals(T0, good.startedAt());
        assertEquals(T0.plusSeconds(60), good.finishedAt());
        assertEquals(new IncidentStore.RunStats(10, 4, 2, 4), good.stats());
    }

    @Test
    void communityReportsAreCountedAndFound() {
        MongoDatabase db = freshDatabase();
        var store = new MongoCommunityStore(db);
        LatLng spot = new LatLng(12.9716, 77.5946);
        long a = store.insert(new CommunityReport(0, ReportCategory.DARK_SPOT, spot, "No lights", "alice", "ip1", T0));
        long b = store.insert(new CommunityReport(0, ReportCategory.DARK_SPOT, spot, null, "bob", "ip1", T0.plusSeconds(60)));
        long c = store.insert(new CommunityReport(0, ReportCategory.HARASSMENT, new LatLng(13.1, 77.7), null, "alice", "ip2",
                T0.minusSeconds(3 * 86400)));
        assertEquals(List.of(1L, 2L, 3L), List.of(a, b, c));

        assertEquals(1, store.countByReporterSince("alice", T0.minusSeconds(3600)));
        assertEquals(2, store.countByReporterSince("alice", T0.minusSeconds(4 * 86400)));
        assertEquals(2, store.countByIpSince("ip1", T0.minusSeconds(3600)));
        assertEquals(List.of(c, a), store.findByReporterSince("alice", T0.minusSeconds(4 * 86400)).stream().map(CommunityReport::id).toList());
        var near = store.findInBox(new BBox(12.96, 77.58, 12.98, 77.60), T0.minusSeconds(4 * 86400));
        assertEquals(List.of(b, a), near.stream().map(CommunityReport::id).toList());
        assertEquals("No lights", near.get(1).note());
        assertEquals(T0, near.get(1).createdAt());
        assertEquals(ReportCategory.DARK_SPOT, near.get(1).category());
        assertEquals(2, store.findSince(T0.minusSeconds(3600)).size());

        String salt = store.secret("report-salt");
        assertEquals(64, salt.length());
        assertEquals(salt, store.secret("report-salt"));
        assertEquals(salt, new MongoCommunityStore(db).secret("report-salt"), "stored, not made up again");
        assertNotEquals(salt, store.secret("other"));
    }

    private static SpotCase spotCase(long id, SpotCase.Status status, Set<Long> reportIds) {
        return new SpotCase(id, ReportCategory.DARK_SPOT, new LatLng(12.97, 77.59), status, reportIds, T0,
                List.of(new SpotCase.Action(status, "Lamp replaced", "Asha", "asha@ksp.gov.in", T0)));
    }

    @Test
    void spotCasesAreStoredAndReplaced() {
        MongoDatabase db = freshDatabase();
        var store = new MongoCommunityStore(db);
        long id = store.saveCase(spotCase(0, SpotCase.Status.IN_PROGRESS, Set.of(4L, 9L)));
        assertEquals(1, id);
        assertEquals(List.of(spotCase(1, SpotCase.Status.IN_PROGRESS, Set.of(4L, 9L))), store.cases());
        assertEquals(id, store.saveCase(spotCase(id, SpotCase.Status.RESOLVED, Set.of(4L))));
        assertEquals(List.of(spotCase(1, SpotCase.Status.RESOLVED, Set.of(4L))), new MongoCommunityStore(db).cases());
        assertEquals(2, store.saveCase(spotCase(0, SpotCase.Status.IN_PROGRESS, Set.of(5L))));

        long report = store.insert(new CommunityReport(0, ReportCategory.DARK_SPOT, new LatLng(12.97, 77.59), null, "a", "ip", T0));
        assertEquals(List.of(report), store.findByIds(List.of(report, 77L)).stream().map(CommunityReport::id).toList());
        assertEquals(List.of(), store.findByIds(List.of()));
    }

    @Test
    void restoredCasesFollowTheirRenumberedReports() {
        MongoDatabase from = freshDatabase();
        fill(from); // community reports 1 and 2
        new MongoCommunityStore(from).saveCase(spotCase(0, SpotCase.Status.RESOLVED, Set.of(1L)));
        DataBackup.Backup backup = new DataBackup(from, CLOCK).export();
        assertEquals(1, backup.spotCases().size());

        // The target already has another report 1 and a case about it.
        MongoDatabase to = freshDatabase();
        var target = new MongoCommunityStore(to);
        target.insert(new CommunityReport(0, ReportCategory.DARK_SPOT, new LatLng(13.05, 77.50), null, "own", "ip", T0));
        target.saveCase(spotCase(0, SpotCase.Status.IN_PROGRESS, Set.of(1L)));

        var restorer = new DataBackup(to, CLOCK);
        assertEquals(new DataBackup.Count(1, 0, 0), restorer.restore(backup).spotCases());
        long moved = target.findSince(T0.minusSeconds(1)).stream().filter(r -> r.reporterKey().equals("k1")).findFirst().orElseThrow().id();
        assertNotEquals(1, moved);
        assertEquals(List.of(spotCase(2, SpotCase.Status.RESOLVED, Set.of(moved)), spotCase(1, SpotCase.Status.IN_PROGRESS, Set.of(1L))),
                target.cases());
        assertEquals(new DataBackup.Count(0, 1, 0), restorer.restore(backup).spotCases(), "repeating adds nothing");

        MongoDatabase empty = freshDatabase();
        new DataBackup(empty, CLOCK).restore(backup);
        assertEquals(backup, new DataBackup(empty, CLOCK).export());
    }

    @Test
    void backupRestoresIntoAnEmptyDatabase() {
        MongoDatabase from = freshDatabase();
        fill(from);
        DataBackup.Backup backup = new DataBackup(from, CLOCK).export();
        assertEquals(2, backup.incidents().size());
        assertEquals(2, backup.processedUrls().size());
        assertEquals(1, backup.ingestRuns().size());
        assertEquals(2, backup.communityReports().size());
        assertEquals(1, backup.settings().size());

        MongoDatabase to = freshDatabase();
        DataBackup.RestoreResult result = new DataBackup(to, CLOCK).restore(backup);
        assertEquals(new DataBackup.Count(2, 0, 0), result.incidents());
        assertEquals(new DataBackup.Count(2, 0, 0), result.processedUrls());
        assertEquals(new DataBackup.Count(1, 0, 0), result.ingestRuns());
        assertEquals(new DataBackup.Count(2, 0, 0), result.communityReports());
        assertEquals(new DataBackup.Count(1, 0, 0), result.settings());

        // Same data, same ids, read back through the stores.
        assertEquals(backup, new DataBackup(to, CLOCK).export());
        var copied = new MongoIncidentStore(to);
        assertEquals(new MongoIncidentStore(from).findSince(DAY.minusDays(60)), copied.findSince(DAY.minusDays(60)));
        assertTrue(copied.wasProcessed("https://a.test/1"));
        assertEquals(new MongoCommunityStore(from).secret("report-salt"), new MongoCommunityStore(to).secret("report-salt"));
        assertTrue(copied.lastSuccessfulRun().isPresent());

        // New ids continue after the restored ones.
        assertEquals(3, copied.insert(incident(CrimeType.THEFT, "Hebbal", new LatLng(13.03, 77.59), DAY), source("https://new.test/1"), T0));
        assertEquals(3, new MongoCommunityStore(to).insert(
                new CommunityReport(0, ReportCategory.POOR_ROAD, new LatLng(12.9, 77.6), null, "carol", "ip9", T0)));
    }

    @Test
    void restoreKeepsWhatIsThereAndCanBeRepeated() {
        MongoDatabase from = freshDatabase();
        fill(from);
        DataBackup.Backup backup = new DataBackup(from, CLOCK).export();

        // The target already has its own incident 1 (another article) and the same salt name.
        MongoDatabase to = freshDatabase();
        var target = new MongoIncidentStore(to);
        long own = target.insert(incident(CrimeType.MURDER, "Yelahanka", new LatLng(13.1, 77.59), DAY), source("https://own.test/1"), T0);
        String ownSalt = new MongoCommunityStore(to).secret("report-salt");

        var restorer = new DataBackup(to, CLOCK);
        DataBackup.RestoreResult first = restorer.restore(backup);
        assertEquals(new DataBackup.Count(2, 0, 0), first.incidents());
        assertEquals(new DataBackup.Count(0, 1, 0), first.settings(), "the target's own salt is kept");
        assertEquals(ownSalt, new MongoCommunityStore(to).secret("report-salt"));

        List<Incident> all = target.findSince(DAY.minusDays(60));
        assertEquals(3, all.size());
        assertTrue(all.stream().anyMatch(i -> i.id() == own && i.locality().equals("Yelahanka")), "own incident untouched");
        assertEquals(3, all.stream().map(Incident::id).distinct().count(), "the clashing id was renumbered");

        DataBackup.RestoreResult again = restorer.restore(backup);
        assertEquals(new DataBackup.Count(0, 2, 0), again.incidents());
        assertEquals(new DataBackup.Count(0, 2, 0), again.processedUrls());
        assertEquals(new DataBackup.Count(0, 1, 0), again.ingestRuns());
        assertEquals(new DataBackup.Count(0, 2, 0), again.communityReports());
        assertEquals(3, target.findSince(DAY.minusDays(60)).size());
    }

    @Test
    void restoreRejectsOtherFilesAndCountsBadRows() {
        var restorer = new DataBackup(freshDatabase(), CLOCK);
        assertThrows(ApiException.class, () -> restorer.restore(new DataBackup.Backup("something-else", 1, null,
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of())));
        var bad = new DataBackup.IncidentRow(5L, "NOT_A_CRIME", null, "h", "l", "k", null, 12.9, 77.6, 500,
                "2026-01-01", "q", "2026-01-01T00:00:00Z", List.of());
        var noDate = new DataBackup.ProcessedUrlRow("https://x.test", "accepted", null);
        var result = restorer.restore(new DataBackup.Backup(DataBackup.FORMAT, 1, null,
                List.of(bad), List.of(noDate), null, null, null, null));
        assertEquals(new DataBackup.Count(0, 0, 1), result.incidents());
        assertEquals(new DataBackup.Count(0, 0, 1), result.processedUrls());
        assertEquals(new DataBackup.Count(0, 0, 0), result.ingestRuns());
    }

    @Test
    void theLocalDatabaseFileKeepsDataAfterARestart(@TempDir Path dir) {
        Path file = dir.resolve("db").resolve("saferoute-db.mv");
        try (MongoConnection connection = MongoConnection.local(file, "saferoute")) {
            new MongoIncidentStore(connection.database())
                    .insert(incident(CrimeType.ASSAULT, "Indiranagar", new LatLng(12.97, 77.64), DAY), source("https://kept.test/1"), T0);
            // A second backend on the same file is refused instead of corrupting it.
            IllegalStateException busy = assertThrows(IllegalStateException.class, () -> MongoConnection.local(file, "saferoute"));
            assertTrue(busy.getMessage().contains("already open"), busy.getMessage());
        }
        try (MongoConnection reopened = MongoConnection.local(file, "saferoute")) {
            var store = new MongoIncidentStore(reopened.database());
            List<Incident> found = store.findSince(DAY.minusDays(1));
            assertEquals(1, found.size());
            assertEquals("Indiranagar", found.getFirst().locality());
            assertTrue(store.sourceExists("https://kept.test/1"));
            assertEquals(2, store.insert(incident(CrimeType.THEFT, "Indiranagar", new LatLng(12.97, 77.64), DAY.minusDays(3)),
                    source("https://kept.test/2"), T0), "the id counter was kept too");
        }
    }

    /** Two incidents (one with two articles), two read articles, a run, two community reports and the salt. */
    private static void fill(MongoDatabase db) {
        var incidents = new MongoIncidentStore(db);
        long one = incidents.insert(incident(CrimeType.ROBBERY, "Koramangala", new LatLng(12.9352, 77.6245), DAY),
                source("https://a.test/1"), T0);
        incidents.addSource(one, new Incident.Source("https://a.test/1b", null, null, null), T0.plusSeconds(30));
        incidents.insert(incident(CrimeType.CHAIN_SNATCHING, "Malleswaram", new LatLng(13.0035, 77.5647), DAY.minusDays(20)),
                source("https://a.test/2"), T0);
        incidents.markProcessed("https://a.test/1", "accepted", T0);
        incidents.markProcessed("https://rejected.test/1", "no_crime", T0.plusSeconds(1));
        long run = incidents.startRun(T0);
        incidents.finishRun(run, T0.plusSeconds(90), true, new IncidentStore.RunStats(5, 2, 1, 2), null);

        var community = new MongoCommunityStore(db);
        community.insert(new CommunityReport(0, ReportCategory.DARK_SPOT, new LatLng(12.97, 77.59), "Dark lane", "k1", "ip1", T0));
        community.insert(new CommunityReport(0, ReportCategory.DESERTED, new LatLng(12.98, 77.60), null, "k2", "ip2", T0.plusSeconds(9)));
        community.secret("report-salt");
    }
}
