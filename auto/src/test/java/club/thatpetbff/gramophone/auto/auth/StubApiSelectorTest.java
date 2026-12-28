/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.auth;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.After;
import org.junit.Test;

import club.thatpetbff.gramophone.auto.data.InMemoryJellyfinApi;
import club.thatpetbff.gramophone.auto.data.JellyfinApi;

/**
 * QA gap 5 (ADJ-8 dual-mode selector): default is live, the
 * {@code jellywing.auto.stub} property flips to the in-memory catalog, and
 * live mode fail-fasts with IllegalStateException off-device because the host
 * classes are not on the :auto test classpath. Global state (the system
 * property) is captured and restored so nothing leaks into other tests.
 */
public class StubApiSelectorTest {

    private final String originalProperty =
            System.getProperty(StubApiSelector.STUB_SYSTEM_PROPERTY);

    @After
    public void restoreProperty() {
        if (originalProperty == null) {
            System.clearProperty(StubApiSelector.STUB_SYSTEM_PROPERTY);
        } else {
            System.setProperty(StubApiSelector.STUB_SYSTEM_PROPERTY, originalProperty);
        }
    }

    @Test
    public void liveModeByDefault() {
        System.clearProperty(StubApiSelector.STUB_SYSTEM_PROPERTY);
        assertFalse(StubApiSelector.isStubMode());
    }

    @Test
    public void stubPropertySelectsInMemoryApi() {
        System.setProperty(StubApiSelector.STUB_SYSTEM_PROPERTY, "true");
        assertTrue(StubApiSelector.isStubMode());
        JellyfinApi api = StubApiSelector.select();
        assertTrue("expected InMemoryJellyfinApi, got " + api.getClass().getName(),
                api instanceof InMemoryJellyfinApi);
    }

    @Test
    public void truthyGarbageIsNotStubMode() {
        System.setProperty(StubApiSelector.STUB_SYSTEM_PROPERTY, "yes-please");
        // Boolean.parseBoolean("yes-please") == false: only literal "true" counts.
        assertFalse(StubApiSelector.isStubMode());
    }

    @Test
    public void liveModeOffDeviceFailFastsWithIllegalState() {
        System.clearProperty(StubApiSelector.STUB_SYSTEM_PROPERTY);
        try {
            JellyfinApi api = StubApiSelector.select();
            fail("expected IllegalStateException, got api " + api);
        } catch (IllegalStateException expected) {
            // Host classes (App/PreferenceUtil) are absent on the :auto test
            // classpath, so requireApiClient() must fail fast with ISE.
            assertTrue(expected.getMessage(), expected.getMessage() != null);
        }
    }
}
