package com.saferoute.community;

import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.gte;
import static com.mongodb.client.model.Filters.in;
import static com.mongodb.client.model.Filters.lte;
import static com.mongodb.client.model.Sorts.descending;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.ReplaceOptions;
import com.mongodb.client.model.ReturnDocument;
import com.mongodb.client.model.Updates;
import com.saferoute.data.Counters;
import com.saferoute.geo.BBox;
import com.saferoute.geo.LatLng;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;

/**
 * Community reports in MongoDB.
 *
 * <pre>
 * community_reports { _id: 7, category, lat, lng, note, reporterKey, ipKey, createdAt }   keys are salted hashes
 * spot_cases        { _id: 3, category, lat, lng, status, reportIds: [7, 9], updatedAt,
 *                     history: [{ status, note, officerName, officerEmail, at }] }         what officials did
 * settings          { _id: name, value }                                                  e.g. the salt
 * </pre>
 */
@Repository
public class MongoCommunityStore implements CommunityStore {

    public static final String REPORTS = "community_reports";
    public static final String CASES = "spot_cases";
    public static final String SETTINGS = "settings";

    private static final Logger log = LoggerFactory.getLogger(MongoCommunityStore.class);

    private final MongoCollection<Document> reports;
    private final MongoCollection<Document> cases;
    private final MongoCollection<Document> settings;
    private final Counters counters;
    /** Secrets never change once stored. */
    private final Map<String, String> secrets = new ConcurrentHashMap<>();

    public MongoCommunityStore(MongoDatabase db) {
        this.reports = db.getCollection(REPORTS);
        this.cases = db.getCollection(CASES);
        this.settings = db.getCollection(SETTINGS);
        this.counters = new Counters(db);
        try {
            reports.createIndex(Indexes.descending("createdAt"));
            reports.createIndex(Indexes.ascending("lat", "lng"));
            reports.createIndex(Indexes.ascending("reporterKey", "createdAt"));
            reports.createIndex(Indexes.ascending("ipKey", "createdAt"));
        } catch (RuntimeException e) {
            log.error("Could not create community report indexes: {}", e.getMessage());
        }
    }

    @Override
    public long insert(CommunityReport r) {
        long id = counters.next(REPORTS);
        reports.insertOne(new Document("_id", id)
                .append("category", r.category().name())
                .append("lat", r.location().lat())
                .append("lng", r.location().lng())
                .append("note", r.note())
                .append("reporterKey", r.reporterKey())
                .append("ipKey", r.ipKey())
                .append("createdAt", Date.from(r.createdAt())));
        return id;
    }

    @Override
    public int countByReporterSince(String reporterKey, Instant since) {
        return (int) reports.countDocuments(and(eq("reporterKey", reporterKey), gte("createdAt", Date.from(since))));
    }

    @Override
    public int countByIpSince(String ipKey, Instant since) {
        return (int) reports.countDocuments(and(eq("ipKey", ipKey), gte("createdAt", Date.from(since))));
    }

    @Override
    public List<CommunityReport> findByReporterSince(String reporterKey, Instant since) {
        return load(and(eq("reporterKey", reporterKey), gte("createdAt", Date.from(since))), 0);
    }

    @Override
    public List<CommunityReport> findInBox(BBox box, Instant since) {
        return load(and(
                gte("lat", box.south()), lte("lat", box.north()),
                gte("lng", box.west()), lte("lng", box.east()),
                gte("createdAt", Date.from(since))), 5000);
    }

    @Override
    public List<CommunityReport> findSince(Instant since) {
        return load(gte("createdAt", Date.from(since)), 20000);
    }

    @Override
    public List<CommunityReport> findByIds(Collection<Long> ids) {
        return ids.isEmpty() ? List.of() : load(in("_id", ids), 0);
    }

    @Override
    public List<SpotCase> cases() {
        List<SpotCase> result = new ArrayList<>();
        for (Document doc : cases.find().sort(descending("_id"))) {
            Set<Long> reportIds = new HashSet<>();
            for (Number n : doc.getList("reportIds", Number.class, List.of())) reportIds.add(n.longValue());
            List<SpotCase.Action> history = new ArrayList<>();
            for (Document a : doc.getList("history", Document.class, List.of())) {
                history.add(new SpotCase.Action(SpotCase.Status.valueOf(a.getString("status")), a.getString("note"),
                        a.getString("officerName"), a.getString("officerEmail"), a.getDate("at").toInstant()));
            }
            result.add(new SpotCase(
                    doc.get("_id", Number.class).longValue(),
                    ReportCategory.fromId(doc.getString("category")).orElse(ReportCategory.SUSPICIOUS),
                    new LatLng(doc.get("lat", Number.class).doubleValue(), doc.get("lng", Number.class).doubleValue()),
                    SpotCase.Status.valueOf(doc.getString("status")),
                    reportIds,
                    doc.getDate("updatedAt").toInstant(),
                    history));
        }
        return result;
    }

    @Override
    public long saveCase(SpotCase c) {
        long id = c.id() > 0 ? c.id() : counters.next(CASES);
        List<Document> history = c.history().stream().map(a -> new Document("status", a.status().name())
                .append("note", a.note())
                .append("officerName", a.officerName())
                .append("officerEmail", a.officerEmail())
                .append("at", Date.from(a.at()))).toList();
        cases.replaceOne(eq("_id", id), new Document("_id", id)
                .append("category", c.category().name())
                .append("lat", c.location().lat())
                .append("lng", c.location().lng())
                .append("status", c.status().name())
                .append("reportIds", c.reportIds().stream().sorted().toList())
                .append("updatedAt", Date.from(c.updatedAt()))
                .append("history", history), new ReplaceOptions().upsert(true));
        return id;
    }

    /** Newest first. {@code limit} 0 = all. */
    private List<CommunityReport> load(Bson filter, int limit) {
        List<CommunityReport> result = new ArrayList<>();
        for (Document doc : reports.find(filter).sort(descending("_id")).limit(limit)) {
            result.add(new CommunityReport(
                    doc.get("_id", Number.class).longValue(),
                    ReportCategory.fromId(doc.getString("category")).orElse(ReportCategory.SUSPICIOUS),
                    new LatLng(doc.get("lat", Number.class).doubleValue(), doc.get("lng", Number.class).doubleValue()),
                    doc.getString("note"),
                    doc.getString("reporterKey"),
                    doc.getString("ipKey"),
                    doc.getDate("createdAt").toInstant()));
        }
        return result;
    }

    @Override
    public String secret(String name) {
        return secrets.computeIfAbsent(name, this::loadOrCreateSecret);
    }

    private String loadOrCreateSecret(String name) {
        Document found = settings.find(eq("_id", name)).first();
        if (found != null) return found.getString("value");
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        // Insert-if-missing in one step, so two app instances starting together agree on one value.
        Document stored = settings.findOneAndUpdate(eq("_id", name), Updates.setOnInsert("value", HexFormat.of().formatHex(bytes)),
                new FindOneAndUpdateOptions().upsert(true).returnDocument(ReturnDocument.AFTER));
        if (stored == null) throw new IllegalStateException("Setting " + name + " was not stored.");
        return stored.getString("value");
    }
}
