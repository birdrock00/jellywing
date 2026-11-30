package club.thatpetbff.gramophone.service;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Source-contract tests for favoriting from outside the app (the repo precedent for prose
 * contracts: DeleteFromLibraryWiringSourceTest).
 *
 * <p>The behaviour these protect was reached by measurement, not taste: the outside world
 * used to reach the heart button only through an accessibility service, which needs the
 * screen on and unlocked and posts a watchdog error whenever it declines to act. An
 * out-of-app media API write is worse than useless, because the server rebuilds the playing
 * item's user data from the session snapshot on every playback report and silently reverts
 * it (see {@link MusicService#isServerReportSuppressed}). So the write has to originate
 * here, and these tests keep it that way.
 */
public class FavoriteExternalTriggerSourceTest {

    private static final String SERVICE =
            "src/main/java/club/thatpetbff/gramophone/service/MusicService.java";
    private static final String MUSIC_UTIL =
            "src/main/java/club/thatpetbff/gramophone/util/MusicUtil.java";
    private static final String RECEIVER =
            "src/main/java/club/thatpetbff/gramophone/service/receivers/ExternalControlReceiver.java";
    private static final String MANIFEST = "src/main/AndroidManifest.xml";

    /**
     * The assistant-facing action must ask for a state, never flip one: a phrase repeated by
     * a misheard voice command, a retry, or a double-tap would otherwise un-favorite the song
     * the first invocation just favorited. Only the media-key-style action may toggle.
     */
    @Test
    public void testExternalFavoriteActionRequestsStateInsteadOfFlipping() throws Exception {
        String service = read(SERVICE);

        assertTrue("MusicService.onStartCommand must handle ACTION_FAVORITE",
                service.contains("case ACTION_FAVORITE:"));

        String favoriteBranch = braceBlockAfter(service,
                "if (ACTION_FAVORITE.equals(action)) {", 0);
        assertTrue("the favorite action must call MusicUtil.setFavorite(current, true); found: "
                        + favoriteBranch, favoriteBranch.contains("MusicUtil.setFavorite(current, true)"));
        assertFalse("the favorite action must not call toggleFavorite — an outside caller cannot "
                + "see the heart, so a flip is a coin toss; found: " + favoriteBranch,
                favoriteBranch.contains("toggleFavorite"));

        // The flip stays available, for senders that mirror a physical control.
        assertTrue("the toggle action must stay wired for physical controls",
                service.contains("MusicUtil.toggleFavorite(current)"));
    }

    /**
     * Nothing playing is a normal outcome for an always-on trigger (the song ended while the
     * request was in flight), and it must not reach the favorite code with a null song.
     */
    @Test
    public void testFavoriteActionGuardsWithoutPlayingSong() throws Exception {
        String service = read(SERVICE);
        int at = service.indexOf("case ACTION_FAVORITE:");
        String block = service.substring(at, service.indexOf("\n                }", at));

        assertTrue("must read the current song; found: " + block,
                block.contains("getCurrentSong()"));
        assertTrue("must not fall through to the write with a null/empty song; found: " + block,
                block.contains("current == null"));
    }

    /**
     * The receiver is exported, so it will be handed intents nobody meant for it. Anything
     * that is not one of the two favorite actions has to be dropped rather than started as a
     * service command.
     */
    @Test
    public void testReceiverIgnoresForeignActions() throws Exception {
        String receiver = read(RECEIVER);
        String body = receiver.substring(receiver.indexOf("onReceive"));

        assertTrue("must check the action against ACTION_FAVORITE; body: " + body,
                body.contains("MusicService.ACTION_FAVORITE.equals(action)"));
        assertTrue("must check the action against ACTION_TOGGLE_FAVORITE; body: " + body,
                body.contains("MusicService.ACTION_TOGGLE_FAVORITE.equals(action)"));
        assertTrue("must return without starting the service for anything else; body: " + body,
                body.contains("return;"));
        assertTrue("must not launch any component other than MusicService; body: " + body,
                body.contains("new Intent(context, MusicService.class)"));
    }

    /**
     * The action strings live behind {@code PACKAGE_NAME}, which is the application id, and
     * the debug build carries a suffix. The manifest filter has to substitute the same id or
     * one build answers to an action the other one sends.
     */
    @Test
    public void testManifestActionsTrackTheApplicationId() throws Exception {
        String manifest = read(MANIFEST);
        String receiver = manifest.substring(
                manifest.indexOf("ExternalControlReceiver"));
        receiver = receiver.substring(0, receiver.indexOf("</receiver>"));

        assertTrue("receiver must be exported or an outside app cannot reach it: " + receiver,
                receiver.contains("android:exported=\"true\""));
        assertTrue("favorite action must use ${applicationId}, not a hard-coded id: " + receiver,
                receiver.contains("<action android:name=\"${applicationId}.favorite\" />"));
        assertTrue("toggle action must use ${applicationId}: " + receiver,
                receiver.contains("<action android:name=\"${applicationId}.toggle.favorite\" />"));
    }

    /**
     * One implementation of the write, two entry points. If the toggle path ever grows its
     * suppression/re-assert logic back inline, the external path silently loses it and the
     * favorite reverts again — the exact bug that started this.
     */
    @Test
    public void testToggleDelegatesToTheSingleWritePath() throws Exception {
        String util = read(MUSIC_UTIL);

        String toggle = methodBody(util, "public static void toggleFavorite(Song song)");
        assertTrue("toggleFavorite must delegate to setFavorite so both paths share the "
                + "suppression guard and the re-assert; body: " + toggle,
                toggle.contains("setFavorite("));

        String set = methodBody(util, "public static void setFavorite(Song song, boolean desired)");
        assertTrue("the shared path must arm report suppression; body: " + set,
                set.contains("sSuppressServerReportsForItemId = song.id"));
        assertTrue("the shared path must persist the guard across process restarts; body: " + set,
                set.contains("GUARD_KEY, song.id"));
        assertTrue("the shared path must roll the optimistic flag back when there is no user id;"
                + " body: " + set, set.contains("song.favorite = previous"));
    }

    /**
     * A favorite that quietly disappears is undebuggable: the server reverts it without the
     * client that caused it saying anything. Both the write and the reports held back to
     * protect it have to leave a trace under one tag.
     */
    @Test
    public void testFavoriteFlowIsTraceable() throws Exception {
        String util = read(MUSIC_UTIL);
        String service = read(SERVICE);

        String set = methodBody(util, "public static void setFavorite(Song song, boolean desired)");
        assertTrue("the write itself must be logged; body: " + set,
                set.contains("Log.i(FAVORITE_LOG"));
        assertTrue("a refused write must be logged; body: " + set,
                set.contains("Log.w(FAVORITE_LOG"));

        String startGuard = braceBlockAfter(service,
                "if (isServerReportSuppressed(current.id)) {", 0);
        assertTrue("held-back Start reports must be logged; found: " + startGuard,
                startGuard.contains("held back Start report"));

        String progressGuard = braceBlockAfter(service,
                "if (isServerReportSuppressed(current.id)) {", 1);
        assertTrue("held-back Progress reports must be logged; found: " + progressGuard,
                progressGuard.contains("held back Progress report"));

        assertTrue("lifting the guard must be logged",
                service.contains("\"report suppression lifted"));
    }

    /** The balanced {...} that follows the nth occurrence of a marker ending in '{'. */
    private static String braceBlockAfter(String source, String marker, int nth) {

        int at = -1;
        for (int i = 0; i <= nth; i++) {
            at = source.indexOf(marker, at + 1);
            assertTrue("missing occurrence #" + (i + 1) + " of " + marker, at >= 0);
        }
        int open = at + marker.length() - 1;
        int depth = 0;
        for (int i = open; i < source.length(); i++) {
            if (source.charAt(i) == '{') depth++;
            else if (source.charAt(i) == '}') {
                depth--;
                if (depth == 0) return source.substring(open, i + 1);
            }
        }
        throw new IllegalStateException("unbalanced braces after " + marker);
    }

    /** Body of a method, braced out. Naive on purpose: these are plain methods. */
    private static String methodBody(String source, String signature) {

        int start = source.indexOf(signature);
        assertTrue("missing " + signature, start >= 0);
        int open = source.indexOf('{', start);
        int depth = 0;
        for (int i = open; i < source.length(); i++) {
            if (source.charAt(i) == '{') depth++;
            else if (source.charAt(i) == '}') {
                depth--;
                if (depth == 0) return source.substring(open, i + 1);
            }
        }
        throw new IllegalStateException("unbalanced braces after " + signature);
    }

    private static String read(String relativeToAppModule) throws Exception {

        return new String(Files.readAllBytes(
                new File(relativeToAppModule).toPath()), StandardCharsets.UTF_8);
    }
}
