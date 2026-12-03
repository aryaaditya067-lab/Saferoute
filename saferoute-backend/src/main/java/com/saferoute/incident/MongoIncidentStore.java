package com.saferoute.incident;

import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.gte;
import static com.mongodb.client.model.Filters.in;
import static com.mongodb.client.model.Filters.lte;
import static com.mongodb.client.model.Filters.ne;
import static com.mongodb.client.model.Projections.include;
import static com.mongodb.client.model.Sorts.ascending;
import static com.mongodb.client.model.Sorts.descending;
import static com.mongodb.client.model.Updates.combine;
import static com.mongodb.client.model.Updates.push;
import static com.mongodb.client.model.Updates.set;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.UpdateOptions;
import com.saferoute.data.Counters;
import com.saferoute.geo.BBox;
import com.saferoute.geo.LatLng;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;

/**
 * Incidents in MongoDB. Each incident is one document with its news sources embedded; dates are
 * {@code yyyy-MM-dd} strings (they sort and compare correctly as text) and times are BSON dates.
 *
 * <pre>
 * incidents       { _id: 12, crimeType, category, headline, locality, localityKey, locationLabel, lat, lng,
 *                   radiusM, occurredOn: "2026-03-01", evidenceQuote, createdAt,
 *                   sources: [ { url, title, site, publishedOn, fetchedAt } ] }
 * processed_urls  { _id: url, outcome, processedAt }   every article already read, so it is never read twice
 * ingest_runs     { _id: 3, startedAt, finishedAt, succeeded, candidates, accepted, merged, rejected, error }
 * </pre>
 */
@Repository
public class MongoIncidentStore implements IncidentStore {

    public static final String INCIDENTS = "incidents";
    public static final String PROCESSED_URLS = "processed_urls";
    public static final String INGEST_RUNS = "ingest_runs";

    private static final Logger log = LoggerFactory.getLogger(MongoIncidentStore.class);

    private final MongoCollection<Document> incidents;
    private final MongoCollection<Document> processed;
    private final MongoCollection<Document> runs;
    private final Counters counters;

    public MongoIncidentStore(MongoDatabase db) {
        this.incidents = db.getCollection(INCIDENTS);
        this.processed = db.getCollection(PROCESSED_URLS);
        this.runs = db.getCollection(INGEST_RUNS);
        this.counters = new Counters(db);
        createIndexes();
    }

    private void createIndexes() {
        try {
            incidents.createIndex(Indexes.descending("occurredOn", "_id"));
            incidents.createIndex(Indexes.ascending("lat", "lng"));
            incidents.createIndex(Indexes.ascending("crimeType", "localityKey", "occurredOn"));
            incidents.createIndex(Indexes.ascending("sources.url"));
            runs.createIndex(Indexes.ascending("succeeded", "_id"));
        } catch (RuntimeException e) {
            // The app still starts; queries work without indexes, only slower. Usually the database is unreachable.
            log.error("Could not create incident indexes: {}", e.getMessage());
        }
    }

    @Override
    public boolean sourceExists(String url) {
        return incidents.find(eq("sources.url", truncate(url, 2000))).projection(include("_id")).first() != null;
    }

    @Override
    public boolean wasProcessed(String url) {
        return processed.find(eq("_id", truncate(url, 2000))).projection(include("_id")).first() != null;
    }

    @Override
    public void markProcessed(String url, String outcome, Instant at) {
        processed.updateOne(eq("_id", truncate(url, 2000)),
                combine(set("outcome", truncate(outcome, 40)), set("processedAt", Date.from(at))),
                new UpdateOptions().upsert(true));
    }

    @Override
    public Optional<Long> findDuplicate(CrimeType type, String localityKey, LocalDate occurredOn) {
        Document found = incidents.find(and(
                        eq("crimeType", type.name()),
                        eq("localityKey", truncate(localityKey, 200)),
                        gte("occurredOn", occurredOn.minusDays(1).toString()),
                        lte("occurredOn", occurredOn.plusDays(1).toString())))
                .sort(ascending("_id")).projection(include("_id")).first();
        return found == null ? Optional.empty() : Optional.of(found.get("_id", Number.class).longValue());
    }

    @Override
    public long insert(NewIncident incident, Incident.Source source, Instant fetchedAt) {
        long id = counters.next(INCIDENTS);
        incidents.insertOne(new Document("_id", id)
                .append("crimeType", incident.type().name())
                .append("category", incident.type().category.name())
                .append("headline", truncate(incident.headline(), 500))
                .append("locality", truncate(incident.locality(), 200))
                .append("localityKey", truncate(incident.localityKey(), 200))
                .append("locationLabel", truncate(incident.locationLabel(), 500))
                .append("lat", incident.center().lat())
                .append("lng", incident.center().lng())
                .append("radiusM", incident.radiusMeters())
                .append("occurredOn", incident.occurredOn().toString())
                .append("evidenceQuote", truncate(incident.evidenceQuote(), 1000))
                .append("createdAt", Date.from(fetchedAt))
                .append("sources", new ArrayList<>(List.of(sourceDocument(source, fetchedAt)))));
        return id;
    }

    @Override
    public void addSource(long incidentId, Incident.Source source, Instant fetchedAt) {
        Document doc = sourceDocument(source, fetchedAt);
        // The url filter keeps one article from being listed twice on the same incident.
        incidents.updateOne(and(eq("_id", incidentId), ne("sources.url", doc.getString("url"))), push("sources", doc));
    }

    private static Document sourceDocument(Incident.Source source, Instant fetchedAt) {
        return new Document("url", truncate(source.url(), 2000))
                .append("title", truncate(source.title(), 500))
                .append("site", truncate(source.site(), 200))
                .append("publishedOn", source.publishedOn() == null ? null : source.publishedOn().toString())
                .append("fetchedAt", Date.from(fetchedAt));
    }

    @Override
    public void forget(long incidentId) {
        Document doc = incidents.find(eq("_id", incidentId)).first();
        if (doc == null) return;
        List<String> urls = sources(doc).stream().map(Incident.Source::url).filter(Objects::nonNull).toList();
        if (!urls.isEmpty()) processed.deleteMany(in("_id", urls));
        incidents.deleteOne(eq("_id", incidentId));
    }

    @Override
    public List<Incident> findInBox(BBox box, LocalDate since) {
        return load(and(
                gte("lat", box.south()), lte("lat", box.north()),
                gte("lng", box.west()), lte("lng", box.east()),
                gte("occurredOn", since.toString())), 2000);
    }

    @Override
    public List<Incident> findSince(LocalDate since) {
        return load(gte("occurredOn", since.toString()), 5000);
    }

    private List<Incident> load(Bson filter, int limit) {
        List<Incident> result = new ArrayList<>();
        for (Document doc : incidents.find(filter).sort(descending("occurredOn", "_id")).limit(limit)) {
            Incident incident = incident(doc);
            if (incident != null) result.add(incident);
        }
        return result;
    }

    /** Null for a crime type this version doesn't know. */
    static Incident incident(Document doc) {
        CrimeType type = CrimeType.fromId(doc.getString("crimeType")).orElse(null);
        if (type == null) return null;
        return new Incident(
                doc.get("_id", Number.class).longValue(),
                type,
                doc.getString("headline"),
                doc.getString("locality"),
                doc.getString("locationLabel"),
                new LatLng(doc.get("lat", Number.class).doubleValue(), doc.get("lng", Number.class).doubleValue()),
                doc.get("radiusM", Number.class).intValue(),
                LocalDate.parse(doc.getString("occurredOn")),
                doc.getString("evidenceQuote"),
                sources(doc));
    }

    private static List<Incident.Source> sources(Document doc) {
        List<Incident.Source> result = new ArrayList<>();
        for (Document s : doc.getList("sources", Document.class, List.of())) {
            String published = s.getString("publishedOn");
            result.add(new Incident.Source(s.getString("url"), s.getString("title"), s.getString("site"),
                    published == null ? null : LocalDate.parse(published)));
        }
        return List.copyOf(result);
    }

    @Override
    public long startRun(Instant startedAt) {
        long id = counters.next(INGEST_RUNS);
        runs.insertOne(new Document("_id", id)
                .append("startedAt", Date.from(startedAt))
                .append("finishedAt", null)
                .append("succeeded", false)
                .append("candidates", 0)
                .append("accepted", 0)
                .append("merged", 0)
                .append("rejected", 0)
                .append("error", null));
        return id;
    }

    @Override
    public void finishRun(long runId, Instant finishedAt, boolean succeeded, RunStats stats, String error) {
        runs.updateOne(eq("_id", runId), combine(
                set("finishedAt", Date.from(finishedAt)),
                set("succeeded", succeeded),
                set("candidates", stats.candidates()),
                set("accepted", stats.accepted()),
                set("merged", stats.merged()),
                set("rejected", stats.rejected()),
                set("error", truncate(error, 2000))));
    }

    @Override
    public Optional<RunInfo> lastSuccessfulRun() {
        return Optional.ofNullable(runs.find(eq("succeeded", true)).sort(descending("_id")).limit(1).first())
                .map(MongoIncidentStore::runInfo);
    }

    @Override
    public Optional<RunInfo> lastRun() {
        return Optional.ofNullable(runs.find().sort(descending("_id")).limit(1).first()).map(MongoIncidentStore::runInfo);
    }

    private static RunInfo runInfo(Document doc) {
        Date finished = doc.getDate("finishedAt");
        return new RunInfo(
                doc.getDate("startedAt").toInstant(),
                finished == null ? null : finished.toInstant(),
                Boolean.TRUE.equals(doc.getBoolean("succeeded")),
                new RunStats(count(doc, "candidates"), count(doc, "accepted"), count(doc, "merged"), count(doc, "rejected")),
                doc.getString("error"));
    }

    private static int count(Document doc, String field) {
        Number n = doc.get(field, Number.class);
        return n == null ? 0 : n.intValue();
    }

    static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }
}
