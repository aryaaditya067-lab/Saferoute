package com.saferoute.gov;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.saferoute.common.ApiException;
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

    static GovAuth auth(Instant now) {
        return new GovAuth(TestProps.properties("key"), new InMemoryCommunityStore(), Clock.fixed(now, ZoneOffset.UTC));
    }

    static GovAuth.Login login(String email) {
        return new GovAuth.Login(" Asha Rao ", email);
    }

    static ApiException.Code refused(GovAuth auth, String header) {
        return assertThrows(ApiException.class, () -> auth.require(header)).code();
    }

    @Test
    void aSessionWorksUntilItExpires() {
        GovAuth.Session session = auth(NOW).login(login("Asha@KSP.gov.in"));
        assertEquals(new GovAuth.Officer("Asha Rao", "asha@ksp.gov.in"), session.officer());
        assertEquals("2026-12-25T18:00:00Z", session.expiresAt());
        String header = "Bearer " + session.token();
        assertEquals(session.officer(), auth(NOW.plus(Duration.ofHours(7))).require(header), "also after a restart");
        assertEquals(ApiException.Code.UNAUTHORIZED, refused(auth(NOW.plus(Duration.ofHours(8))), header));
    }

    @Test
    void forgedAndMissingTokensAreRefused() {
        GovAuth auth = auth(NOW);
        String token = auth.login(login("asha@ksp.gov.in")).token();
        String signature = token.substring(token.indexOf('.') + 1);
        String forged = Base64.getUrlEncoder().withoutPadding().encodeToString(
                "{\"name\":\"X\",\"email\":\"x@y.gov.in\",\"exp\":99999999999}".getBytes(StandardCharsets.UTF_8));
        for (String header : new String[] {null, "", "Bearer ", "Bearer x", "Bearer .", "Bearer ..", token, "Bearer " + forged + ".",
                "Bearer " + forged + "." + signature, "Bearer " + forged + ".%%%", "Bearer " + token + "x"}) {
            assertEquals(ApiException.Code.UNAUTHORIZED, refused(auth, header), String.valueOf(header));
        }
    }

    @Test
    void onlyOfficialAddressesAreAccepted() {
        GovAuth auth = auth(NOW);
        for (String email : new String[] {null, "", "asha", "asha@gmail.com", "asha@gov.in.example.com", "asha@fakegov.in", "a b@ksp.gov.in"}) {
            assertThrows(IllegalArgumentException.class, () -> auth.login(login(email)), String.valueOf(email));
        }
        assertThrows(IllegalArgumentException.class, () -> auth.login(new GovAuth.Login(" ", "a@ksp.gov.in")));
        assertEquals("Asha Rao", auth.login(login("asha@nic.gov")).officer().name());
    }
}
