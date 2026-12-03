package com.saferoute.data;

import static com.mongodb.client.model.Filters.eq;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.mongodb.client.model.UpdateOptions;
import com.mongodb.client.model.Updates;
import org.bson.Document;

/**
 * Numeric ids (1, 2, 3, ...) for documents the API refers to by number, such as incidents and
 * community reports. One counter document per collection in {@code counters}.
 */
public final class Counters {

    public static final String COLLECTION = "counters";

    private final MongoCollection<Document> counters;

    public Counters(MongoDatabase db) {
        this.counters = db.getCollection(COLLECTION);
    }

    public long next(String name) {
        Document counter = counters.findOneAndUpdate(eq("_id", name), Updates.inc("seq", 1L),
                new FindOneAndUpdateOptions().upsert(true).returnDocument(ReturnDocument.AFTER));
        if (counter == null) throw new IllegalStateException("No id returned for " + name);
        return counter.get("seq", Number.class).longValue();
    }

    /** Makes later ids from {@link #next} larger than {@code value}. */
    public void atLeast(String name, long value) {
        counters.updateOne(eq("_id", name), Updates.max("seq", value), new UpdateOptions().upsert(true));
    }
}
