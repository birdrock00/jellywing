package club.thatpetbff.gramophone.util;

import android.content.Context;
import android.util.Log;
import android.widget.Toast;

import java.io.File;
import java.util.List;

import club.thatpetbff.gramophone.App;
import club.thatpetbff.gramophone.R;
import club.thatpetbff.gramophone.helper.MusicPlayerRemote;
import club.thatpetbff.gramophone.model.Song;
import club.thatpetbff.gramophone.service.MusicService;

import org.jellyfin.apiclient.interaction.EmptyResponse;

/**
 * The whole Delete-from-library pipeline (R3-R11): the single stock API call, the pure
 * status-to-outcome mapping, toasts, queue remove-and-advance, favorites refresh, cache
 * purge and suppression-guard cleanup.
 *
 * <p>The mapping and the latch are static and side-effect-free so the JVM unit tests can
 * force 401/404/transport outcomes that this all-admin QA server cannot produce
 * (.tests.md limitation L1). UI code only turns outcomes into toasts and state changes.
 */
public final class LibraryDeleteUtil {

    /** Public so the external trigger can log the request under the same tag. */
    public static final String TAG = "LibraryDeleteUtil";

    /** Outcome of one delete request, mapped once, off the UI (plan note 4). */
    public enum DeleteOutcome {
        SUCCESS,
        PERMISSION_DENIED,
        ALREADY_GONE,
        NETWORK_FAILURE,
        SERVER_FAILURE
    }



    /**
     * Entry point behind the confirmation dialog's positive button. Exactly one stock
     * delete for the item id rides the existing apiclient (R3) — the same call
     * PlaylistUtil already uses; no new HTTP plumbing.
     */
    public static void deleteFromLibrary(Context context, String itemId) {
        if (itemId == null || itemId.trim().isEmpty()) {
            return;
        }
        if (!tryBeginDelete(itemId)) {
            // R8: a delete for this id is already in flight — ignore the repeat and
            // issue no second request.
            return;
        }
        try {
            App.getApiClient().DeleteItem(itemId, new EmptyResponse() {
                @Override
                public void onResponse() {
                    handleOutcome(itemId, DeleteOutcome.SUCCESS);
                }

                @Override
                public void onError(Exception exception) {
                    handleOutcome(itemId, mapOutcome(exception));
                }
            });
        } catch (Exception e) {
            // R8: the latch is armed before the request, so a request that never gets as far
            // as a callback must terminate it here — otherwise this id stays latched for the
            // life of the process and every later delete is silently ignored. The throw must
            // not reach the dialog's click handler either: it is a user-visible failure, not
            // a crash.
            endDelete(itemId);
            toast(R.string.delete_from_library_failed);
        }
    }

    /**
     * Pure mapping from a failed delete request to an outcome. The apiclient surfaces
     * HTTP failures as {@link org.jellyfin.apiclient.model.net.HttpException} with the
     * status already read off the network response, so the UI branches on the outcome,
     * never on transport types. R5: 401 is the item-level permission refusal this fork
     * returns for DELETE Items/{id}.
     */
    public static DeleteOutcome mapOutcome(Throwable error) {
        Integer status = null;
        if (error instanceof org.jellyfin.apiclient.model.net.HttpException) {
            status = ((org.jellyfin.apiclient.model.net.HttpException) error).getStatusCode();
        }
        if (status == null) {
            // R7: no HTTP status at all — a transport failure (socket, timeout, DNS).
            return DeleteOutcome.NETWORK_FAILURE;
        }
        if (status >= 200 && status < 300) {
            return DeleteOutcome.SUCCESS;
        }
        if (status == 401) {
            return DeleteOutcome.PERMISSION_DENIED;
        }
        if (status == 404) {
            // R6: the item is genuinely not on the server anymore — its own outcome with
            // its own toast and the R4/R9 client cleanup (no success claim, plan note 5).
            return DeleteOutcome.ALREADY_GONE;
        }
        return DeleteOutcome.SERVER_FAILURE;
    }

    /**
     * R11 (success outcome only): drop the Room cache row and the cached bytes for this
     * id — the direct cache-location file, the in-flight download file, and the
     * downloaded audio file named from the song row (MusicUtil.getFileUri). An un-cached
     * delete is idempotent: nothing purged, nothing claimed, no crash on absent files.
     */
    public static void purgeCacheEntry(String itemId) {
        try {
            // Keyed lookup rather than a table scan: this runs on the request callback, which
            // this app delivers on the UI thread, and a full read of the songs table plus
            // three file deletes there is an ANR risk on a large library.
            Song song = App.getDatabase().songDao().getSong(itemId);
            App.getDatabase().cacheDao().deleteFromCache(itemId);
            String cacheRoot = PreferenceUtil.getInstance(App.getInstance()).getLocationCache();
            new File(cacheRoot, itemId).delete();
            new File(cacheRoot, "download/" + itemId).delete();
            if (song != null) {
                new File(MusicUtil.getFileUri(song)).delete();
            }
        } catch (Exception e) {
            // A failed purge must not turn a server-side success into a false failure — but it
            // must leave a trace, or a device-side R11 breakage is invisible in the field.
            Log.w(TAG, "cache purge failed for " + itemId, e);
        }
    }

    private static final java.util.Set<String> inFlight =
            java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    private LibraryDeleteUtil() {
    }

    /**
     * R8 in-flight latch keyed by item id: the first activation arms it and proceeds;
     * any activation while armed is ignored, so at most one delete request per id is in
     * flight. Must be released via {@link #endDelete(String)} on every terminal outcome.
     */
    public static boolean tryBeginDelete(String itemId) {
        return itemId != null && inFlight.add(itemId);
    }

    /** Releases the latch after a terminal outcome (success or any failure class). */
    public static void endDelete(String itemId) {
        if (itemId != null) {
            inFlight.remove(itemId);
        }
    }

    /** Turns one outcome into its toast and (success/404 only) the client-side cleanup. */
    static void handleOutcome(String itemId, DeleteOutcome outcome) {
        // Every outcome is terminal for this request: release the R8 latch first so a
        // later activation is a genuinely new request, never a swallowed duplicate.
        endDelete(itemId);
        switch (outcome) {
            case SUCCESS:
                toast(R.string.delete_from_library_success);
                removeFromQueueAndAdvance(itemId);
                clearSuppressionIfOurs(itemId);
                purgeCacheEntry(itemId);
                FavoritesStore.notifyChanged();
                break;
            case ALREADY_GONE:
                // Quiet success minus the claim (plan note 5): same queue/refresh cleanup,
                // its own toast, but no cache purge and no suppression-guard clear — R10
                // and R11 are success-only, deliberately.
                toast(R.string.delete_from_library_gone);
                removeFromQueueAndAdvance(itemId);
                FavoritesStore.notifyChanged();
                break;
            case PERMISSION_DENIED:
                toast(R.string.delete_from_library_denied);
                break;
            case NETWORK_FAILURE:
            case SERVER_FAILURE:
            default:
                toast(R.string.delete_from_library_failed);
                break;
        }
    }

    /**
     * R10: a suppression guard armed for the deleted id would otherwise persist (it is
     * restored from disk on restart) against a dead item. Clears only when the guard
     * names this id; the existing MusicService semantics are called, never altered.
     * Runs after the advance so the next session report already names the new item.
     */
    private static void clearSuppressionIfOurs(String itemId) {
        FavoriteReconciler.stop(itemId);
        if (MusicService.isServerReportSuppressed(itemId)) {
            MusicService.clearServerReportSuppression();
        }
    }

    /**
     * R4 remove-current-and-advance (plan note 3): QueueManager re-bases the index for
     * removals before the current one but has no current-entry semantics, so we drop every
     * entry naming the deleted item (a song queued twice leaves no dead entry) and start
     * whatever now occupies the first of those indices. A lone deleted entry stops playback
     * cleanly instead of leaving the surface on a dead item.
     */
    private static void removeFromQueueAndAdvance(String itemId) {
        List<Integer> positions = positionsOfItem(MusicPlayerRemote.getPlayingQueue(), itemId);
        if (positions.isEmpty()) {
            return;
        }
        int first = positions.get(0);
        boolean wasCurrent = positions.contains(MusicPlayerRemote.getPosition());
        // Every entry naming the deleted item goes, in the order removalOrder() gives — highest
        // index first, so the earlier indices stay valid against the live queue. A song queued
        // twice would otherwise leave a second entry pointing at a file the server no longer has.
        List<Integer> order = removalOrder(positions);
        for (int i = 0; i < order.size(); i++) {
            MusicPlayerRemote.removeFromQueue(order.get(i));
        }
        List<Song> remaining = MusicPlayerRemote.getPlayingQueue();
        if (remaining.isEmpty()) {
            MusicPlayerRemote.clearQueue();
            return;
        }
        if (wasCurrent) {
            MusicPlayerRemote.playSongAt(Math.min(first, remaining.size() - 1));
        }
    }


    /**
     * Every queue index that names this item, in ascending order. Package-visible so the JVM
     * suite can assert the duplicate-entry case that no device test covers.
     */
    static List<Integer> positionsOfItem(List<Song> queue, String itemId) {
        List<Integer> found = new java.util.ArrayList<>();
        for (int i = 0; i < queue.size(); i++) {
            if (itemId.equals(queue.get(i).id)) {
                found.add(i);
            }
        }
        return found;
    }

    /**
     * The order in which {@link #removeFromQueueAndAdvance(String)} removes the found indices.
     * Package-visible and pure so the JVM suite can assert the order itself, which needs no
     * bound music service.
     */
    static List<Integer> removalOrder(List<Integer> ascending) {
        List<Integer> highestFirst = new java.util.ArrayList<>(ascending);
        java.util.Collections.reverse(highestFirst);
        return highestFirst;
    }

    private static void toast(int stringRes) {
        try {
            Toast.makeText(App.getInstance(), stringRes, Toast.LENGTH_SHORT).show();
        } catch (Exception ignored) {
        }
    }
}
