/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.data;

import org.jellyfin.apiclient.model.dto.BaseItemDto;

import java.util.List;

/**
 * The testable catalog seam (plan §3): one interface, two implementations —
 * {@link JellyfinApiClientAdapter} (real, over the :app ApiClient) and
 * {@link InMemoryJellyfinApi} (seeded fake, no network). Pure JVM testable;
 * implementations must not touch Android framework classes.
 *
 * <p>Playback reporting lives in {@code auto.playback.PlaybackReporter}, not
 * here, so this seam stays a pure catalog contract.
 */
public interface JellyfinApi {

    /** Async result callback; invoked once per call. */
    interface Callback<T> {
        void onSuccess(T result);

        void onError(Exception error);
    }

    /**
     * One page of a library kind. {@code query.getKind()} selects the query
     * shape; FAVORITES applies the IsFavorite filter, JUMP_BACK_IN uses the
     * latest-items query, ALBUM_TRACKS/ARTIST_ALBUMS/PLAYLIST_ITEMS scope by
     * {@code query.getParentId()}.
     */
    void page(LibraryQuery query, Callback<PageResult<BaseItemDto>> callback);

    /**
     * Mixed artist/album/song search via ItemQuery.setSearchTerm (the phone
     * app's SearchActivity pattern).
     */
    void search(String term, Callback<PageResult<BaseItemDto>> callback);

    /** Items of one playlist (apiclient GetPlaylistItems). */
    void playlistItems(String playlistId, Callback<PageResult<BaseItemDto>> callback);

    /**
     * Add items to a playlist (apiclient AddToPlaylist(playlistId, itemIds,
     * userId) — param order verified against the cached 0.7.3 jar).
     */
    void addToPlaylist(String playlistId, List<String> itemIds, Callback<Void> callback);

    /**
     * Toggle an item's favorite state (apiclient UpdateFavoriteStatusAsync).
     * The callback receives the resulting favorite state.
     */
    void toggleFavorite(String itemId, boolean favorite, Callback<Boolean> callback);
}