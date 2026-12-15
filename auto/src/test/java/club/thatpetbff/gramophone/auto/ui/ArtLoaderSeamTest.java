/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.ui;

import static org.junit.Assert.assertNull;

import org.junit.Test;

/**
 * QA gap 3 (partial): the pure-JVM seam of ArtLoader — the stub-mode safety
 * contract that screens rely on for placeholder art. The Glide fetch/cache/
 * main-thread callback path of {@code load()} genuinely requires a device
 * (Glide + Looper + Bitmap) and is DEFERRED to the instrumented gate; that
 * deferral is documented in .factory/jellywing-auto/qa-report.md.
 */
public class ArtLoaderSeamTest {

    /**
     * Off-device (stub mode / unit-test classpath) the host classes are
     * absent, so safeServerUrl() MUST degrade to null instead of throwing —
     * this is what keeps stub-mode screens on the generated placeholder art.
     */
    @Test
    public void safeServerUrlDegradesToNullOffDevice() {
        assertNull(ArtLoader.safeServerUrl());
    }

    /**
     * peek(null) short-circuits before any cache/Glide machinery: the null-url
     * contract used by screens with no art item. (Cache hits/misses and the
     * async load path need a device; deferred.)
     */
    @Test
    public void peekNullUrlIsSafe() {
        assertNull(new ArtLoader().peek(null));
    }
}
