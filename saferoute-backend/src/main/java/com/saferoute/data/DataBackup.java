package com.saferoute.data;

import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.in;
import static com.mongodb.client.model.Projections.include;
import static com.mongodb.client.model.Sorts.ascending;
import static com.mongodb.client.model.Sorts.descending;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.saferoute.common.ApiException;
import com.saferoute.community.MongoCommunityStore;
import com.saferoute.community.ReportCategory;
import com.saferoute.community.SpotCase;
import com.saferoute.incident.CrimeType;
import com.saferoute.incident.MongoIncidentStore;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.springframework.stereotype.Service;

/**
 * The whole database as one JSON file, and back. Used to move data from one database to another,
 * e.g. from the built-in local one to MongoDB Atlas when the app is deployed.
 *
 * <p>Restoring only adds: what the target already has is kept. Incidents already there (any of their
 * article URLs is), runs with the same start time and identical community reports are skipped, so a
 * restore can be repeated safely. Ids are kept when free and renumbered otherwise.
 */
@Service
public class DataBackup {

    public static final String FORMAT = "saferoute-backup";
    public static final int VERSION = 1;

    /** Times are ISO-8601 instants ("2026-03-01T10:15:30Z"); dates are "yyyy-MM-dd". */
    public record Backup(String format, Integer version, String exportedAt, List<IncidentRow> incidents,
                         List<ProcessedUrlRow> processedUrls, List<RunRow> ingestRuns,
                         List<ReportRow> communityReports, List<SettingRow> settings,
                         /** What officials did about reports; missing in backups made before the Government Portal. */
                         List<CaseRow> spotCases) {}

    public record IncidentRow(Long id, String crimeType, String category, String headline, String locality,
                              String localityKey, String locationLabel, Double lat, Double lng, Integer radiusM,
                              String occurredOn, String evidenceQuote, String createdAt, List<SourceRow> sources) {}

    public record SourceRow(String url, String title, String site, String publishedOn, String fetchedAt) {}

    public record ProcessedUrlRow(String url, String outcome, String processedAt) {}

    public record RunRow(Long id, String startedAt, String finishedAt, Boolean succeeded, Integer candidates,
                         Integer accepted, Integer merged, Integer rejected, String error) {}

    public record ReportRow(Long id, String category, Double lat, Double lng, String note, String reporterKey,
                            String ipKey, String createdAt) {}

    public record SettingRow(String name, String value) {}

    public record CaseRow(Long id, String category, Double lat, Double lng, String status, List<Long> reportIds,
                          String updatedAt, List<ActionRow> history) {}

    public record ActionRow(String status, String note, String officerName, String officerEmail, String at) {}

    /** Per collection: rows added, rows the database already had (kept as they were), rows that were not valid. */
    public record Count(int added, int alreadyThere, int invalid) {}

    public record RestoreResult(Count incidents, Count processedUrls, Count ingestRuns, Count communityReports,
                                Count settings, Count spotCases) {}

    private final MongoDatabase db;
    private final Counters counters;
    private final Clock clock;

    public DataBackup(MongoDatabase db, Clock clock) {
        this.db = db;
        this.counters = new Counters(db);
        this.clock = clock;
    }

    // ---------------------------------------------------------------- export

    public Backup export() {
        List<IncidentRow> incidents = new ArrayList<>();
        for (Document d : collection(MongoIncidentStore.INCIDENTS).find().sort(ascending("_id"))) {
            List<SourceRow> sources = new ArrayList<>();
            for (Document s : d.getList("sources", Document.class, List.of())) {
                sources.add(new SourceRow(s.getString("url"), s.getString("title"), s.getString("site"),
                        s.getString("publishedOn"), iso(s.getDate("fetchedAt"))));
            }
            incidents.add(new IncidentRow(id(d), d.getString("crimeType"), d.getString("category"), d.getString("headline"),
                    d.getString("locality"), d.getString("localityKey"), d.getString("locationLabel"),
                    number(d, "lat").doubleValue(), number(d, "lng").doubleValue(), number(d, "radiusM").intValue(),
                    d.getString("occurredOn"), d.getString("evidenceQuote"), iso(d.getDate("createdAt")), sources));
        }
        List<ProcessedUrlRow> processed = new ArrayList<>();
        for (Document d : collection(MongoIncidentStore.PROCESSED_URLS).find().sort(ascending("processedAt"))) {
            processed.add(new ProcessedUrlRow(d.getString("_id"), d.getString("outcome"), iso(d.getDate("processedAt"))));
        }
        List<RunRow> runs = new ArrayList<>();
        for (Document d : collection(MongoIncidentStore.INGEST_RUNS).find().sort(ascending("_id"))) {
            runs.add(new RunRow(id(d), iso(d.getDate("startedAt")), iso(d.getDate("finishedAt")),
                    Boolean.TRUE.equals(d.getBoolean("succeeded")), count(d, "candidates"), count(d, "accepted"),
                    count(d, "merged"), count(d, "rejected"), d.getString("error")));
        }
        List<ReportRow> reports = new ArrayList<>();
        for (Document d : collection(MongoCommunityStore.REPORTS).find().sort(ascending("_id"))) {
            reports.add(new ReportRow(id(d), d.getString("category"), number(d, "lat").doubleValue(),
                    number(d, "lng").doubleValue(), d.getString("note"), d.getString("reporterKey"), d.getString("ipKey"),
                    iso(d.getDate("createdAt"))));
        }
        List<SettingRow> settings = new ArrayList<>();
        for (Document d : collection(MongoCommunityStore.SETTINGS).find().sort(ascending("_id"))) {
            settings.add(new SettingRow(d.getString("_id"), d.getString("value")));
        }
        List<CaseRow> cases = new ArrayList<>();
        for (Document d : collection(MongoCommunityStore.CASES).find().sort(ascending("_id"))) {
            List<ActionRow> history = new ArrayList<>();
            for (Document a : d.getList("history", Document.class, List.of())) {
                history.add(new ActionRow(a.getString("status"), a.getString("note"), a.getString("officerName"),
                        a.getString("officerEmail"), iso(a.getDate("at"))));
            }
            cases.add(new CaseRow(id(d), d.getString("category"), number(d, "lat").doubleValue(), number(d, "lng").doubleValue(),
                    d.getString("status"), d.getList("reportIds", Number.class, List.of()).stream().map(Number::longValue).toList(),
                    iso(d.getDate("updatedAt")), history));
        }
        return new Backup(FORMAT, VERSION, clock.instant().toString(), incidents, processed, runs, reports, settings, cases);
    }

    // ---------------------------------------------------------------- restore

    public RestoreResult restore(Backup backup) {
        if (backup == null || !FORMAT.equals(backup.format())) {
            throw new ApiException(ApiException.Code.INVALID_REQUEST, "This is not a SafeRoute backup (format must be \"" + FORMAT + "\").");
        }
        if (backup.version() == null || backup.version() > VERSION) {
            throw new ApiException(ApiException.Code.INVALID_REQUEST, "This backup comes from a newer SafeRoute version.");
        }
        Count settings = restoreKeyed(collection(MongoCommunityStore.SETTINGS), listOf(backup.settings()), DataBackup::settingDocument);
        Count processed = restoreKeyed(collection(MongoIncidentStore.PROCESSED_URLS), listOf(backup.processedUrls()),
                DataBackup::processedDocument);
        Count incidents = restoreNumbered(MongoIncidentStore.INCIDENTS, listOf(backup.incidents()),
                DataBackup::incidentDocument, DataBackup::sameIncident, new HashMap<>());
        Count runs = restoreNumbered(MongoIncidentStore.INGEST_RUNS, listOf(backup.ingestRuns()),
                DataBackup::runDocument, d -> eq("startedAt", d.get("startedAt")), new HashMap<>());
        Map<Long, Long> reportIds = new HashMap<>();
        Count reports = restoreNumbered(MongoCommunityStore.REPORTS, listOf(backup.communityReports()),
                DataBackup::reportDocument, d -> and(eq("reporterKey", d.get("reporterKey")), eq("createdAt", d.get("createdAt")),
                        eq("category", d.get("category")), eq("lat", d.get("lat")), eq("lng", d.get("lng"))), reportIds);
        // Cases refer to reports by id, and those may have been renumbered above.
        Count cases = restoreNumbered(MongoCommunityStore.CASES, listOf(backup.spotCases()), r -> caseDocument(r, reportIds),
                d -> and(eq("category", d.get("category")), in("reportIds", d.getList("reportIds", Long.class))), new HashMap<>());
        return new RestoreResult(incidents, processed, runs, reports, settings, cases);
    }

    /**
     * Documents whose _id is a natural key (URL, setting name): added when missing, kept otherwise.
     * Works in batches (one lookup and one insert per batch), since a hosted database is a network
     * round trip away and there can be thousands of read-article URLs.
     */
    private <R> Count restoreKeyed(MongoCollection<Document> target, List<R> rows, Function<R, Document> toDocument) {
        int added = 0, there = 0, invalid = 0;
        java.util.Map<Object, Document> batch = new java.util.LinkedHashMap<>();
        for (int i = 0; i <= rows.size(); i++) {
            if (i < rows.size()) {
                Document doc = convert(rows.get(i), toDocument);
                if (doc == null) {
                    invalid++;
                } else if (batch.putIfAbsent(doc.get("_id"), doc) != null) {
                    there++; // the same key twice in one backup
                }
            }
            if (batch.size() == RESTORE_BATCH || (i == rows.size() && !batch.isEmpty())) {
                java.util.Set<Object> existing = new java.util.HashSet<>();
                for (Document d : target.find(in("_id", batch.keySet())).projection(include("_id"))) {
                    existing.add(d.get("_id"));
                }
                List<Document> missing = batch.values().stream().filter(d -> !existing.contains(d.get("_id"))).toList();
                if (!missing.isEmpty()) target.insertMany(missing);
                added += missing.size();
                there += existing.size();
                batch.clear();
            }
        }
        return new Count(added, there, invalid);
    }

    private static final int RESTORE_BATCH = 500;

    /**
     * Documents with numeric ids: skipped when {@code sameAs} finds them, renumbered when their id is
     * taken. {@code newIds} receives each document's id in this database by its id in the backup.
     */
    private <R> Count restoreNumbered(String name, List<R> rows, Function<R, Document> toDocument,
                                      Function<Document, Bson> sameAs, Map<Long, Long> newIds) {
        MongoCollection<Document> target = collection(name);
        List<Document> docs = new ArrayList<>();
        int invalid = 0;
        for (R row : rows) {
            Document doc = convert(row, toDocument);
            if (doc == null) invalid++;
            else docs.add(doc);
        }
        // New ids start above every id in the database and in the backup, so renumbered documents
        // never take an id that a later document of the backup still needs.
        Document top = target.find().sort(descending("_id")).projection(include("_id")).first();
        long highest = Math.max(top == null ? 0 : id(top), docs.stream().mapToLong(DataBackup::id).max().orElse(0));
        counters.atLeast(name, highest);

        int added = 0, there = 0;
        for (Document doc : docs) {
            long id = id(doc);
            Document same = target.find(sameAs.apply(doc)).projection(include("_id")).first();
            if (same != null) {
                newIds.put(id, id(same));
                there++;
                continue;
            }
            if (id <= 0 || target.find(eq("_id", id)).projection(include("_id")).first() != null) {
                doc.put("_id", counters.next(name));
            }
            target.insertOne(doc);
            newIds.put(id, id(doc));
            added++;
        }
        return new Count(added, there, invalid);
    }

    private static <R> Document convert(R row, Function<R, Document> toDocument) {
        if (row == null) return null;
        try {
            return toDocument.apply(row);
        } catch (RuntimeException e) {
            return null; // missing or malformed field
        }
    }

    private static Document settingDocument(SettingRow r) {
        return new Document("_id", required(r.name())).append("value", required(r.value()));
    }

    private static Document processedDocument(ProcessedUrlRow r) {
        return new Document("_id", truncate(required(r.url()), 2000))
                .append("outcome", truncate(required(r.outcome()), 40))
                .append("processedAt", date(required(r.processedAt())));
    }

    private static Document incidentDocument(IncidentRow r) {
        CrimeType type = CrimeType.fromId(r.crimeType()).orElseThrow();
        Date createdAt = date(required(r.createdAt()));
        List<Document> sources = new ArrayList<>();
        for (SourceRow s : listOf(r.sources())) {
            if (s == null) continue;
            String published = s.publishedOn();
            sources.add(new Document("url", truncate(required(s.url()), 2000))
                    .append("title", truncate(s.title(), 500))
                    .append("site", truncate(s.site(), 200))
                    .append("publishedOn", published == null ? null : LocalDate.parse(published).toString())
                    .append("fetchedAt", s.fetchedAt() == null ? createdAt : date(s.fetchedAt())));
        }
        return new Document("_id", r.id() == null ? 0L : r.id())
                .append("crimeType", type.name())
                .append("category", type.category.name())
                .append("headline", truncate(required(r.headline()), 500))
                .append("locality", truncate(required(r.locality()), 200))
                .append("localityKey", truncate(required(r.localityKey()), 200))
                .append("locationLabel", truncate(r.locationLabel(), 500))
                .append("lat", required(r.lat()))
                .append("lng", required(r.lng()))
                .append("radiusM", required(r.radiusM()))
                .append("occurredOn", LocalDate.parse(required(r.occurredOn())).toString())
                .append("evidenceQuote", truncate(required(r.evidenceQuote()), 1000))
                .append("createdAt", createdAt)
                .append("sources", sources);
    }

    /** An incident is already there when the database has any of its article URLs. */
    private static Bson sameIncident(Document doc) {
        List<String> urls = doc.getList("sources", Document.class, List.of()).stream()
                .map(s -> s.getString("url")).filter(Objects::nonNull).toList();
        if (!urls.isEmpty()) return in("sources.url", urls);
        return and(eq("crimeType", doc.get("crimeType")), eq("localityKey", doc.get("localityKey")),
                eq("occurredOn", doc.get("occurredOn")), eq("headline", doc.get("headline")));
    }

    private static Document runDocument(RunRow r) {
        return new Document("_id", r.id() == null ? 0L : r.id())
                .append("startedAt", date(required(r.startedAt())))
                .append("finishedAt", r.finishedAt() == null ? null : date(r.finishedAt()))
                .append("succeeded", Boolean.TRUE.equals(r.succeeded()))
                .append("candidates", orZero(r.candidates()))
                .append("accepted", orZero(r.accepted()))
                .append("merged", orZero(r.merged()))
                .append("rejected", orZero(r.rejected()))
                .append("error", truncate(r.error(), 2000));
    }

    private static Document reportDocument(ReportRow r) {
        ReportCategory category = ReportCategory.fromId(r.category()).orElseThrow();
        return new Document("_id", r.id() == null ? 0L : r.id())
                .append("category", category.name())
                .append("lat", required(r.lat()))
                .append("lng", required(r.lng()))
                .append("note", r.note())
                .append("reporterKey", required(r.reporterKey()))
                .append("ipKey", required(r.ipKey()))
                .append("createdAt", date(required(r.createdAt())));
    }

    private static Document caseDocument(CaseRow r, Map<Long, Long> reportIds) {
        List<Document> history = new ArrayList<>();
        for (ActionRow a : listOf(r.history())) {
            history.add(new Document("status", SpotCase.Status.valueOf(required(a.status())).name())
                    .append("note", truncate(a.note(), 1000))
                    .append("officerName", truncate(a.officerName(), 200))
                    .append("officerEmail", truncate(a.officerEmail(), 200))
                    .append("at", date(required(a.at()))));
        }
        List<Long> reports = listOf(r.reportIds()).stream().map(reportIds::get).filter(Objects::nonNull).sorted().toList();
        if (reports.isEmpty()) throw new IllegalArgumentException("A case without reports");
        return new Document("_id", r.id() == null ? 0L : r.id())
                .append("category", ReportCategory.fromId(r.category()).orElseThrow().name())
                .append("lat", required(r.lat()))
                .append("lng", required(r.lng()))
                .append("status", SpotCase.Status.valueOf(required(r.status())).name())
                .append("reportIds", reports)
                .append("updatedAt", date(required(r.updatedAt())))
                .append("history", history);
    }

    // ---------------------------------------------------------------- helpers

    private MongoCollection<Document> collection(String name) {
        return db.getCollection(name);
    }

    private static long id(Document doc) {
        Number n = doc.get("_id", Number.class);
        return n == null ? 0 : n.longValue();
    }

    private static Number number(Document doc, String field) {
        return Objects.requireNonNull(doc.get(field, Number.class), field);
    }

    private static int count(Document doc, String field) {
        Number n = doc.get(field, Number.class);
        return n == null ? 0 : n.intValue();
    }

    private static String iso(Date date) {
        return date == null ? null : date.toInstant().toString();
    }

    private static Date date(String iso) {
        return Date.from(Instant.parse(iso.trim()));
    }

    private static <T> T required(T value) {
        return Objects.requireNonNull(value);
    }

    private static int orZero(Integer value) {
        return value == null ? 0 : value;
    }

    private static <T> List<T> listOf(List<T> list) {
        return list == null ? List.of() : list;
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }
}
