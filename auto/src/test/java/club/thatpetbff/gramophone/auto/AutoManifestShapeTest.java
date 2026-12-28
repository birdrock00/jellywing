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
 * A2 unit gate: the :auto manifest declares everything the templated-media
 * requirements (verified-facts V2) and plan §2 mandate, and the
 * automotive_app_desc resource exists with media+template uses.
 */
public class AutoManifestShapeTest {

    private static Path moduleRoot() {
        Path dir = Paths.get("").toAbsolutePath();
        while (dir != null && !Files.exists(dir.resolve("auto/build.gradle"))) {
            dir = dir.getParent();
        }
        assertTrue("could not locate repo root from " + Paths.get("").toAbsolutePath(), dir != null);
        return dir.resolve("auto");
    }

    private static String read(String relative) throws IOException {
        return new String(Files.readAllBytes(moduleRoot().resolve(relative)), StandardCharsets.UTF_8);
    }

    @Test
    public void declaresMediaTemplatesPermission() throws IOException {
        String manifest = read("src/main/AndroidManifest.xml");
        assertTrue("MEDIA_TEMPLATES permission required for MediaPlaybackTemplate (V2#2)",
                manifest.contains("androidx.car.app.MEDIA_TEMPLATES"));
    }

    @Test
    public void declaresExportedCarAppServiceWithMediaCategory() throws IOException {
        String manifest = read("src/main/AndroidManifest.xml");
        assertTrue("CarAppService action must be the verified SERVICE_INTERFACE string",
                manifest.contains("androidx.car.app.CarAppService"));
        assertTrue("MEDIA category required for templated media apps (V2#1)",
                manifest.contains("androidx.car.app.category.MEDIA"));
        assertTrue("CarAppService must be exported so the car host can bind",
                manifest.contains(".JellywingCarAppService") && manifest.contains("android:exported=\"true\""));
    }

    @Test
    public void declaresMinCarApiLevelAndAppDesc() throws IOException {
        String manifest = read("src/main/AndroidManifest.xml");
        assertTrue("minCarApiLevel meta-data required (V2#3; Car API 9 since the "
                        + "jellywing-auto-bottombar addendum — tab-bar end action)",
                manifest.contains("androidx.car.app.minCarApiLevel") && manifest.contains("android:value=\"9\""));
        assertTrue("gms car application meta-data required (V2#5)",
                manifest.contains("com.google.android.gms.car.application")
                        && manifest.contains("@xml/automotive_app_desc"));
    }

    @Test
    public void declaresOptionalMediaTemplatesHostFeature() throws IOException {
        String manifest = read("src/main/AndroidManifest.xml");
        // Single-APK companion: required=false (V2#6).
        assertTrue("uses-feature android.software.car.templates_host.media required=false (V2#6)",
                manifest.contains("android.software.car.templates_host.media")
                        && manifest.contains("android:required=\"false\""));
    }

    @Test
    public void declaresMediaLibraryService() throws IOException {
        String manifest = read("src/main/AndroidManifest.xml");
        assertTrue("media3 MediaLibraryService action required (ADJ-5)",
                manifest.contains("androidx.media3.session.MediaLibraryService")
                        && manifest.contains(".JellywingMediaLibraryService"));
    }

    @Test
    public void automotiveAppDescDeclaresMediaAndTemplate() throws IOException {
        String desc = read("src/main/res/xml/automotive_app_desc.xml");
        assertTrue("automotive_app_desc must declare media uses (V2#5)", desc.contains("<uses name=\"media\"/>"));
        assertTrue("automotive_app_desc must declare template uses (V2#5)", desc.contains("<uses name=\"template\"/>"));
    }
}