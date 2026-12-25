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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;

/**
 * Sign-in for the Government Portal. Officials prove they belong there with the access code their
 * department shares ({@code saferoute.gov.access-code}); name and email are what they typed and are
 * recorded with every action they take.
 *
 * <p>A session is a signed token (payload + HMAC), so nothing is stored and a restart signs nobody
 * out. The signing key includes the access code: changing the code ends every session.
 */
@Service
public class GovAuth {

    public record Login(String name, String email, String accessCode) {}

    public record Officer(String name, String email) {}

    public record Session(String token, String expiresAt, Officer officer) {}

    static final int MIN_CODE_LENGTH = 8;
    /** Generous, because behind a hosting proxy everybody can have the same address. */
    private static final int MAX_FAILURES = 20;
    private static final Duration FAILURE_WINDOW = Duration.ofMinutes(15);
    private static final Pattern EMAIL = Pattern.compile("^[a-z0-9._%+-]+@([a-z0-9-]+\\.)+gov(\\.in)?$");
    private static final Pattern CONTROL = Pattern.compile("\\p{Cntrl}");

    private final SafeRouteProperties.Gov config;
    private final CommunityStore store;
    private final Clock clock;
    /** Times of wrong codes per address. */
    private final Map<String, Deque<Instant>> failures = new HashMap<>();

    public GovAuth(SafeRouteProperties properties, CommunityStore store, Clock clock) {
        this.config = properties.gov();
        this.store = store;
        this.clock = clock;
    }

    public Session login(Login login, String remoteAddress) {
        String code = accessCode();
        String name = login.name() == null ? "" : CONTROL.matcher(login.name()).replaceAll("").trim();
        String email = login.email() == null ? "" : login.email().trim().toLowerCase(Locale.ROOT);
        if (name.isEmpty() || name.length() > 80) throw new IllegalArgumentException("Enter your full name (up to 80 characters).");
        if (email.length() > 120 || !EMAIL.matcher(email).matches()) {
            throw new IllegalArgumentException("Use your official .gov.in or .gov email address.");
        }
        String address = remoteAddress == null ? "" : remoteAddress;
        checkAttempts(address);
        if (!same(login.accessCode() == null ? "" : login.accessCode().trim(), code)) {
            recordFailure(address);
            throw new ApiException(ApiException.Code.UNAUTHORIZED, "That access code isn't right.");
        }
        Instant expires = clock.instant().plus(config.sessionLength());
        Map<String, Object> payload = Map.of("name", name, "email", email, "exp", expires.getEpochSecond());
        String body = encode(Json.write(payload).getBytes(StandardCharsets.UTF_8));
        return new Session(body + "." + encode(sign(body, code)), Instant.ofEpochSecond(expires.getEpochSecond()).toString(),
                new Officer(name, email));
    }

    /** The signed-in officer behind an {@code Authorization: Bearer} header. */
    public Officer require(String authorization) {
        String code = accessCode();
        String token = authorization != null && authorization.startsWith("Bearer ") ? authorization.substring(7).trim() : "";
        int dot = token.indexOf('.');
        if (dot > 0) {
            String body = token.substring(0, dot);
            try {
                if (MessageDigest.isEqual(Base64.getUrlDecoder().decode(token.substring(dot + 1)), sign(body, code))) {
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

    private String accessCode() {
        String code = config.accessCode() == null ? "" : config.accessCode().trim();
        if (code.length() < MIN_CODE_LENGTH) {
            throw new ApiException(ApiException.Code.NOT_CONFIGURED,
                    "The Government Portal isn't set up on this server: SAFEROUTE_GOV_ACCESS_CODE needs at least " + MIN_CODE_LENGTH + " characters.");
        }
        return code;
    }

    private synchronized void checkAttempts(String address) {
        Instant since = clock.instant().minus(FAILURE_WINDOW);
        failures.values().removeIf(times -> {
            times.removeIf(t -> t.isBefore(since));
            return times.isEmpty();
        });
        Deque<Instant> mine = failures.get(address);
        if (mine != null && mine.size() >= MAX_FAILURES) {
            throw new ApiException(ApiException.Code.RATE_LIMITED, "Too many wrong codes. Try again in 15 minutes.");
        }
    }

    private synchronized void recordFailure(String address) {
        failures.computeIfAbsent(address, k -> new ArrayDeque<>()).add(clock.instant());
    }

    private byte[] sign(String body, String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec((store.secret("gov-session-key") + "|" + code).getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean same(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private static String encode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
