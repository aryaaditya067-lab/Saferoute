package com.saferoute.route;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Loads the citizen-complaints grid: {@code saferoute.civic.file} when that file exists (a
 * rebuilt copy), otherwise the one shipped with the app ({@code seed/civic-reports.json.gz}).
 */
@Service
public class CivicReportsService {

    private static final Logger log = LoggerFactory.getLogger(CivicReportsService.class);
    static final String SEED = "seed/civic-reports.json.gz";

    private final Path file;
    private final boolean enabled;
    private volatile CivicGrid grid;
    private volatile boolean loaded;

    @Autowired
    public CivicReportsService(@Value("${saferoute.civic.file:./data/civic-reports.json.gz}") String file) {
        this(file == null || file.isBlank() ? null : Path.of(file), true);
    }

    private CivicReportsService(Path file, boolean enabled) {
        this.file = file;
        this.enabled = enabled;
    }

    /** No complaint data (for tests). */
    public static CivicReportsService disabled() {
        return new CivicReportsService(null, false);
    }

    /** The grid, or null when there is none. */
    public CivicGrid grid() {
        if (!enabled) return null;
        if (!loaded) load();
        return grid;
    }

    private synchronized void load() {
        if (loaded) return;
        try (InputStream raw = file != null && Files.isRegularFile(file) ? Files.newInputStream(file)
                : CivicReportsService.class.getClassLoader().getResourceAsStream(SEED)) {
            if (raw == null) {
                log.info("No citizen-complaints data; the Community factor uses app reports only");
            } else {
                try (InputStream in = new GZIPInputStream(raw)) {
                    grid = CivicGrid.parse(new ObjectMapper().readTree(in));
                }
                log.info("Citizen complaints loaded: {} cells, {} ({})", grid.size(), grid.period(), grid.source());
            }
        } catch (IOException | RuntimeException e) {
            log.warn("Citizen-complaints data unreadable: {}", e.getMessage());
        }
        loaded = true;
    }
}
