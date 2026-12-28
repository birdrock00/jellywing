package club.thatpetbff.gramophone;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.regex.Pattern;

public class BuildConfigurationSmokeTest {
    @Test
    public void appBuildTargetsAndroidSdk36() throws IOException {
        String buildGradle = readProjectFile("app/build.gradle");

        assertTrue(
                "compileSdk must be 36 after the migration",
                Pattern.compile("\\bcompileSdk(?:Version)?\\s*=\\s*36\\b").matcher(buildGradle).find());
        assertTrue(
                "targetSdk must be 36 after the migration",
                Pattern.compile("\\btargetSdk(?:Version)?\\s*=\\s*36\\b").matcher(buildGradle).find());
    }

    @Test
    public void appDeclaresInstrumentationRunner() throws IOException {
        String buildGradle = readProjectFile("app/build.gradle");

        assertTrue(
                "instrumented UI tests require AndroidJUnitRunner",
                buildGradle.contains("androidx.test.runner.AndroidJUnitRunner"));
    }

    @Test
    public void launcherAndApplicationEntryPointsRemainWired() throws IOException {
        String manifest = readProjectFile("app/src/main/AndroidManifest.xml");

        assertTrue(manifest.contains("android:name=\".App\""));
        assertTrue(manifest.contains("android:name=\".activities.SplashActivity\""));
        assertTrue(manifest.contains("android.intent.action.MAIN"));
        assertTrue(manifest.contains("android.intent.category.LAUNCHER"));
        assertTrue(manifest.contains("android.permission.INTERNET"));
    }

    @Test
    public void adaptiveLauncherIconsAndRoundIconFallbackAreWired() throws IOException {
        String adaptiveIcon = readProjectFile("app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml");
        String adaptiveRoundIcon =
                readProjectFile("app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml");

        for (String adaptiveXml : new String[] {adaptiveIcon, adaptiveRoundIcon}) {
            assertTrue(
                    "anydpi-v26 launcher icon must be an adaptive-icon",
                    adaptiveXml.contains("<adaptive-icon"));
            assertTrue(
                    "adaptive icon must reference the foreground vector",
                    adaptiveXml.contains("@drawable/ic_launcher_foreground"));
            assertTrue(
                    "adaptive icon must reference the background color",
                    adaptiveXml.contains("@color/ic_launcher_background"));
        }

        String foreground = readProjectFile("app/src/main/res/drawable/ic_launcher_foreground.xml");
        assertTrue("foreground resource must be a vector drawable", foreground.contains("<vector"));

        String background = readProjectFile("app/src/main/res/values/ic_launcher_background.xml");
        assertTrue(
                "background color resource must be named ic_launcher_background",
                background.contains("name=\"ic_launcher_background\""));

        for (String density : new String[] {"mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"}) {
            assertTrue(
                    "API 24-25 round icon fallback missing in mipmap-" + density,
                    Files.exists(
                            resolveProjectFile(
                                    "app/src/main/res/mipmap-" + density + "/ic_launcher_round.png")));
        }

        String manifest = readProjectFile("app/src/main/AndroidManifest.xml");
        assertTrue(manifest.contains("android:icon=\"@mipmap/ic_launcher\""));
        assertTrue(
                "launcher must declare android:roundIcon for round-icon launchers",
                manifest.contains("android:roundIcon=\"@mipmap/ic_launcher_round\""));
    }

    private static String readProjectFile(String relativePath) throws IOException {
        return new String(
                Files.readAllBytes(resolveProjectFile(relativePath)), StandardCharsets.UTF_8);
    }

    private static Path resolveProjectFile(String relativePath) throws IOException {
        Path start = Paths.get(System.getProperty("user.dir")).toAbsolutePath();

        for (Path current = start; current != null; current = current.getParent()) {
            Path candidate = current.resolve(relativePath);
            if (Files.exists(candidate)) {
                return candidate;
            }
        }

        throw new IOException("Unable to locate " + relativePath + " from " + start);
    }
}
