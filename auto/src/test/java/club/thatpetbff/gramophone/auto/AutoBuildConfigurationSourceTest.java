/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * A1 unit gate: the :auto build wiring is exactly what the plan mandates —
 * module shape (library, namespace, SDK levels, Java 17), the ADJ-6 dependency
 * block with the MANDATORY volley 1.2.1 pin, and the two wiring lines
 * (settings.gradle include, app/build.gradle project dependency).
 */
public class AutoBuildConfigurationSourceTest {

    private static Path repoRoot() {
        Path dir = Paths.get("").toAbsolutePath();
        while (dir != null && !Files.exists(dir.resolve("settings.gradle"))) {
            dir = dir.getParent();
        }
        assertTrue("could not locate repo root from " + Paths.get("").toAbsolutePath(), dir != null);
        return dir;
    }

    private static String read(String relative) throws IOException {
        return new String(Files.readAllBytes(repoRoot().resolve(relative)), StandardCharsets.UTF_8);
    }

    @Test
    public void autoModuleIsAndroidLibraryWithRequiredSdkAndJava() throws IOException {
        String build = read("auto/build.gradle");
        assertTrue("must apply com.android.library (ADJ-1 Option A)", build.contains("com.android.library"));
        assertTrue("namespace must be club.thatpetbff.gramophone.auto",
                build.contains("club.thatpetbff.gramophone.auto"));
        assertTrue("compileSdk must be 36", build.replaceAll("\\s", "").contains("compileSdk=36"));
        // 24, not 23: androidx.car.app:app:1.9.0-alpha03 declares minSdk 24 and
        // :auto merges into the :app APK, so both modules carry 24 (Android 7.0+).
        assertTrue("minSdk must be 24 (car-app 1.9.0-alpha03 requirement)",
                build.replaceAll("\\s", "").contains("minSdk=24"));
        assertTrue("Java 17 source compatibility required",
                build.contains("JavaVersion.VERSION_17"));
    }

    @Test
    public void autoDependenciesMatchAdj6() throws IOException {
        String build = read("auto/build.gradle");
        // Car API 9 (operator decision 2026-12-29): app 1.9.0-alpha03 is the
        // first published car-app shipping TabTemplate.setEndAction (the tab-bar
        // repeat icon); verified against car/app/app/api/current.txt.
        assertTrue("car.app:app:1.9.0-alpha03 required", build.contains("androidx.car.app:app:1.9.0-alpha03"));
        assertTrue("media3-session:1.10.1 required", build.contains("androidx.media3:media3-session:1.10.1"));
        assertTrue("media3-exoplayer:1.10.1 required", build.contains("androidx.media3:media3-exoplayer:1.10.1"));
        assertTrue("jellyfin-apiclient android:0.7.3 required",
                build.contains("com.github.jellyfin.jellyfin-apiclient-java:android:0.7.3"));
        // V5: without this exact pin, resolution fails (transitive volley 1.1.1 is jcenter-only).
        assertTrue("volley 1.2.1 pin is MANDATORY (V5)", build.contains("com.android.volley:volley:1.2.1"));
        assertTrue("glide version-matched to :app", build.contains("com.github.bumptech.glide:glide:5.0.5"));
        assertTrue("JUnit 4.13.2 per repo convention", build.contains("junit:junit:4.13.2"));
    }

    @Test
    public void settingsGradleIncludesAutoModule() throws IOException {
        String settings = read("settings.gradle");
        assertTrue("settings.gradle must include ':auto'", settings.contains("include ':auto'"));
    }

    @Test
    public void appDependsOnAutoModule() throws IOException {
        String appBuild = read("app/build.gradle");
        assertTrue("app/build.gradle must wire project(':auto') (ADJ-1 one-line exception)",
                appBuild.contains("project(':auto')"));
    }
}