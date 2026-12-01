package club.thatpetbff.gramophone.util;

import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;

import org.jellyfin.apiclient.interaction.Response;
import org.jellyfin.apiclient.model.dto.BaseItemDto;
import org.jellyfin.apiclient.model.dto.UserItemDataDto;

import club.thatpetbff.gramophone.App;

/**
 * Keeps a favorite the server already accepted from being quietly rewritten back.
 *
 * <h2>Why this exists</h2>
 * While a song is the playing item, the server holds a session snapshot of that item's user
 * data and re-persists it on playback traffic, so a favorite written mid-session loses.
 * {@link MusicUtil#setFavorite} answers that by going silent on the item until something else
 * is current, and that does stop the immediate loss - measured 2026-11-30, the favorite then
 * survived two and a half minutes with every report held back. It is not a fix though: the
 * stale session is still there, and when it finally flushes - measured at five minutes and
 * twenty seconds after the write, with no request from the client anywhere near it - the
 * favorite is gone again. Silence buys time and hides the loss, which is the worst of both:
 * the heart looks right, the list looks right, and the song is not favorited.
 *
 * <h2>What this does instead</h2>
 * Read the item back and, whenever the server disagrees with what the user asked for, write
 * it again. Bounded so it cannot run away: checks every {@link #CHECK_MS}, and it retires
 * once {@link #QUIET_PERIOD_MS} has passed without a single disagreement - by then the
 * session that wanted the old value is gone. Total runtime is capped at
 * {@link #HARD_CAP_MS} regardless, and a streak of corrections that never converges
 * ({@link #MAX_CORRECTIONS}) stops it too, because then the fight is not worth the writes.
 *
 * <h2>What it deliberately does not do</h2>
 * It does not know or care which song is playing. The server flush is not tied to a track
 * change, so the only signal that matters is "the value moved without us", and that is what
 * this watches. It also never overrides the user: a tap on the heart calls
 * {@link #start} with the new desired value, so favoriting and un-favoriting are reconciled
 * exactly the same way and a deliberate un-like is never undone.
 */
public final class FavoriteReconciler {

    private static final long CHECK_MS = 10_000L;
    /**
     * How long the server must agree before the reconciler retires: no flush has landed in
     * that span, so the session that wanted the old value is gone.
     * <p>
     * Measured, twice, on a phone playing the toggled song with every report held back: the
     * write was silently reverted 3 min 53 s and 5 min 26 s after it was accepted. A quiet
     * period under that - three minutes, the first value here - lets the reconciler retire
     * first and then lose the favorite exactly as before; it even logs "server steady on
     * true" on its way out, which is how that was caught. Eight minutes clears both
     * observations without needing a second guess.
     */
    private static final long QUIET_PERIOD_MS = 480_000L;
    /** Give up eventually even if the server keeps disagreeing. */
    private static final long HARD_CAP_MS = 30 * 60_000L;
    private static final int MAX_CORRECTIONS = 20;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static String sItemId;
    private static boolean sDesired;
    private static long sStartedAt;
    private static long sLastDisagreementAt;
    private static int sCorrections;
    private static boolean sRunning;

    private FavoriteReconciler() {
    }

    /**
     * Reconcile {@code itemId} towards {@code desired}. Called after a write the server
     * accepted, and again whenever the user changes their mind about the same song.
     */
    public static void start(String itemId, boolean desired) {
        if (TextUtils.isEmpty(itemId)) return;

        sItemId = itemId;
        sDesired = desired;
        sStartedAt = System.currentTimeMillis();
        sLastDisagreementAt = sStartedAt;
        sCorrections = 0;

        MAIN.removeCallbacksAndMessages(null);
        sRunning = true;
        MAIN.postDelayed(FavoriteReconciler::check, CHECK_MS);
    }

    /** Stop reconciling - used when the item leaves the library, so the id is meaningless. */
    public static void stop(String itemId) {
        if (itemId == null || !itemId.equals(sItemId)) return;

        sRunning = false;
        sItemId = null;
        MAIN.removeCallbacksAndMessages(null);
    }

    private static void check() {
        if (!sRunning || sItemId == null) return;

        final long now = System.currentTimeMillis();
        final String id = sItemId;
        final boolean want = sDesired;

        if (now - sStartedAt > HARD_CAP_MS) {
            Log.w(MusicUtil.FAVORITE_LOG, "reconciler giving up on " + id + " after "
                    + sCorrections + " corrections (hard cap reached)");
            stop(id);
            return;
        }

        App.ensureAuthenticatedApiClient();
        final String user = App.getApiClient().getCurrentUserId();
        if (TextUtils.isEmpty(user)) {
            // Signed out; nothing to reconcile against and nothing to write.
            stop(id);
            return;
        }

        App.getApiClient().GetItemAsync(id, user, new Response<BaseItemDto>() {
            @Override
            public void onResponse(BaseItemDto item) {
                // No user data means we cannot tell; say nothing and write nothing rather
                // than "fix" a value we never observed.
                if (item == null || item.getUserData() == null) {
                    Log.i(MusicUtil.FAVORITE_LOG, "reconcile pass: no user data for " + id);
                    scheduleNext();
                    return;
                }

                final boolean server = item.getUserData().getIsFavorite();
                if (server == want) {
                    if (System.currentTimeMillis() - sLastDisagreementAt >= QUIET_PERIOD_MS) {
                        Log.i(MusicUtil.FAVORITE_LOG, "reconciler finished for " + id
                                + " (" + sCorrections + " correction(s), server steady on "
                                + want + ")");
                        stop(id);
                    } else {
                        scheduleNext();
                    }
                    return;
                }

                final long since = System.currentTimeMillis() - sLastDisagreementAt;
                if (sCorrections >= MAX_CORRECTIONS) {
                    Log.w(MusicUtil.FAVORITE_LOG, "reconciler stopping for " + id + ": "
                            + sCorrections + " corrections and the server still says "
                            + server);
                    stop(id);
                    return;
                }

                sCorrections++;
                sLastDisagreementAt = System.currentTimeMillis();
                Log.w(MusicUtil.FAVORITE_LOG, "server moved " + id + " to favorite=" + server
                        + " (" + since / 1000 + "s since the last such move); writing "
                        + want + " back, correction #" + sCorrections);
                reassert(id, user, want);
            }

            @Override
            public void onError(Exception exception) {
                Log.w(MusicUtil.FAVORITE_LOG, "reconcile read failed for " + id, exception);
                scheduleNext();
            }
        });
    }

    private static void reassert(String id, String user, boolean want) {
        App.getApiClient().UpdateFavoriteStatusAsync(id, user, want, new Response<UserItemDataDto>() {
            @Override
            public void onResponse(UserItemDataDto ignored) {
                // The player's own copy already holds `want` - that is what the user asked
                // for and what this loop is defending - so there is nothing local to update.
                Log.i(MusicUtil.FAVORITE_LOG, "reconcile write accepted for " + id);
            }

            @Override
            public void onError(Exception exception) {
                Log.w(MusicUtil.FAVORITE_LOG, "reconcile write failed for " + id, exception);
            }
        });
        scheduleNext();
    }

    private static void scheduleNext() {
        if (!sRunning) return;
        MAIN.postDelayed(FavoriteReconciler::check, CHECK_MS);
    }
}
