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
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * QA gap 2 (credential-isolation ruling): no :auto PRODUCTION source may
 * reference a host class other than via the name-string seam in
 * auto/auth/Credentials.java. This test walks auto/src/main/java/** and
 * asserts zero import lines for club.thatpetbff.gramophone.* where the next
 * segment is not "auto". Test sources are deliberately NOT scanned, so the
 * literals below cannot self-detect.
 */
public class HostImportIsolationTest {

    /** Any host-package import whose first segment after the prefix is not "auto". */
    private static final Pattern HOST_IMPORT = Pattern.compile(
            "^\\s*import\\s+(?:static\\s+)?" + Pattern.quote("club.thatpetbff.gramophone.")
                    + "(?!auto\\.)",
            Pattern.MULTILINE);

    private static Path mainJavaRoot() {
        Path dir = Paths.get("").toAbsolutePath();
        while (dir != null && !Files.exists(dir.resolve("auto/build.gradle"))) {
            dir = dir.getParent();
        }
        assertTrue("could not locate repo root", dir != null);
        return dir.resolve("auto").resolve("src").resolve("main").resolve("java");
    }

    @Test
    public void noHostImportsOutsideAutoPackage() throws IOException {
        Path root = mainJavaRoot();
        assertTrue("main java source root missing: " + root, Files.isDirectory(root));
        List<String> offenders = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path file : (Iterable<Path>) walk.filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))::iterator) {
                String content = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
                if (HOST_IMPORT.matcher(content).find()) {
                    offenders.add(root.relativize(file).toString());
                }
            }
        }
        assertTrue("host-package imports found in production sources: " + offenders,
                offenders.isEmpty());
    }
}
