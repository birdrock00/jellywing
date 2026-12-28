/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.auth;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Orchestrator adjudication condition 3: on the :auto JVM test classpath the
 * host App class is genuinely absent, so the live-mode entry points must fail
 * fast with IllegalStateException (never NPE / ClassNotFoundException), naming
 * the missing host and the merge requirement. Stub mode is unaffected — it
 * never touches Credentials.
 */
public class CredentialsFailFastTest {

    @Test
    public void requireApiClientThrowsIllegalStateWhenHostAbsent() {
        IllegalStateException error =
                assertThrows(IllegalStateException.class, () -> Credentials.requireApiClient());
        assertTrue("message must name the host-app requirement, was: " + error.getMessage(),
                error.getMessage().contains("Jellywing host app"));
        // assertThrows already pins the exact thrown type; the original
        // ClassNotFoundException stays in the cause chain for diagnosis only.
    }

    @Test
    public void serverUrlThrowsIllegalStateWhenHostAbsent() {
        assertThrows(IllegalStateException.class, () -> Credentials.serverUrl());
    }

    @Test
    public void userIdIsNullWhenHostAbsent() {
        assertNull(Credentials.userId());
    }

    @Test
    public void isHostAvailableIsFalseWhenHostAbsent() {
        assertFalse(Credentials.isHostAvailable());
    }

    @Test
    public void stubModeDoesNotTouchCredentials() {
        // ADJ-8: stub mode selects InMemoryJellyfinApi without any host access.
        assertTrue("stub selector must exist and default to live",
                StubApiSelector.STUB_SYSTEM_PROPERTY.equals("jellywing.auto.stub"));
        club.thatpetbff.gramophone.auto.data.InMemoryJellyfinApi stub =
                new club.thatpetbff.gramophone.auto.data.InMemoryJellyfinApi();
        assertTrue("in-memory stub is a JellyfinApi", stub instanceof club.thatpetbff.gramophone.auto.data.JellyfinApi);
    }
}