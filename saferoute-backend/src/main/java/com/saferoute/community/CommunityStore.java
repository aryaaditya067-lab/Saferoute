package com.saferoute.community;

import com.saferoute.geo.BBox;
import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface CommunityStore {

    long insert(CommunityReport report);

    int countByReporterSince(String reporterKey, Instant since);

    int countByIpSince(String ipKey, Instant since);

    List<CommunityReport> findByReporterSince(String reporterKey, Instant since);

    List<CommunityReport> findInBox(BBox box, Instant since);

    List<CommunityReport> findSince(Instant since);

    List<CommunityReport> findByIds(Collection<Long> ids);

    /** Everything officials have acted on. */
    List<SpotCase> cases();

    /** Adds the case when its id is 0, otherwise replaces the stored one. Returns its id. */
    long saveCase(SpotCase spotCase);

    /** A secret stored once in the database (used to salt hashes so they survive restarts). */
    String secret(String name);
}
