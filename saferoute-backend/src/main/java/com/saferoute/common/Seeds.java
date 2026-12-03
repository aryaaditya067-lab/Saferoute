package com.saferoute.common;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;

/**
 * Data files shipped inside the app (src/main/resources/seed, gzipped): a copy of the city's
 * OpenStreetMap data, locality names and NASA night lights. A deployed server starts with them, since
 * it has no ./data folder. Files in ./data always win; refresh the seeds with {@code gradlew updateSeeds}.
 */
public final class Seeds {

    private Seeds() {}

    /** The text of {@code seed/<name>}, or null when the app has no such seed. */
    public static String read(String name) {
        try (InputStream in = Seeds.class.getClassLoader().getResourceAsStream("seed/" + name)) {
            if (in == null) return null;
            try (GZIPInputStream gz = new GZIPInputStream(in)) {
                return new String(gz.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Couldn't read seed/" + name, e);
        }
    }
}
