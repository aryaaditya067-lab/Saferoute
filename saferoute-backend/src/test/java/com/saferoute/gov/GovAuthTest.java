package com.saferoute.gov;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.saferoute.common.ApiException;
import com.saferoute.config.SafeRouteProperties;
import com.saferoute.support.InMemoryCommunityStore;
import com.saferoute.support.TestProps;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class GovAuthTest {

    static final Instant NOW = Instant.parse("2026-12-25T10:00:00Z");
    static final String CODE = TestProps.properties("key").gov().accessCode();

    static GovAuth auth(String code, Instant now) {
        SafeRouteProperties p = TestProps.properties("key");
        return new GovAuth(new SafeRouteProperties(p.cors(), p.city(), p.providers(), p.mimo(), p.ingest(), p.safety(),
                p.community(), p.backfill(), p.nightLights(), p.transit(), p.admin(),
                new SafeRouteProperties.Gov(code, Duration.ofHours(8)), p.mongo()),
                new InMemoryCommunityStore(), Clock.fixed(now, ZoneOffset.UTC));
    }

    static GovAuth.Login login(String email, String code) {
        return new GovAuth.Login(" Asha Rao ", email, code);
    }

    static ApiException.Code refused(GovAuth auth, String header) {
        return assertThrows(ApiException.class, () -> auth.require(header)).code();
    }

    @Test
    void aSessionWorksUntilItExpires() {
        GovAuth.Session session = auth(CODE, NOW).login(login("Asha@KSP.gov.in", CODE), "1.1.1.1");
        assertEquals(new GovAuth.Officer("Asha Rao", "asha@ksp.gov.in"), session.officer());
        assertEquals("2026-12-25T18:00:00Z", session.expiresAt());
        String header = "Bearer " + session.token();
        assertEquals(session.officer(), auth(CODE, NOW.plus(Duration.ofHours(7))).require(header), "also after a restart");
        assertEquals(ApiException.Code.UNAUTHORIZED, refused(auth(CODE, NOW.plus(Duration.ofHours(8))), header));
        assertEquals(ApiException.Code.UNAUTHORIZED, refused(auth("another-code", NOW), header), "a new code ends sessions");
    }

    @Test
    void forgedAndMissingTokensAreRefused() {
        GovAuth auth = auth(CODE, NOW);
        String token = auth.login(login("asha@ksp.gov.in", CODE), "1.1.1.1").token();
        String signature = token.substring(token.indexOf('.') + 1);
        String forged = Base64.getUrlEncoder().withoutPadding().encodeToString(
                "{\"name\":\"X\",\"email\":\"x@y.gov.in\",\"exp\":99999999999}".getBytes(StandardCharsets.UTF_8));
        for (String header : new String[] {null, "", "Bearer ", "Bearer x", "Bearer .", "Bearer ..", token, "Bearer " + forged + ".",
                "Bearer " + forged + "." + signature, "Bearer " + forged + ".%%%", "Bearer " + token + "x"}) {
            assertEquals(ApiException.Code.UNAUTHORIZED, refused(auth, header), String.valueOf(header));
        }
    }

    @Test
    void onlyOfficialAddressesAndTheRightCodeAreAccepted() {
        GovAuth auth = auth(CODE, NOW);
        for (String email : new String[] {null, "", "asha", "asha@gmail.com", "asha@gov.in.example.com", "asha@fakegov.in", "a b@ksp.gov.in"}) {
            assertThrows(IllegalArgumentException.class, () -> auth.login(login(email, CODE), "1.1.1.1"), String.valueOf(email));
        }
        assertThrows(IllegalArgumentException.class, () -> auth.login(new GovAuth.Login(" ", "a@ksp.gov.in", CODE), "1.1.1.1"));
        assertEquals("Asha Rao", auth.login(login("asha@nic.gov", " " + CODE + " "), "1.1.1.1").officer().name());
        assertEquals(ApiException.Code.UNAUTHORIZED,
                assertThrows(ApiException.class, () -> auth.login(login("a@ksp.gov.in", null), "1.1.1.1")).code());
    }

    @Test
    void guessingIsSlowedDownPerAddress() {
        GovAuth auth = auth(CODE, NOW);
        for (int i = 0; i < 20; i++) {
            assertEquals(ApiException.Code.UNAUTHORIZED,
                    assertThrows(ApiException.class, () -> auth.login(login("a@ksp.gov.in", "wrong"), "6.6.6.6")).code());
        }
        assertEquals(ApiException.Code.RATE_LIMITED,
                assertThrows(ApiException.class, () -> auth.login(login("a@ksp.gov.in", CODE), "6.6.6.6")).code());
        assertTrue(auth.login(login("a@ksp.gov.in", CODE), "7.7.7.7").token().length() > 20);
    }

    @Test
    void withoutAProperCodeThePortalIsOff() {
        for (String code : new String[] {null, "", "   ", "short"}) {
            GovAuth auth = auth(code, NOW);
            assertEquals(ApiException.Code.NOT_CONFIGURED,
                    assertThrows(ApiException.class, () -> auth.login(login("a@ksp.gov.in", code), "1.1.1.1")).code());
            assertEquals(ApiException.Code.NOT_CONFIGURED, refused(auth, "Bearer x.y"));
        }
    }
}
