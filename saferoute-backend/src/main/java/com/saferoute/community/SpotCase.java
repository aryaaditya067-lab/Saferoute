package com.saferoute.community;

import com.saferoute.geo.LatLng;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * What officials did about a spot. It covers exactly the reports that were there when they acted
 * ({@code reportIds}), so a later report of the same thing at the same place starts a new spot.
 */
public record SpotCase(long id, ReportCategory category, LatLng location, Status status, Set<Long> reportIds,
                       Instant updatedAt, List<Action> history) {

    /** NEW is only for spots nobody has acted on yet; it is never stored. */
    public enum Status {
        NEW, IN_PROGRESS, RESOLVED;

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static Optional<Status> fromId(String value) {
            if (value == null) return Optional.empty();
            return Arrays.stream(values()).filter(s -> s.id().equals(value.trim().toLowerCase(Locale.ROOT))).findFirst();
        }
    }

    public record Action(Status status, String note, String officerName, String officerEmail, Instant at) {}
}
