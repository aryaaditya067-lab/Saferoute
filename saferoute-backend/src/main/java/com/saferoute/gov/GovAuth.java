package com.saferoute.gov;

import com.fasterxml.jackson.databind.JsonNode;
import com.saferoute.common.ApiException;
import com.saferoute.common.Json;
import com.saferoute.community.CommunityStore;
import com.saferoute.config.SafeRouteProperties;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;

/**
 * Sign-in for the Government Portal: a name and a .gov.in or .gov address. Neither is verified, so
 * anybody can sign in; they are recorded with every action taken.
 *
 * <p>A session is a signed token (payload + HMAC), so nothing is stored and a restart signs nobody out.
 */
@Service
public class GovAuth {

    public record Login(String name, String email) {}

    public record Officer(String name, String email) {}

    public record Session(String token, String expiresAt, Officer officer) {}

    private static final Pattern EMAIL = Pattern.compile("^[a-z0-9._%+-]+@([a-z0-9-]+\\.)+gov(\\.in)?$");
    private static final Pattern CONTROL = Pattern.compile("\\p{Cntrl}");

    private final SafeRouteProperties.Gov config;
    private final CommunityStore store;
    private final Clock clock;

    public GovAuth(SafeRouteProperties properties, CommunityStore store, Clock clock) {
        this.config = properties.gov();
        this.store = store;
        this.clock = clock;
    }

    public Session login(Login login) {
        String name = login.name() == null ? "" : CONTROL.matcher(login.name()).replaceAll("").trim();
        String email = login.email() == null ? "" : login.email().trim().toLowerCase(Locale.ROOT);
        if (name.isEmpty() || name.length() > 80) throw new IllegalArgumentException("Enter your full name (up to 80 characters).");
        if (email.length() > 120 || !EMAIL.matcher(email).matches()) {
            throw new IllegalArgumentException("Use your official .gov.in or .gov email address.");
        }
        Instant expires = clock.instant().plus(config.sessionLength());
        Map<String, Object> payload = Map.of("name", name, "email", email, "exp", expires.getEpochSecond());
        String body = encode(Json.write(payload).getBytes(StandardCharsets.UTF_8));
        return new Session(body + "." + encode(sign(body)), Instant.ofEpochSecond(expires.getEpochSecond()).toString(),
                new Officer(name, email));
    }

    /** The signed-in officer behind an {@code Authorization: Bearer} header. */
    public Officer require(String authorization) {
        String token = authorization != null && authorization.startsWith("Bearer ") ? authorization.substring(7).trim() : "";
        int dot = token.indexOf('.');
        if (dot > 0) {
            String body = token.substring(0, dot);
            try {
                if (MessageDigest.isEqual(Base64.getUrlDecoder().decode(token.substring(dot + 1)), sign(body))) {
                    JsonNode payload = Json.parse(new String(Base64.getUrlDecoder().decode(body), StandardCharsets.UTF_8), "session");
                    if (clock.instant().getEpochSecond() < payload.path("exp").asLong()) {
                        return new Officer(payload.path("name").asText(), payload.path("email").asText());
                    }
                }
            } catch (IllegalArgumentException e) {
                // Not base64: treated like any other invalid token.
            }
        }
        throw new ApiException(ApiException.Code.UNAUTHORIZED, "Your session has ended. Sign in again.");
    }

    private byte[] sign(String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(store.secret("gov-session-key").getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String encode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
