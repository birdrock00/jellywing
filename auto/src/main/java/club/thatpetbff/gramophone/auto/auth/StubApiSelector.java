/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.auth;

import club.thatpetbff.gramophone.auto.data.InMemoryJellyfinApi;
import club.thatpetbff.gramophone.auto.data.JellyfinApi;
import club.thatpetbff.gramophone.auto.data.JellyfinApiClientAdapter;

/**
 * Dual-mode selector (ADJ-8): system property {@code jellywing.auto.stub},
 * default false. Stub mode uses the seeded in-memory catalog (no network, no
 * credentials); live mode uses the real adapter over the :app ApiClient.
 * Gate runs set the property via {@code adb shell setprop jellywing.auto.stub true}.
 */
public final class StubApiSelector {

    public static final String STUB_SYSTEM_PROPERTY = "jellywing.auto.stub";

    private StubApiSelector() {
    }

    public static boolean isStubMode() {
        return Boolean.parseBoolean(System.getProperty(STUB_SYSTEM_PROPERTY, "false"));
    }

    /** Picks the implementation for the current mode. */
    public static JellyfinApi select() {
        if (isStubMode()) {
            return new InMemoryJellyfinApi();
        }
        return new JellyfinApiClientAdapter(Credentials.requireApiClient());
    }
}