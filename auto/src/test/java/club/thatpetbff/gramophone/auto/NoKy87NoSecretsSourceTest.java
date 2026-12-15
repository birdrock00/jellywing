/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * A9 unit gate (negative checks): zero occurrences of the forbidden host
 * string in any :auto file, no credential literals, no hardcoded server URLs
 * in sources/tests. Patterns are assembled at runtime so this test file does
 * not itself contain a match.
 */
public class NoKy87NoSecretsSourceTest {

    /** Assembled so the literal never appears contiguously in this file. */
    private static final String FORBIDDEN_HOST = "ky87" + ".club";

    private static final Pattern URL_PATTERN = Pattern.compile("https?:\\/\\/");
    private static final Pattern TOKEN_VALUE_PATTERN =
            Pattern.compile("Token\\s*=\\s*\\\\?\"[A-Za-z0-9_\\-]{8,}\"");
    private static final Pattern BEARER_PATTERN = Pattern.compile("Bearer\\s+[A-Za-z0-9]");
    private static final Pattern PASSWORD_PATTERN = Pattern.compile("(?i)password\\s*[=:]\\s*\\S");

    private static Path moduleRoot() {
        Path dir = Paths.get("").toAbsolutePath();
        while (dir != null && !Files.exists(dir.resolve("auto/build.gradle"))) {
            dir = dir.getParent();
        }
        assertTrue("could not locate repo root", dir != null);
        return dir.resolve("auto");
    }

    private static List<Path> autoFiles() throws IOException {
        List<Path> files = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(moduleRoot())) {
            walk.filter(Files::isRegularFile)
                    .filter(p -> !p.startsWith(moduleRoot().resolve("build")))
                    .filter(NoKy87NoSecretsSourceTest::isTextSource)
                    .forEach(files::add);
        }
        return files;
    }

    private static boolean isTextSource(Path path) {
        String name = path.getFileName().toString();
        return name.endsWith(".java") || name.endsWith(".xml") || name.endsWith(".gradle")
                || name.endsWith(".pro") || name.endsWith(".kt") || name.endsWith(".md");
    }

    @Test
    public void noForbiddenHostAnywhereInAutoModule() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (Path file : autoFiles()) {
            String content = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            if (content.contains(FORBIDDEN_HOST)) {
                offenders.add(file.toString());
            }
        }
        assertTrue("forbidden host string found in: " + offenders, offenders.isEmpty());
    }

    @Test
    public void noHardcodedServerUrls() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (Path file : autoFiles()) {
            String content = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            for (String line : content.split("\n")) {
                // xmlns declarations are schema identifiers, not server URLs.
                if (line.contains("xmlns")) {
                    continue;
                }
                if (URL_PATTERN.matcher(line).find()) {
                    offenders.add(file.getFileName() + ": " + line.trim());
                }
            }
        }
        assertTrue("hardcoded URL found in: " + offenders, offenders.isEmpty());
    }

    @Test
    public void noCredentialLiterals() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (Path file : autoFiles()) {
            String content = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            if (TOKEN_VALUE_PATTERN.matcher(content).find()) {
                offenders.add(file.getFileName() + ": token value literal");
            }
            if (BEARER_PATTERN.matcher(content).find()) {
                offenders.add(file.getFileName() + ": bearer literal");
            }
            if (PASSWORD_PATTERN.matcher(content).find()) {
                offenders.add(file.getFileName() + ": password literal");
            }
            // Assembled so this test file does not match its own scan.
            if (content.contains("setServer" + "(")) {
                offenders.add(file.getFileName() + ": setServer call");
            }
        }
        assertTrue("credential literal found in: " + offenders, offenders.isEmpty());
    }

    @Test
    public void scanActuallySawAutoSources() throws IOException {
        // Guard against a silently-empty scan (e.g. wrong module root).
        List<Path> files = autoFiles();
        assertFalse("scan found no :auto files — test is not proving anything", files.isEmpty());
        boolean sawManifest = false;
        boolean sawBuildFile = false;
        for (Path file : files) {
            if (file.getFileName().toString().equals("AndroidManifest.xml")) {
                sawManifest = true;
            }
            if (file.getFileName().toString().equals("build.gradle")) {
                sawBuildFile = true;
            }
        }
        assertTrue("scan missed the :auto manifest", sawManifest);
        assertTrue("scan missed :auto/build.gradle", sawBuildFile);
    }
}