package com.saferoute.data;

import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoDatabase;
import com.saferoute.config.SafeRouteProperties;
import de.bwaldvogel.mongo.MongoServer;
import de.bwaldvogel.mongo.backend.h2.H2Backend;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The app's MongoDB connection.
 *
 * <p>With {@code MONGODB_URI} set it connects there, e.g. to a free MongoDB Atlas cluster. Without it, a
 * small MongoDB-compatible server (mongo-java-server) runs inside this process, listens on 127.0.0.1
 * only and keeps its data in one local file, so local use needs nothing installed. The app talks to
 * both through the same MongoDB driver, so the code is the same either way.
 */
public final class MongoConnection implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(MongoConnection.class);

    private final MongoClient client;
    private final MongoDatabase database;
    /** Null when connected to an external MongoDB. */
    private final MongoServer localServer;
    private final H2Backend localBackend;

    private MongoConnection(MongoClient client, MongoDatabase database, MongoServer localServer, H2Backend localBackend) {
        this.client = client;
        this.database = database;
        this.localServer = localServer;
        this.localBackend = localBackend;
    }

    public static MongoConnection open(SafeRouteProperties.Mongo config) {
        return config.external() ? external(config) : local(Path.of(config.localFile()), config.database());
    }

    private static MongoConnection external(SafeRouteProperties.Mongo config) {
        ConnectionString uri = new ConnectionString(config.uri().trim());
        String name = uri.getDatabase() != null && !uri.getDatabase().isBlank() ? uri.getDatabase() : config.database();
        MongoClient client = MongoClients.create(MongoClientSettings.builder()
                .applyConnectionString(uri)
                .applicationName("saferoute")
                .applyToClusterSettings(c -> c.serverSelectionTimeout(20, TimeUnit.SECONDS))
                .build());
        // Host names only: the connection string itself carries the password.
        log.info("Database: MongoDB at {} (database \"{}\")", String.join(", ", uri.getHosts()), name);
        return new MongoConnection(client, client.getDatabase(name), null, null);
    }

    /** Starts the built-in server on a free 127.0.0.1 port with its data in {@code file}. */
    public static MongoConnection local(Path file, String databaseName) {
        Path path = file.toAbsolutePath().normalize();
        try {
            Files.createDirectories(path.getParent());
        } catch (IOException e) {
            throw new UncheckedIOException("Can't create the folder for the local database " + path, e);
        }
        H2Backend backend;
        try {
            backend = new H2Backend(path.toString());
        } catch (RuntimeException e) {
            String reason = String.valueOf(e.getMessage());
            if (reason.toLowerCase(java.util.Locale.ROOT).contains("locked")) {
                throw new IllegalStateException("The local database " + path + " is already open in another SafeRoute "
                        + "backend. Close the other backend window first.", e);
            }
            throw new IllegalStateException("Can't open the local database " + path + ": " + reason, e);
        }
        MongoServer server = new MongoServer(backend);
        try {
            server.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
        } catch (RuntimeException e) {
            backend.close();
            throw e;
        }
        InetSocketAddress address = server.getLocalAddress();
        MongoClient client = MongoClients.create(MongoClientSettings.builder()
                .applyConnectionString(new ConnectionString("mongodb://" + address.getHostString() + ":" + address.getPort()))
                .applicationName("saferoute")
                .build());
        log.info("Database: built-in local MongoDB, data in {} (set MONGODB_URI to use MongoDB Atlas instead)", path);
        return new MongoConnection(client, client.getDatabase(databaseName), server, backend);
    }

    public MongoDatabase database() {
        return database;
    }

    /** True when the built-in local server is used (no MONGODB_URI). */
    public boolean isLocal() {
        return localServer != null;
    }

    @Override
    public void close() {
        client.close();
        if (localServer != null) {
            localServer.shutdown();
            // Writes everything to the file (closing an already closed backend does nothing).
            localBackend.close();
        }
    }
}
