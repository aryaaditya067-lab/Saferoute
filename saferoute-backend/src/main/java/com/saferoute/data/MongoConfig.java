package com.saferoute.data;

import com.mongodb.client.MongoDatabase;
import com.saferoute.config.SafeRouteProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MongoConfig {

    /** MongoDB at MONGODB_URI, or the built-in local server. Closed when the app stops. */
    @Bean(destroyMethod = "close")
    public MongoConnection mongoConnection(SafeRouteProperties properties) {
        return MongoConnection.open(properties.mongo());
    }

    @Bean
    public MongoDatabase mongoDatabase(MongoConnection connection) {
        return connection.database();
    }
}
