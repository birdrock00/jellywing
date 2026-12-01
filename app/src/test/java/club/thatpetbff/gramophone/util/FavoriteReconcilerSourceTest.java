package club.thatpetbff.gramophone.util;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Source-contract tests for {@link FavoriteReconciler} (same repo precedent as
 * FavoriteExternalTriggerSourceTest and DeleteFromLibraryWiringSourceTest).
 *
 * <p>The measured behaviour this defends: a favorite accepted by the server for the playing
 * item is rewritten back by the server's own session bookkeeping - immediately if playback
 * reports keep flowing, and about five minutes later even when the client has gone completely
 * silent. Nothing in the request log marks that second loss, which is why "the song never
 * actually gets liked" survived the earlier suppression fix. These tests keep the response to
 * it bounded, read-before-write, and obedient to the user.
 */
public class FavoriteReconcilerSourceTest {

    private static final String RECONCILER =
            "src/main/java/club/thatpetbff/gramophone/util/FavoriteReconciler.java";
    private static final String MUSIC_UTIL =
            "src/main/java/club/thatpetbff/gramophone/util/MusicUtil.java";
    private static final String DELETE_UTIL =
            "src/main/java/club/thatpetbff/gramophone/util/LibraryDeleteUtil.java";

    /** A reconciler nobody starts is a no-op that fixes nothing. */
    @Test
    public void testTheWritePathHandsOffToTheReconciler() throws Exception {
        String set = methodBody(read(MUSIC_UTIL),
                "public static void setFavorite(Song song, boolean desired)");

        assertTrue("a write the server accepted must start reconciliation; body: " + set,
                set.contains("FavoriteReconciler.start(song.id, desired)"));
        assertFalse("it must hand over the caller's value, never a hard-coded true - the same "
                + "path un-favorites, and the reconciler must defend that too; body: " + set,
                set.contains("FavoriteReconciler.start(song.id, true)"));
    }

    /** A deleted item has no favorite to defend, and the loop must not outlive it. */
    @Test
    public void testDeletingAnItemStopsReconcilingIt() throws Exception {
        String del = read(DELETE_UTIL);

        assertTrue("library delete must stop the reconciler for the deleted id; body: " + del,
                del.contains("FavoriteReconciler.stop(itemId)"));
    }

    /** Read first, write only on disagreement - otherwise this is a write loop against the server. */
    @Test
    public void testItReadsBeforeItWritesAndOnlyOnDisagreement() throws Exception {
        String reconciler = read(RECONCILER);
        String check = methodBody(reconciler, "private static void check()");

        int read = check.indexOf("GetItemAsync");
        assertTrue("must read the item back; body: " + check, read >= 0);
        int agree = check.indexOf("server == want");
        assertTrue("must compare against the desired value; body: " + check, agree >= read);

        // The write lives in reassert(), reached only from the disagree branch.
        String reassert = methodBody(reconciler,
                "private static void reassert(String id, String user, boolean want)");
        assertTrue("the repair write must use the desired value; body: " + reassert,
                reassert.contains("UpdateFavoriteStatusAsync(id, user, want"));
        assertTrue("the agree branch must schedule another check without writing; body: " + check,
                check.indexOf("scheduleNext()") < check.indexOf("sCorrections++"));
    }

    /** A background loop that cannot terminate is a bug waiting for a bad server day. */
    @Test
    public void testItIsBoundedThreeDifferentWays() throws Exception {
        String reconciler = read(RECONCILER);

        assertTrue("must stop after a quiet period; body: " + reconciler,
                reconciler.contains("QUIET_PERIOD_MS"));
        assertTrue("must stop at a hard runtime cap; body: " + reconciler,
                reconciler.contains("HARD_CAP_MS"));
        assertTrue("must stop after too many corrections; body: " + reconciler,
                reconciler.contains("MAX_CORRECTIONS"));
        assertTrue("the cap must actually stop it, not just log; body: " + reconciler,
                reconciler.contains("stop(id);"));
    }

    /** Losing the session (signed out) must end the loop rather than spin on 401s. */
    @Test
    public void testItStopsWhenThereIsNoSignedInUser() throws Exception {
        String check = methodBody(read(RECONCILER), "private static void check()");

        assertTrue("must bail out when there is no user id; body: " + check,
                check.contains("TextUtils.isEmpty(user)"));
    }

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
